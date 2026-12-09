package com.claude.pdftypo.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.util.IdentityHashMap
import kotlin.math.abs

enum class FontCategory(val label: String) {
    SERIF("Serif"),
    SANS("Sans serif"),
    MONO("Chasse fixe"),
}

/** Une typographie détectée dans le document. */
data class FontInfo(
    val key: String,          // nom brut dans le PDF (ex. "ABCDEF+Arial-BoldMT")
    val displayName: String,  // nom sans préfixe de sous-ensemble
    val family: String,
    val bold: Boolean,
    val italic: Boolean,
    val category: FontCategory,
    val embedded: Boolean,
    val subset: Boolean,
    val type: String,         // Type0, TrueType, Type1, Type3…
) {
    val styleLabel: String
        get() = when {
            bold && italic -> "Gras italique"
            bold -> "Gras"
            italic -> "Italique"
            else -> "Normal"
        }
}

/** Un bloc de texte homogène (même police, même taille, même couleur, même ligne). */
data class TextRun(
    val id: Int,
    val pageIndex: Int,
    val text: String,
    val fontKey: String,
    val fontSize: Float,
    // Coordonnées en points, origine en haut à gauche de la page (pour l'affichage)
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    // Coordonnées PDF (origine en bas à gauche) pour la réécriture
    val pdfX: Float,
    val pdfBaseline: Float,
    val colorArgb: Int,
)

data class PageInfo(val width: Float, val height: Float, val rotation: Int)

data class FontStats(val occurrences: Int, val characters: Int, val sizes: List<Float>)

data class PdfAnalysis(
    val pages: List<PageInfo>,
    val fonts: Map<String, FontInfo>,
    val runs: List<TextRun>,
    val stats: Map<String, FontStats>,
)

object PdfAnalyzer {

    fun analyze(file: File): PdfAnalysis = PDDocument.load(file).use { doc ->
        val collector = Collector()
        collector.getText(doc)

        val pages = doc.pages.map { PageInfo(it.cropBox.width, it.cropBox.height, it.rotation) }
        val runs = merge(collector.segments)
        val stats = runs.groupBy { it.fontKey }.mapValues { (_, list) ->
            FontStats(
                occurrences = list.size,
                characters = list.sumOf { it.text.length },
                sizes = list.map { (it.fontSize * 10).toInt() / 10f }.distinct().sorted(),
            )
        }
        PdfAnalysis(pages, collector.fonts, runs, stats)
    }

    /** Fusionne les mots consécutifs de même style sur une même ligne. */
    private fun merge(segments: List<Segment>): List<TextRun> {
        val runs = ArrayList<TextRun>()
        var cur: Segment? = null
        val sb = StringBuilder()

        fun flush() {
            val c = cur ?: return
            val size = c.size
            runs += TextRun(
                id = runs.size,
                pageIndex = c.page,
                text = sb.toString(),
                fontKey = c.fontKey,
                fontSize = size,
                left = c.left,
                top = c.baseline - size * 0.85f,
                width = c.right - c.left,
                height = size * 1.15f,
                pdfX = c.cropLlx + c.left,
                pdfBaseline = c.cropUry - c.baseline,
                colorArgb = c.color,
            )
            sb.clear()
        }

        for (s in segments) {
            val c = cur
            val gap = if (c != null) s.left - c.right else 0f
            val sameRun = c != null && c.page == s.page && c.line == s.line &&
                c.fontKey == s.fontKey && abs(c.size - s.size) < 0.1f &&
                c.color == s.color && gap < s.size * 1.5f && gap > -s.size
            if (sameRun) {
                if (gap > s.size * 0.15f) sb.append(' ')
                sb.append(s.text)
                cur = c!!.copy(right = maxOf(c.right, s.right))
            } else {
                flush()
                cur = s
                sb.append(s.text)
            }
        }
        flush()
        return runs.filter { it.text.isNotBlank() }.mapIndexed { i, r -> r.copy(id = i) }
    }

    internal data class Segment(
        val page: Int,
        val line: Int,
        val text: String,
        val fontKey: String,
        val size: Float,
        val left: Float,
        val right: Float,
        val baseline: Float,
        val color: Int,
        val cropLlx: Float,
        val cropUry: Float,
    )

