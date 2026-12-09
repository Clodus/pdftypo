package com.claude.pdftypo.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.font.PDVectorFont
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Remplace un bloc de texte :
 *  1. masque l'ancien texte par un rectangle de la couleur du fond (blanc),
 *  2. réécrit le nouveau texte au même endroit, même taille, même couleur,
 *     avec la police d'origine si elle contient tous les glyphes nécessaires,
 *     sinon avec la police standard PDF la plus proche (Helvetica / Times / Courier
 *     en gras/italique selon la typographie reconnue).
 */
object PdfEditor {

    data class EditResult(val fontUsed: String, val substituted: Boolean)

    fun applyEdit(src: File, dst: File, run: TextRun, font: FontInfo, newText: String): EditResult {
        return PDDocument.load(src).use { doc ->
            doc.setAllSecurityToBeRemoved(true)
            val page = doc.getPage(run.pageIndex)
            val clean = newText.replace('\n', ' ').replace('\r', ' ')

            val original = findFont(page, font.key)
            val (pdFont, text, substituted) =
                if (original != null && canRender(original, clean)) {
                    Triple(original, clean, false)
                } else {
                    val std = standardFont(font)
                    Triple(std, sanitize(std, clean), true)
                }

            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                // 1. masquer l'ancien texte
                cs.setNonStrokingColor(1f, 1f, 1f)
                cs.addRect(
                    run.pdfX - 0.5f,
                    run.pdfBaseline - run.fontSize * 0.28f,
                    run.width + 1f,
                    run.fontSize * 1.18f,
                )
                cs.fill()

                // 2. écrire le nouveau texte
                if (text.isNotBlank()) {
                    val c = run.colorArgb
                    cs.beginText()
                    cs.setFont(pdFont, run.fontSize)
                    cs.setNonStrokingColor(
                        ((c shr 16) and 0xFF) / 255f,
                        ((c shr 8) and 0xFF) / 255f,
                        (c and 0xFF) / 255f,
                    )
                    cs.newLineAtOffset(run.pdfX, run.pdfBaseline)
                    cs.showText(text)
                    cs.endText()
                }
            }
            doc.save(dst)
            EditResult(pdFont.name ?: font.displayName, substituted)
        }
    }

    private fun findFont(page: PDPage, name: String): PDFont? {
        val res = page.resources ?: return null
        for (n in res.fontNames) {
            val f = try { res.getFont(n) } catch (e: Exception) { null } ?: continue
            if (f.name == name) return f
        }
        return null
    }

    /** Vérifie que la police (souvent un sous-ensemble) contient bien chaque glyphe. */
    private fun canRender(font: PDFont, text: String): Boolean {
        if (font !is PDVectorFont) return false
        return try {
            for (ch in text) {
                val bytes = font.encode(ch.toString())
                if (bytes.isEmpty()) return false
                val code = font.readCode(ByteArrayInputStream(bytes))
                if (!ch.isWhitespace() && !font.hasGlyph(code)) return false
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun standardFont(f: FontInfo): PDFont = when (f.category) {
        FontCategory.MONO -> when {
            f.bold && f.italic -> PDType1Font.COURIER_BOLD_OBLIQUE
            f.bold -> PDType1Font.COURIER_BOLD
            f.italic -> PDType1Font.COURIER_OBLIQUE
            else -> PDType1Font.COURIER
        }
        FontCategory.SERIF -> when {
            f.bold && f.italic -> PDType1Font.TIMES_BOLD_ITALIC
            f.bold -> PDType1Font.TIMES_BOLD
            f.italic -> PDType1Font.TIMES_ITALIC
            else -> PDType1Font.TIMES_ROMAN
        }
        FontCategory.SANS -> when {
            f.bold && f.italic -> PDType1Font.HELVETICA_BOLD_OBLIQUE
            f.bold -> PDType1Font.HELVETICA_BOLD
            f.italic -> PDType1Font.HELVETICA_OBLIQUE
            else -> PDType1Font.HELVETICA
        }
    }

    /** Les polices standard utilisent WinAnsi : on remplace les caractères non encodables. */
    private fun sanitize(font: PDFont, text: String): String = buildString {
        for (ch in text) {
            val ok = try { font.encode(ch.toString()); true } catch (e: Exception) { false }
            append(if (ok) ch else '?')
        }
    }
}
