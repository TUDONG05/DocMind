package com.example.docmind

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.source.*
import com.example.docmind.util.PdfRenderUtils
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class PdfGeometryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun geometryMatchesRasterInkForAllPageRotationsAndCropOrigins() = runBlocking {
        PDFBoxResourceLoader.init(context)
        for (rotation in listOf(0, 90, 180, 270)) for (crop in listOf(false, true)) {
            val bytes = fixture(rotation, crop, 0.0)
            verifyInkBounds(bytes, "rotation=$rotation crop=$crop")
        }
    }

    @Test fun rotatedTextKeepsCanonicalOffsets() = runBlocking {
        PDFBoxResourceLoader.init(context)
        verifyInkBounds(fixture(90, true, Math.PI / 2), "rotated text")
    }

    @Test fun unicodeAndLigatureGlyphsKeepCanonicalOffsets() = runBlocking {
        PDFBoxResourceLoader.init(context)
        val font = fixtureFont()
        val bytes = PDDocument().use { document ->
            val page = PDPage(PDRectangle(500f, 300f))
            document.addPage(page)
            val typeface = PDType0Font.load(document, font)
            PDPageContentStream(document, page).use { content ->
                content.beginText()
                content.setFont(typeface, 18f)
                content.newLineAtOffset(40f, 150f)
                content.showText("Nguồn trích dẫn Việt Nam ﬁ")
                content.endText()
            }
            ByteArrayOutputStream().also { document.save(it) }.toByteArray()
        }
        val parsed = CanonicalDocumentParser.parse(bytes, "pdf")
        assertTrue(parsed.text.contains("Việt Nam"))
        verifyInkBounds(bytes, "Vietnamese ligature")
    }

    @Test fun repeatedTextKeepsSeparateCoordinates() = runBlocking {
        PDFBoxResourceLoader.init(context)
        val bytes = PDDocument().use { document ->
            val page = PDPage(PDRectangle(500f, 300f))
            document.addPage(page)
            val typeface = PDType0Font.load(document, fixtureFont())
            PDPageContentStream(document, page).use { content ->
                for (horizontal in listOf(30f, 300f)) {
                    content.beginText()
                    content.setFont(typeface, 20f)
                    content.newLineAtOffset(horizontal, 150f)
                    content.showText("SOURCE")
                    content.endText()
                }
            }
            ByteArrayOutputStream().also { document.save(it) }.toByteArray()
        }
        val parsed = CanonicalDocumentParser.parse(bytes, "pdf")
        val first = parsed.text.indexOf("SOURCE")
        val second = parsed.text.lastIndexOf("SOURCE")
        assertTrue(first >= 0 && second > first)
        val left = PdfTextGeometry.rectangles(bytes, 1, first, first + 6)
        val right = PdfTextGeometry.rectangles(bytes, 1, second, second + 6)
        assertTrue(left.maxOf { it.right } < right.minOf { it.left })
    }

    @Test fun unembeddedFontRejectsCoordinatesInsteadOfClaimingExactHighlight() = runBlocking {
        PDFBoxResourceLoader.init(context)
        val bytes = PDDocument().use { document ->
            val page = PDPage(PDRectangle(300f, 400f))
            document.addPage(page)
            PDPageContentStream(document, page).use { content ->
                content.beginText()
                content.setFont(PDType1Font.HELVETICA, 20f)
                content.newLineAtOffset(70f, 180f)
                content.showText("SOURCE")
                content.endText()
            }
            ByteArrayOutputStream().also { document.save(it) }.toByteArray()
        }
        val parsed = CanonicalDocumentParser.parse(bytes, "pdf")
        val start = parsed.text.indexOf("SOURCE")
        assertTrue(start >= 0)
        assertTrue(runCatching { PdfTextGeometry.rectangles(bytes, 1, start, start + 6) }
            .exceptionOrNull() is IllegalArgumentException)
    }

    private fun fixtureFont(): File {
        val preferred = listOf("Roboto-Regular.ttf", "NotoSans-Regular.ttf")
        val fonts = File("/system/fonts").listFiles().orEmpty().filter { file ->
            file.isFile && file.extension.equals("ttf", ignoreCase = true) &&
                (file.name.startsWith("Roboto") || file.name.startsWith("NotoSans"))
        }.sortedBy { file -> preferred.indexOf(file.name).let { if (it < 0) Int.MAX_VALUE else it } }
        val font = fonts.firstOrNull { candidate ->
            runCatching {
                PDDocument().use { document ->
                    PDType0Font.load(document, candidate).encode("SOURCE Nguồn trích dẫn Việt Nam ﬁ")
                }
            }.isSuccess
        }
        org.junit.Assume.assumeTrue("No system TrueType font supports Vietnamese and ligature fixture", font != null)
        return requireNotNull(font)
    }

    private fun fixture(rotation: Int, crop: Boolean, textRotation: Double): ByteArray =
        PDDocument().use { document ->
            val page = PDPage(PDRectangle(300f, 400f))
            if (crop) page.cropBox = PDRectangle(20f, 30f, 240f, 320f)
            page.rotation = rotation
            document.addPage(page)
            val typeface = PDType0Font.load(document, fixtureFont())
            PDPageContentStream(document, page).use { content ->
                content.beginText()
                content.setFont(typeface, 20f)
                content.setTextMatrix(Matrix.getRotateInstance(textRotation, 70f, 180f))
                content.showText("SOURCE")
                content.endText()
            }
            ByteArrayOutputStream().also { document.save(it) }.toByteArray()
        }

    private suspend fun verifyInkBounds(bytes: ByteArray, label: String) {
        val parsed = CanonicalDocumentParser.parse(bytes, "pdf")
        val block = parsed.blocks.single()
        val end = block.text.trimEnd().length
        val rects = PdfTextGeometry.rectangles(bytes, 1, 0, end)
        val file = File.createTempFile("geometry-test-", ".pdf", context.cacheDir)
        file.writeBytes(bytes)
        try {
            PdfRenderUtils.withSession(context, file.absolutePath, parsed.fingerprint) { session ->
                val bitmap = session.renderPage(0, 480)
                try {
                    val ink = inkBounds(bitmap)
                    assertEquals("$label left", ink[0].toFloat(), rects.minOf { it.left } * bitmap.width, 2f)
                    assertEquals("$label top", ink[1].toFloat(), rects.minOf { it.top } * bitmap.height, 2f)
                    assertEquals("$label right", ink[2].toFloat(), rects.maxOf { it.right } * bitmap.width, 2f)
                    assertEquals("$label bottom", ink[3].toFloat(), rects.maxOf { it.bottom } * bitmap.height, 2f)
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            file.delete()
        }
    }

    private fun inkBounds(bitmap: Bitmap): IntArray {
        var left = bitmap.width
        var top = bitmap.height
        var right = 0
        var bottom = 0
        for (vertical in 0 until bitmap.height) for (horizontal in 0 until bitmap.width) {
            val pixel = bitmap.getPixel(horizontal, vertical)
            if (Color.red(pixel) < 100 && Color.green(pixel) < 100 && Color.blue(pixel) < 100) {
                left = minOf(left, horizontal)
                top = minOf(top, vertical)
                right = maxOf(right, horizontal + 1)
                bottom = maxOf(bottom, vertical + 1)
            }
        }
        assertTrue(right > left && bottom > top)
        return intArrayOf(left, top, right, bottom)
    }
}