    private class Collector : PDFTextStripper() {
        val fonts = LinkedHashMap<String, FontInfo>()
        val segments = ArrayList<Segment>()
        private val colors = IdentityHashMap<TextPosition, Int>()
        private var line = 0
        private var pageIndex = 0
        private var cropLlx = 0f
        private var cropUry = 0f

        init {
            setSortByPosition(true)
        }

        override fun startPage(page: PDPage) {
            super.startPage(page)
            pageIndex = currentPageNo - 1
            cropLlx = page.cropBox.lowerLeftX
            cropUry = page.cropBox.upperRightY
            line++
        }

        override fun processTextPosition(text: TextPosition) {
            // Capture la couleur de remplissage active au moment où le glyphe est dessiné
            val argb = try {
                0xFF000000.toInt() or (graphicsState.nonStrokingColor.toRGB() and 0xFFFFFF)
            } catch (e: Exception) {
                0xFF000000.toInt()
            }
            colors[text] = argb
            super.processTextPosition(text)
        }

        override fun writeLineSeparator() {
            super.writeLineSeparator()
            line++
        }

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            super.writeString(text, textPositions)
            var current = ArrayList<TextPosition>()
            for (tp in textPositions) {
                if (current.isNotEmpty() && !sameStyle(current.last(), tp)) {
                    emit(current)
                    current = ArrayList()
                }
                current.add(tp)
            }
            if (current.isNotEmpty()) emit(current)
        }

        private fun sameStyle(a: TextPosition, b: TextPosition): Boolean =
            a.font === b.font && abs(a.fontSizeInPt - b.fontSizeInPt) < 0.1f && colors[a] == colors[b]

        private fun emit(list: List<TextPosition>) {
            val first = list.first()
            val font = first.font ?: return
            val key = font.name ?: "Police-sans-nom-${System.identityHashCode(font)}"
            fonts.getOrPut(key) { describe(key, font) }

            var size = first.fontSizeInPt
            if (size <= 0.5f) size = (first.heightDir * 1.4f).takeIf { it > 0.5f } ?: 10f

            segments += Segment(
                page = pageIndex,
                line = line,
                text = list.joinToString("") { it.unicode ?: "" },
                fontKey = key,
                size = size,
                left = list.minOf { it.xDirAdj },
                right = list.maxOf { it.xDirAdj + it.widthDirAdj },
                baseline = first.yDirAdj,
                color = colors[first] ?: 0xFF000000.toInt(),
                cropLlx = cropLlx,
                cropUry = cropUry,
            )
        }
    }

    /** Reconnaissance de la typographie à partir du nom et du descripteur de police. */
    fun describe(key: String, font: PDFont): FontInfo {
        val subset = key.length > 7 && key[6] == '+' && key.substring(0, 6).all { it in 'A'..'Z' }
        val clean = if (subset) key.substring(7) else key
        val lower = clean.lowercase()
        val desc = font.fontDescriptor

        val bold = desc?.isForceBold == true ||
            (desc?.fontWeight ?: 0f) >= 600f ||
            listOf("bold", "black", "heavy", "semibold", "demi").any { lower.contains(it) }
        val italic = desc?.isItalic == true ||
            (desc?.italicAngle ?: 0f) != 0f ||
            lower.contains("italic") || lower.contains("oblique")

        val family = desc?.fontFamily?.takeIf { it.isNotBlank() }
            ?: clean.split('-', ',').first().removeSuffix("MT").removeSuffix("PS")

        val mono = desc?.isFixedPitch == true ||
            listOf("courier", "mono", "consol", "menlo").any { lower.contains(it) }
        val serifByName = listOf("times", "serif", "georgia", "garamond", "roman", "cambria", "minion", "palatino", "bookman")
            .any { lower.contains(it) } && !lower.contains("sans")
        val category = when {
            mono -> FontCategory.MONO
            desc?.isSerif == true || serifByName -> FontCategory.SERIF
            else -> FontCategory.SANS
        }

        return FontInfo(
            key = key,
            displayName = clean,
            family = family,
            bold = bold,
            italic = italic,
            category = category,
            embedded = font.isEmbedded,
            subset = subset,
            type = font.subType ?: font.javaClass.simpleName.removePrefix("PD"),
        )
    }
}
