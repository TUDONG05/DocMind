package com.example.docmind.backend

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class DocumentSummarizerTest {
    private fun result(summary: String) = buildJsonObject {
        put("summary", summary)
        put("keyPoints", buildJsonArray { add("Important finding") })
    }

    @Test fun shortDocumentUsesOneCall() = runBlocking {
        var calls = 0
        val summarizer = DocumentSummarizer { title, content, language, intermediate ->
            calls++
            assertEquals("doc.md", title)
            assertEquals("Entire document", content)
            assertEquals("vi", language)
            assertFalse(intermediate)
            result("Done")
        }
        assertEquals("Done", summarizer.summarize("doc.md", "Entire document", "vi")["summary"]!!.jsonPrimitive.content)
        assertEquals(1, calls)
    }

    @Test fun chunksPreserveEveryCharacterAndUnicode() {
        val content = "a".repeat(DocumentSummarizer.PART_CHARS - 1) + "😀" +
            "\n\n" + "Nội dung. ".repeat(35_000) + "FINAL CONCLUSION"
        val parts = DocumentSummarizer.splitContent(content)
        assertEquals(content, parts.joinToString(""))
        assertTrue(parts.all { it.length <= DocumentSummarizer.PART_CHARS })
        assertTrue(parts.none { it.first().isLowSurrogate() || it.last().isHighSurrogate() })
        assertTrue(parts.last().endsWith("FINAL CONCLUSION"))
        val paragraphs = DocumentSummarizer.splitContent("a".repeat(20_000) + "\n\n" + "b".repeat(20_000))
        assertTrue(paragraphs.first().endsWith("\n\n"))
    }

    @Test fun multipleLevelsCarryFinalSectionIntoFinalSynthesis() = runBlocking {
        val original = "a".repeat(299_980) + " FINAL CONCLUSION"
        val calls = mutableListOf<Pair<String, Boolean>>()
        val summarizer = DocumentSummarizer { _, content, language, intermediate ->
            assertEquals("en", language)
            calls += content to intermediate
            if (intermediate) result(content.take(1_800) + content.takeLast(1_800))
            else result(content)
        }
        val output = summarizer.summarize("large.txt", original, "en")
        val originalParts = DocumentSummarizer.splitContent(original)
        assertEquals(originalParts, calls.take(originalParts.size).map { it.first })
        assertTrue(calls.size > originalParts.size + 1)
        assertTrue(calls.dropLast(1).all { it.second })
        assertFalse(calls.last().second)
        assertTrue(calls.all { it.first.length <= DocumentSummarizer.PART_CHARS })
        assertTrue(output["summary"]!!.jsonPrimitive.content.contains("FINAL CONCLUSION"))
    }

    @Test fun failureOrCancellationDoesNotProducePartialResult() = runBlocking {
        for (failure in listOf(ApiError(HttpStatusCode.TooManyRequests, "quota"), CancellationException("cancelled"))) {
            var calls = 0
            val summarizer = DocumentSummarizer { _, _, _, intermediate ->
                assertTrue(intermediate)
                if (++calls == 2) throw failure
                result("First section")
            }
            val thrown = runCatching { summarizer.summarize("doc", "a".repeat(90_000), "auto") }.exceptionOrNull()
            assertEquals(failure.javaClass, thrown?.javaClass)
            assertEquals(failure.message, thrown?.message)
            assertEquals(2, calls)
        }
    }

    @Test fun oversizedDocumentFailsBeforeGeminiCall() = runBlocking {
        val summarizer = DocumentSummarizer { _, _, _, _ -> error("Must not call") }
        val failure = runCatching {
            summarizer.summarize("doc", "a".repeat(DocumentSummarizer.MAX_DOCUMENT_CHARS + 1), "auto")
        }.exceptionOrNull()
        assertTrue(failure is ApiError)
        assertEquals(HttpStatusCode.PayloadTooLarge, (failure as ApiError).status)
    }

    @Test fun nonShrinkingResponsesFailInsteadOfLooping() = runBlocking {
        val summarizer = DocumentSummarizer { _, content, _, _ -> result(content) }
        val failure = runCatching { summarizer.summarize("doc", "a".repeat(60_000), "auto") }.exceptionOrNull()
        assertTrue(failure is ApiError)
    }
}
