@file:OptIn(ExperimentalMaterial3Api::class)

package com.claude.pdftypo

import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.claude.pdftypo.pdf.FontCategory
import com.claude.pdftypo.pdf.FontInfo
import com.claude.pdftypo.pdf.PdfAnalysis
import com.claude.pdftypo.pdf.TextRun
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val vm: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) intent?.data?.let { vm.open(it) }
        setContent { AppTheme { EditorScreen(vm) } }
    }
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private val palette = listOf(
    Color(0xFF2563EB), Color(0xFFDC2626), Color(0xFF16A34A), Color(0xFFD97706),
    Color(0xFF9333EA), Color(0xFF0891B2), Color(0xFFDB2777), Color(0xFF65A30D),
    Color(0xFF4F46E5), Color(0xFFEA580C),
)

private fun fontColors(a: PdfAnalysis): Map<String, Color> =
    a.fonts.keys.withIndex().associate { (i, k) -> k to palette[i % palette.size] }

private fun Float.pt() = String.format(Locale.FRANCE, "%.1f pt", this)

fun previewStyle(f: FontInfo, color: Color = Color.Unspecified) = TextStyle(
    fontFamily = when (f.category) {
        FontCategory.SERIF -> FontFamily.Serif
        FontCategory.MONO -> FontFamily.Monospace
        FontCategory.SANS -> FontFamily.SansSerif
    },
    fontWeight = if (f.bold) FontWeight.Bold else FontWeight.Normal,
    fontStyle = if (f.italic) FontStyle.Italic else FontStyle.Normal,
    color = color,
    fontSize = 17.sp,
)

@Composable
fun EditorScreen(vm: EditorViewModel) {
    val state = vm.state
    val snackbar = remember { SnackbarHostState() }
    var zoom by remember { mutableFloatStateOf(1f) }
    var showOverlay by remember { mutableStateOf(true) }
    var showFonts by remember { mutableStateOf(false) }
    var focusFont by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<TextRun?>(null) }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { focusFont = null; vm.open(it) }
    }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        uri?.let { vm.export(it) }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (state.fileName.isEmpty()) "PDF Typo" else state.fileName + if (state.modified) " •" else "",
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    IconButton(onClick = { openLauncher.launch(arrayOf("application/pdf")) }) {
                        Icon(Icons.Default.FolderOpen, "Ouvrir")
                    }
                    if (state.analysis != null) {
                        IconButton(onClick = { showFonts = true }) { Icon(Icons.Default.TextFields, "Typographies") }
                        IconButton(onClick = { showOverlay = !showOverlay }) {
                            Icon(if (showOverlay) Icons.Default.Visibility else Icons.Default.VisibilityOff, "Surlignage")
                        }
                        IconButton(onClick = { vm.undo() }, enabled = state.canUndo) {
                            Icon(Icons.AutoMirrored.Filled.Undo, "Annuler")
                        }
                        IconButton(onClick = {
                            val base = state.fileName.removeSuffix(".pdf")
                            saveLauncher.launch("${base}_modifie.pdf")
                        }) { Icon(Icons.Default.Save, "Enregistrer") }
                    }
                },
            )
        },
        floatingActionButton = {
            if (state.analysis != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallFloatingActionButton(onClick = { zoom = (zoom + 0.5f).coerceAtMost(4f) }) {
                        Icon(Icons.Default.ZoomIn, "Zoom +")
                    }
                    SmallFloatingActionButton(onClick = { zoom = (zoom - 0.5f).coerceAtLeast(1f) }) {
                        Icon(Icons.Default.ZoomOut, "Zoom -")
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val analysis = state.analysis
            if (analysis == null) {
                EmptyState(onOpen = { openLauncher.launch(arrayOf("application/pdf")) }, loading = state.loading)
            } else {
                val colors = remember(analysis) { fontColors(analysis) }
                val runsByPage = remember(analysis) { analysis.runs.groupBy { it.pageIndex } }
                if (focusFont != null) {
                    val f = analysis.fonts[focusFont]
                    if (f != null) FocusBanner(f, colors[f.key] ?: Color.Gray) { focusFont = null }
                }
                BoxWithConstraints(Modifier.fillMaxSize().padding(top = if (focusFont != null) 44.dp else 0.dp)) {
                    val contentWidth = maxWidth * zoom
                    Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                        LazyColumn(
                            modifier = Modifier.width(contentWidth).fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(analysis.pages.size) { index ->
                                PdfPageView(
                                    vm = vm,
                                    version = state.version,
                                    index = index,
                                    analysis = analysis,
                                    runs = runsByPage[index].orEmpty(),
                                    colors = colors,
                                    showOverlay = showOverlay,
                                    focusFont = focusFont,
                                    onTap = { editing = it },
                                )
                            }
                        }
                    }
                }
            }
            if (state.loading) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }

    val analysis = state.analysis
    if (showFonts && analysis != null) {
        FontsSheet(
            analysis = analysis,
            colors = fontColors(analysis),
            onSelect = { focusFont = it; showOverlay = true; showFonts = false },
            onDismiss = { showFonts = false },
        )
    }
    val run = editing
    if (run != null && analysis != null) {
        val font = analysis.fonts[run.fontKey]
        if (font != null) {
            EditDialog(
                run = run,
                font = font,
                onDismiss = { editing = null },
                onSave = { text -> vm.edit(run, text); editing = null },
            )
        }
    }
}

