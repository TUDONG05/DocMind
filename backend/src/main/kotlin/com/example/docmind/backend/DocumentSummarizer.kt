package com.example.docmind.backend

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*

class DocumentSummarizer(
    private val generate: suspend (String, String, String, Boolean) -> JsonObject
) {
    suspend fun summarize(title: String, content: String, language: String): JsonObject = withTimeout(900_000) {
        if (content.length > MAX_DOCUMENT_CHARS) throw ApiError(HttpStatusCode.PayloadTooLarge, "large")
        require(content.isNotBlank())
        var remaining = content
        var level = 0
        while (remaining.length > PART_CHARS) {
            currentCoroutineContext().ensureActive()
            if (++level > 8) throw ApiError(HttpStatusCode.BadGateway, "response")
            val parts = splitContent(remaining)
            val summaries = parts.mapIndexed { index, part ->
                currentCoroutineContext().ensureActive()
                val result = generate(title, part, language, true)
                val overview = result.getValue("summary").jsonPrimitive.content
                val points = result.getValue("keyPoints").jsonArray.joinToString("\n") { it.jsonPrimitive.content }
                "Section ${index + 1}/${parts.size}\n$overview\n$points"
            }
            val combined = summaries.joinToString("\n\n")
            if (combined.length >= remaining.length) throw ApiError(HttpStatusCode.BadGateway, "response")
            remaining = combined
        }
        generate(title, remaining, language, false)
    }

    companion object {
        const val MAX_DOCUMENT_CHARS = 2_000_000
        const val PART_CHARS = 30_000

        internal fun splitContent(content: String): List<String> {
            val parts = mutableListOf<String>()
            var start = 0
            while (start < content.length) {
                var end = minOf(start + PART_CHARS, content.length)
                if (end < content.length) {
                    val minimum = start + PART_CHARS / 2
                    val paragraph = content.lastIndexOf("\n\n", end - 1)
                    val line = content.lastIndexOf('\n', end - 1)
                    val sentence = content.lastIndexOf(". ", end - 1)
                    end = when {
                        paragraph >= minimum -> paragraph + 2
                        line >= minimum -> line + 1
                        sentence >= minimum -> sentence + 2
                        else -> end
                    }.coerceAtMost(start + PART_CHARS)
                    if (content[end - 1].isHighSurrogate() && content[end].isLowSurrogate()) end--
                }
                parts += content.substring(start, end)
                start = end
            }
            return parts
        }
    }
}
