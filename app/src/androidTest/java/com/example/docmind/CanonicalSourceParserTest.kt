package com.example.docmind

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.docmind.model.source.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class CanonicalSourceParserTest {
    private fun archive(entries: Map<String, String>): ByteArray =
        ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                entries.forEach { (path, content) ->
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(content.toByteArray())
                    zip.closeEntry()
                }
            }
        }.toByteArray()

    @Test fun wordKeepsRepeatedParagraphAndTableIdentity() = runBlocking {
        val bytes = archive(mapOf("word/document.xml" to
            """<w:document xmlns:w="urn:word"><w:body><w:p><w:r><w:t>trùng</w:t></w:r></w:p><w:p/><w:p><w:r><w:t>trùng</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>ô đích</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>"""))
        val document = CanonicalDocumentParser.parse(bytes, "docx")
        assertEquals(listOf(0, 2, 3), document.blocks.map { it.span.blockIndex })
        val cell = document.blocks.last()
        assertEquals(0, cell.span.row)
        assertEquals(0, cell.span.column)
        assertEquals("ô đích", document.evidence(SourceLocator(SourceKind.DOCX, listOf(cell.span))))
    }

    @Test fun workbookUsesRelationshipAndActualSparseCellCoordinates() = runBlocking {
        val bytes = archive(mapOf(
            "xl/workbook.xml" to """<workbook xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Điểm" sheetId="9" r:id="rId7"/><sheet name="Khác" sheetId="3" r:id="rId2"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId7" Target="worksheets/custom.xml"/><Relationship Id="rId2" Target="worksheets/other.xml"/></Relationships>""",
            "xl/worksheets/custom.xml" to """<worksheet><sheetData><row r="12"><c r="C12" t="inlineStr"><is><t>29,23</t></is></c><c r="AZ12" t="inlineStr"><is><t>đích xa</t></is></c></row></sheetData></worksheet>""",
            "xl/worksheets/other.xml" to """<worksheet><sheetData><row r="2"><c r="A2" t="inlineStr"><is><t>trùng</t></is></c></row></sheetData></worksheet>"""
        ))
        val document = CanonicalDocumentParser.parse(bytes, "xlsx")
        val target = document.blocks.first().span
        assertEquals("9", target.sheetId)
        assertEquals("Điểm", target.sheetName)
        assertEquals("C12", target.cellReference)
        assertEquals(11, target.row)
        assertEquals(2, target.column)
        assertEquals(51, document.blocks[1].span.column)
        document.chunks().forEach { assertEquals(it.text, document.evidence(SourceLocator.decode(it.locatorPayload!!))) }
    }

    @Test fun summaryExtractionReadsPastEmbeddingLimit() = runBlocking {
        val content = "a".repeat(250_000) + " KET LUAN CUOI"
        val bytes = content.toByteArray()
        val failure = runCatching { CanonicalDocumentParser.parse(bytes, "txt") }.exceptionOrNull()
        assertTrue(failure is com.example.docmind.model.qa.QaFailure)
        assertEquals("large", (failure as com.example.docmind.model.qa.QaFailure).code)
        val document = CanonicalDocumentParser.parse(bytes, "txt", maxTextChars = 2_000_000)
        assertEquals(content, document.text)
        val oversized = runCatching {
            CanonicalDocumentParser.parse(bytes, "txt", maxTextChars = 240_000)
        }.exceptionOrNull()
        assertTrue(oversized is com.example.docmind.model.qa.QaFailure)
    }

    @Test fun normalizesBomCrLfAndPreservesVietnameseUtf16Ranges() = runBlocking {
        val document = CanonicalDocumentParser.parse("\uFEFFdòng 1\r\nViệt Nam 👩‍💻\r".toByteArray(), "md")
        assertEquals("dòng 1\nViệt Nam 👩‍💻\n", document.text)
        assertEquals("Việt Nam", document.evidence(SourceLocator(SourceKind.TEXT, listOf(SourceSpan(7, 15)))))
    }
}