@Composable
private fun EmptyState(onOpen: () -> Unit, loading: Boolean) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Default.TextFields, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Ouvre un PDF pour détecter ses typographies et modifier son texte.", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onOpen, enabled = !loading) { Text("Ouvrir un PDF") }
    }
}

@Composable
private fun FocusBanner(font: FontInfo, color: Color, onClear: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(14.dp).background(color, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(8.dp))
        Text("Filtre : ${font.displayName}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onClear) { Text("Tout afficher") }
    }
}

@Composable
private fun PdfPageView(
    vm: EditorViewModel,
    version: Int,
    index: Int,
    analysis: PdfAnalysis,
    runs: List<TextRun>,
    colors: Map<String, Color>,
    showOverlay: Boolean,
    focusFont: String?,
    onTap: (TextRun) -> Unit,
) {
    val info = analysis.pages[index]
    val density = LocalDensity.current
    Column {
        Text("Page ${index + 1}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 4.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val widthPx = constraints.maxWidth
            val heightDp = with(density) { (widthPx * info.height / info.width).toDp() }
            var bitmap by remember(version, index, widthPx) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(version, index, widthPx) { bitmap = vm.renderPage(index, widthPx) }

            Box(
                Modifier.fillMaxWidth().height(heightDp).background(Color.White)
                    .pointerInput(runs, info, focusFont) {
                        detectTapGestures { pos ->
                            val s = size.width / info.width
                            val x = pos.x / s
                            val y = pos.y / s
                            val tol = 3f
                            val hit = runs
                                .filter { focusFont == null || it.fontKey == focusFont }
                                .lastOrNull { r ->
                                    x >= r.left - tol && x <= r.left + r.width + tol &&
                                        y >= r.top - tol && y <= r.top + r.height + tol
                                }
                            if (hit != null) onTap(hit)
                        }
                    },
            ) {
                bitmap?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                }
                if (showOverlay) {
                    Canvas(Modifier.fillMaxSize()) {
                        val s = size.width / info.width
                        for (r in runs) {
                            if (focusFont != null && r.fontKey != focusFont) continue
                            val c = colors[r.fontKey] ?: Color.Gray
                            val tl = Offset(r.left * s, r.top * s)
                            val sz = Size(r.width * s, r.height * s)
                            drawRect(c.copy(alpha = 0.18f), tl, sz)
                            drawRect(c.copy(alpha = 0.7f), tl, sz, style = Stroke(width = 1.dp.toPx()))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FontsSheet(
    analysis: PdfAnalysis,
    colors: Map<String, Color>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            "${analysis.fonts.size} typographie(s) détectée(s)",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            items(analysis.fonts.values.toList()) { f ->
                val st = analysis.stats[f.key]
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(f.key) }.padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(18.dp).background(colors[f.key] ?: Color.Gray, RoundedCornerShape(4.dp)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.displayName, style = previewStyle(f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${f.family} · ${f.styleLabel} · ${f.category.label}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            buildString {
                                append(f.type)
                                append(if (f.embedded) (if (f.subset) " · intégrée (sous-ensemble)" else " · intégrée") else " · non intégrée")
                                st?.let {
                                    append(" · ${it.occurrences} blocs")
                                    append(" · ")
                                    append(it.sizes.take(5).joinToString(", ") { s -> s.pt() })
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun EditDialog(run: TextRun, font: FontInfo, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember(run.id) { mutableStateOf(run.text) }
    val runColor = Color(run.colorArgb)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifier le texte") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(font.displayName, style = MaterialTheme.typography.titleSmall)
                        Text("Famille : ${font.family} (${font.category.label})", style = MaterialTheme.typography.bodySmall)
                        Text("Style : ${font.styleLabel} · Taille : ${run.fontSize.pt()}", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Couleur : #%06X  ".format(run.colorArgb and 0xFFFFFF), style = MaterialTheme.typography.bodySmall)
                            Box(Modifier.size(12.dp).background(runColor).border(1.dp, Color.Gray))
                        }
                        Text(
                            if (font.embedded) (if (font.subset) "Police intégrée partiellement : les caractères absents seront remplacés par une police standard"
                            else "Police intégrée complètement")
                            else "Police non intégrée : rendu avec la police standard équivalente",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Texte") },
                    textStyle = previewStyle(font, if (run.colorArgb and 0xFFFFFF == 0xFFFFFF) Color.Unspecified else runColor),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Astuce : un texte plus long que l'original peut déborder sur le contenu voisin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
