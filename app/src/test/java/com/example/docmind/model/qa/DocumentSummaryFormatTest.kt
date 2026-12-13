package com.example.docmind.model.qa

import com.example.docmind.model.source.CanonicalBlock
import com.example.docmind.model.source.CanonicalDocument
import com.example.docmind.model.source.SourceKind
import com.example.docmind.model.source.SourceSpan
import org.junit.Assert.*
import org.junit.Test

class DocumentSummaryFormatTest {
    @Test fun formatsSpreadsheetBlocksWithSheetAndCellReference() {
        val doc = CanonicalDocument(
            fingerprint = "abc",
            sourceVersion = "v1",
            kind = SourceKind.XLSX,
            blocks = listOf(
                CanonicalBlock("CNTT", SourceSpan(0, 4, sheetId = "1", sheetName = "DiemChuan", cellReference = "A2")),
                CanonicalBlock("28.93", SourceSpan(0, 5, sheetId = "1", sheetName = "DiemChuan", cellReference = "B2"))
            )
        )
        val content = DocumentSummaryService.buildSummaryContent(doc)
        assertEquals("[DiemChuan!A2] CNTT\n[DiemChuan!B2] 28.93", content)
    }

    @Test fun oversizedContentFailsInsteadOfReturningPartialText() {
        val text = "a".repeat(DocumentSummaryService.MAX_SUMMARY_CHARS + 1)
        val doc = CanonicalDocument(
            fingerprint = "abc",
            sourceVersion = "v1",
            kind = SourceKind.TEXT,
            blocks = listOf(CanonicalBlock(text, SourceSpan(0, text.length)))
        )
        val failure = runCatching { DocumentSummaryService.buildSummaryContent(doc) }.exceptionOrNull()
        assertTrue(failure is QaFailure)
        assertEquals("large", (failure as QaFailure).code)
    }

    @Test fun preservesLongDocumentTailAndRoundTripsKeyPoints() {
        val prefix = "a".repeat(250_000)
        val emoji = "\uD83D\uDE00"
        val doc = CanonicalDocument(
            fingerprint = "abc",
            sourceVersion = "v1",
            kind = SourceKind.TEXT,
            blocks = listOf(CanonicalBlock(prefix + emoji, SourceSpan(0, prefix.length + emoji.length)))
        )
        assertEquals(prefix + emoji, DocumentSummaryService.buildSummaryContent(doc))

        val points = listOf("Point 1", "Point 2")
        val decoded = DocumentSummaryService.decodeKeyPoints(DocumentSummaryService.encodeKeyPoints(points))
        assertEquals(points, decoded)
    }
}
