package com.claude.pdftypo

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.claude.pdftypo.pdf.PdfAnalysis
import com.claude.pdftypo.pdf.PdfAnalyzer
import com.claude.pdftypo.pdf.PdfEditor
import com.claude.pdftypo.pdf.TextRun
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class UiState(
    val loading: Boolean = false,
    val file: File? = null,
    val fileName: String = "",
    val analysis: PdfAnalysis? = null,
    val version: Int = 0,
    val canUndo: Boolean = false,
    val modified: Boolean = false,
    val message: String? = null,
)

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    var state by mutableStateOf(UiState())
        private set

    private val history = ArrayList<File>()
    private var renderer: PdfRenderer? = null
    private var pfd: ParcelFileDescriptor? = null
    private val renderMutex = Mutex()
    private val cache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    init {
        PDFBoxResourceLoader.init(app.applicationContext)
    }

    fun open(uri: Uri) = viewModelScope.launch {
        state = state.copy(loading = true)
        try {
            val ctx = getApplication<Application>()
            val name = withContext(Dispatchers.IO) {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            } ?: "document.pdf"
            val file = newWorkFile()
            withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(uri)!!.use { input ->
                    file.outputStream().use { input.copyTo(it) }
                }
            }
            history.clear()
            load(file)
            state = state.copy(fileName = name, modified = false, canUndo = false)
        } catch (e: Exception) {
            state = state.copy(loading = false, message = "Impossible d'ouvrir ce PDF : ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private suspend fun load(file: File) {
        val analysis = withContext(Dispatchers.Default) { PdfAnalyzer.analyze(file) }
        renderMutex.withLock {
            withContext(Dispatchers.IO) {
                renderer?.close()
                pfd?.close()
                val p = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                pfd = p
                renderer = PdfRenderer(p)
                cache.evictAll()
            }
        }
        state = state.copy(
            loading = false,
            file = file,
            analysis = analysis,
            version = state.version + 1,
        )
    }

    suspend fun renderPage(index: Int, widthPx: Int): Bitmap? = renderMutex.withLock {
        withContext(Dispatchers.IO) {
            val key = "${state.version}-$index-$widthPx"
            cache.get(key)?.let { return@withContext it }
            val r = renderer ?: return@withContext null
            if (index !in 0 until r.pageCount) return@withContext null
            val page = r.openPage(index)
            try {
                val w = widthPx.coerceIn(200, 2400)
                val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put(key, bmp)
                bmp
            } finally {
                page.close()
            }
        }
    }

    fun edit(run: TextRun, newText: String) = viewModelScope.launch {
        val src = state.file ?: return@launch
        val font = state.analysis?.fonts?.get(run.fontKey) ?: return@launch
        if (newText == run.text) return@launch
        state = state.copy(loading = true)
        try {
            val dst = newWorkFile()
            val result = withContext(Dispatchers.IO) { PdfEditor.applyEdit(src, dst, run, font, newText) }
            history.add(src)
            load(dst)
            state = state.copy(
                canUndo = true,
                modified = true,
                message = if (result.substituted)
                    "Glyphes absents de « ${font.displayName} » : remplacée par ${result.fontUsed}"
                else
                    "Texte modifié avec la police d'origine",
            )
        } catch (e: Exception) {
            state = state.copy(loading = false, message = "Échec de la modification : ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun undo() = viewModelScope.launch {
        val previous = history.removeLastOrNull() ?: return@launch
        state = state.copy(loading = true)
        load(previous)
        state = state.copy(canUndo = history.isNotEmpty(), modified = history.isNotEmpty())
    }

    fun export(uri: Uri) = viewModelScope.launch {
        val src = state.file ?: return@launch
        try {
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri)!!.use { out ->
                    src.inputStream().use { it.copyTo(out) }
                }
            }
            state = state.copy(message = "PDF enregistré")
        } catch (e: Exception) {
            state = state.copy(message = "Échec de l'enregistrement : ${e.message}")
        }
    }

    fun consumeMessage() {
        state = state.copy(message = null)
    }

    private fun newWorkFile(): File {
        val dir = File(getApplication<Application>().cacheDir, "work").apply { mkdirs() }
        return File(dir, "doc_${System.nanoTime()}.pdf")
    }

    override fun onCleared() {
        renderer?.close()
        pfd?.close()
        super.onCleared()
    }
}
