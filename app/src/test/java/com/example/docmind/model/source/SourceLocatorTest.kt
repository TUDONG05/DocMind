package com.example.docmind.model.source

import org.junit.Assert.*
import org.junit.Test

class SourceLocatorTest {
    @Test fun roundTripsTypedMultiSpanLocations() {
        val cases = listOf(
            SourceLocator(SourceKind.PDF, listOf(SourceSpan(2, 8, pageNumber = 12))),
            SourceLocator(SourceKind.DOCX, listOf(SourceSpan(0, 3, blockIndex = 8),
                SourceSpan(1, 4, blockIndex = 9, tableIndex = 1, row = 2, column = 3))),
            SourceLocator(SourceKind.XLSX, listOf(SourceSpan(0, 4, sheetId = "9", sheetName = "Điểm thi",
                row = 11, column = 2, cellReference = "C12"))),
            SourceLocator(SourceKind.TEXT, listOf(SourceSpan(0, 8)))
        )
        cases.forEach { assertEquals(it, SourceLocator.decode(it.encode())) }
    }

    @Test fun rejectsUnknownMalformedAndOversizedLocators() {
        listOf("", "f", "00xx", "00000002", "0".repeat(65_538)).forEach {
            assertTrue(runCatching { SourceLocator.decode(it) }.isFailure)
        }
        assertTrue(runCatching { SourceSpan(4, 4) }.isFailure)
        assertTrue(runCatching { SourceLocator(SourceKind.PDF, listOf(SourceSpan(0, 2))) }.isFailure)
        assertTrue(runCatching { SourceLocator(SourceKind.TEXT, List(257) { SourceSpan(0, 1) }) }.isFailure)
    }

    @Test fun repeatedPassagesUseBlockIdentityAndKeepCompleteEvidence() {
        val document = CanonicalDocument("hash", "v", SourceKind.DOCX,
            listOf(CanonicalBlock("same passage", SourceSpan(0, 12, blockIndex = 0)),
                CanonicalBlock("same passage", SourceSpan(0, 12, blockIndex = 4))))
        val locator = SourceLocator(SourceKind.DOCX, listOf(SourceSpan(5, 12, blockIndex = 4)))
        assertEquals("passage", document.evidence(locator))
        assertTrue(runCatching {
            document.evidence(SourceLocator(SourceKind.DOCX, listOf(SourceSpan(0, 30, blockIndex = 4))))
        }.isFailure)
        document.chunks().forEach { chunk ->
            assertEquals(chunk.text, document.evidence(SourceLocator.decode(chunk.locatorPayload!!)))
            assertEquals("hash", chunk.sourceFingerprint)
        }
    }

    @Test fun splitsBeforeSpanLimitAndNeverLosesEvidence() {
        val blocks = List(400) { index -> CanonicalBlock("x", SourceSpan(0, 1, blockIndex = index)) }
        val document = CanonicalDocument("hash", "v", SourceKind.DOCX, blocks)
        val chunks = document.chunks()
        assertTrue(chunks.size > 1)
        val covered = mutableSetOf<Int>()
        chunks.forEach { chunk ->
            val locator = SourceLocator.decode(chunk.locatorPayload!!)
            assertTrue(locator.spans.size <= 256)
            assertTrue(chunk.text.length <= 1200)
            assertEquals(chunk.text, document.evidence(locator))
            covered += locator.spans.map { it.blockIndex!! }
        }
        assertEquals((0..399).toSet(), covered)
    }

    @Test fun unicodeRangesRoundTripWithoutDroppingCharacters() {
        val text = "Đáp án 👩‍💻\n".repeat(300)
        val document = CanonicalDocument("hash", "v", SourceKind.TEXT,
            listOf(CanonicalBlock(text, SourceSpan(0, text.length))))
        val chunks = document.chunks()
        chunks.forEach { chunk ->
            assertFalse(chunk.text.first().isLowSurrogate())
            assertFalse(chunk.text.last().isHighSurrogate())
            assertEquals(chunk.text, document.evidence(SourceLocator.decode(chunk.locatorPayload!!)))
        }
    }
}
