package com.example.docmind.model.source

import android.graphics.Path
import android.graphics.RectF
import com.example.docmind.model.qa.QaFailure
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.font.PDSimpleFont
import com.tom_roush.pdfbox.pdmodel.font.PDTrueTypeFont
import com.tom_roush.pdfbox.pdmodel.font.PDCIDFontType2
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

data class NormalizedRect(val left: Float, val top: Float, val right: Float, val bottom: Float)
data class PdfGlyphRange(val start: Int, val end: Int, val rectangle: NormalizedRect?)
data class PdfPageText(val text: String, val glyphs: List<PdfGlyphRange>)

object PdfTextGeometry {
    suspend fun rectangles(bytes: ByteArray, pageNumber: Int, start: Int, end: Int): List<NormalizedRect> =
        PDDocument.load(bytes).use { document ->
            if (document.numberOfPages > 300) throw QaFailure("large")
            val page = extractPage(document, pageNumber, includeGeometry = true)
            require(start >= 0 && end > start && end <= page.text.length)
            val selected = page.glyphs.filter { it.start < end && it.end > start }
            require(selected.none { glyph ->
                glyph.rectangle == null && page.text.substring(glyph.start, glyph.end).isNotBlank()
            })
            val covered = BooleanArray(end - start)
            selected.forEach { glyph ->
                for (offset in maxOf(start, glyph.start) until minOf(end, glyph.end)) covered[offset - start] = true
            }
            require((start until end).all { page.text[it].isWhitespace() || covered[it - start] })
            selected.mapNotNull { it.rectangle }.also { require(it.isNotEmpty()) }
        }

    suspend fun extractPage(document: PDDocument, pageNumber: Int, includeGeometry: Boolean = false): PdfPageText {
        require(pageNumber in 1..document.numberOfPages)
        if (!document.currentAccessPermission.canExtractContent()) throw QaFailure("document")
        val cancellation = coroutineContext
        val page = document.getPage(pageNumber - 1)
        val crop = page.cropBox
        val rotation = ((page.rotation % 360) + 360) % 360
        require(rotation in setOf(0, 90, 180, 270))
        val width = crop.width
        val height = crop.height
        require(width > 0 && height > 0 && width.isFinite() && height.isFinite())
        val text = StringBuilder()
        val glyphs = mutableListOf<PdfGlyphRange>()
        val stripper = object : PDFTextStripper() {
            override fun writeString(value: String, positions: MutableList<TextPosition>) {
                positions.forEach { position ->
                    cancellation.ensureActive()
                    val unicode = position.unicode ?: ""
                    if (unicode.isNotEmpty()) {
                        val start = text.length
                        text.append(unicode)
                        if (text.length > 200_000) throw QaFailure("large")
                        if (includeGeometry) glyphs += PdfGlyphRange(start, text.length,
                            glyphRectangle(position, width, height, rotation))
                    }
                }
            }

            override fun writeWordSeparator() { text.append(' ') }
            override fun writeLineSeparator() { text.append('\n') }
            override fun writeParagraphSeparator() { text.append('\n') }
        }
        stripper.startPage = pageNumber
        stripper.endPage = pageNumber
        stripper.getText(document)
        return PdfPageText(text.toString(), glyphs)
    }

    private fun glyphRectangle(position: TextPosition, width: Float, height: Float, rotation: Int): NormalizedRect? {
        if (!position.font.isEmbedded || position.font.isVertical || position.characterCodes.size != 1) return null
        return try {
            val code = position.characterCodes[0]
            val font = position.font
            val path: Path = when (font) {
                is PDType0Font -> font.getPath(code)
                is PDSimpleFont -> font.getPath(font.encoding.getName(code))
                else -> return null
            }
            if (path.isEmpty) return null
            val bounds = RectF()
            path.computeBounds(bounds, true)
            val trueType = when (font) {
                is PDTrueTypeFont -> font.trueTypeFont
                is PDType0Font -> (font.descendantFont as? PDCIDFontType2)?.trueTypeFont
                else -> null
            }
            val glyphScale = trueType?.header?.unitsPerEm?.let { 1000f / it } ?: 1f
            val fontMatrix = font.fontMatrix
            val matrix = position.textMatrix
            fun transform(horizontal: Float, vertical: Float): Pair<Float, Float> {
                val local = fontMatrix.transformPoint(horizontal * glyphScale, vertical * glyphScale)
                val point = matrix.transformPoint(local.x, local.y)
                return when (rotation) {
                    0 -> point.x / width to (height - point.y) / height
                    90 -> point.y / height to point.x / width
                    180 -> (width - point.x) / width to point.y / height
                    else -> (height - point.y) / height to (width - point.x) / width
                }
            }
            val points = listOf(
                transform(bounds.left, bounds.top), transform(bounds.right, bounds.top),
                transform(bounds.left, bounds.bottom), transform(bounds.right, bounds.bottom)
            )
            val left = points.minOf { it.first }.coerceIn(0f, 1f)
            val right = points.maxOf { it.first }.coerceIn(0f, 1f)
            val top = points.minOf { it.second }.coerceIn(0f, 1f)
            val bottom = points.maxOf { it.second }.coerceIn(0f, 1f)
            if (listOf(left, top, right, bottom).any { !it.isFinite() } || right <= left || bottom <= top) null
            else NormalizedRect(left, top, right, bottom)
        } catch (_: Exception) {
            null
        }
    }
}
