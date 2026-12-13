package com.example.docmind.backend

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class DocumentQuizGeneratorTest {
    private fun question(number: Int, evidenceId: String = "p1") = buildJsonObject {
        put("question", "Question $number?")
        put("options", buildJsonArray { add("Correct"); add("Second"); add("Third"); add("Fourth") })
        put("correctAnswerIndex", 0)
        put("explanation", "The source states the correct fact.")
        put("evidenceId", evidenceId)
    }

    private fun response(questions: List<JsonObject>, finishReason: String = "STOP") = buildJsonObject {
        put("candidates", buildJsonArray { add(buildJsonObject {
            put("finishReason", finishReason)
            put("content", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject {
                put("text", buildJsonObject { put("questions", JsonArray(questions)) }.toString())
            }) }) })
        }) })
    }

    @Test fun validFiveAndTenQuestionQuizzesUseStructuredGeminiGateway() = runBlocking {
        for (count in listOf(5, 10)) {
            val client = HttpClient(MockEngine { request ->
                assertEquals("test-key", request.headers["x-goog-api-key"])
                respond(response(List(count) { question(it) }).toString(),
                    headers = headersOf(HttpHeaders.ContentType, "application/json"))
            })
            try {
                val result = GeminiGateway(client, "test-key").quiz(buildJsonObject {
                    put("title", "doc"); put("content", "Original fact"); put("language", "vi"); put("questionCount", count)
                })
                assertEquals(count, result.getValue("questions").jsonArray.size)
                assertEquals(0, result.getValue("questions").jsonArray.first().jsonObject["correctAnswerIndex"]!!.jsonPrimitive.int)
            } finally { client.close() }
        }
    }

    @Test fun samplesLongDocumentsIncludingFinalSectionWithoutSendingOversizedParts() = runBlocking {
        val seen = mutableListOf<String>()
        var number = 0
        val generator = DocumentQuizGenerator { request ->
            val prompt = request.getValue("contents").jsonArray.first().jsonObject
                .getValue("parts").jsonArray.first().jsonObject.getValue("text").jsonPrimitive.content
            val payload = Json.parseToJsonElement(prompt).jsonObject
            assertFalse(payload.containsKey("content"))
            val passages = payload.getValue("passages").jsonArray
            val part = passages.joinToString("") { it.jsonObject.getValue("text").jsonPrimitive.content }
            assertTrue(part.length <= DocumentSummarizer.PART_CHARS)
            seen += part
            val count = request.getValue("generationConfig").jsonObject.getValue("responseSchema").jsonObject
                .getValue("properties").jsonObject.getValue("questions").jsonObject.getValue("maxItems").jsonPrimitive.int
            response(List(count) { question(number++, passages.last().jsonObject.getValue("id").jsonPrimitive.content) })
        }
        val content = "BEGIN " + "a".repeat(400_000) + " FINAL CONCLUSION"
        assertEquals(5, generator.generate("long", content, "en", 5)["questions"]!!.jsonArray.size)
        assertEquals(5, seen.size)
        assertTrue(seen.first().startsWith("BEGIN "))
        assertTrue(seen.last().endsWith("FINAL CONCLUSION"))
    }

    @Test fun batchesTwentyAndFiftyQuestionsAndExcludesAllEarlierQuestions() = runBlocking {
        for (total in listOf(20, 50)) {
            var calls = 0
            val generated = mutableListOf<String>()
            val generator = DocumentQuizGenerator { request ->
                val payload = userPayload(request)
                val previous = payload.getValue("previousQuestions").jsonArray.map { it.jsonPrimitive.content }
                assertEquals(generated, previous)
                val schema = questionSchema(request)
                assertEquals(0, schema.getValue("minItems").jsonPrimitive.int)
                val count = schema.getValue("maxItems").jsonPrimitive.int
                assertTrue(count in 1..10)
                val batch = List(count) { question(generated.size + it) }
                generated += batch.map { it.getValue("question").jsonPrimitive.content }
                calls++
                response(batch)
            }
            val result = generator.generate("doc", "Original fact", "vi", total).getValue("questions").jsonArray
            assertEquals(total, result.size)
            assertEquals(total / 10, calls)
            assertEquals(total, result.map { it.jsonObject.getValue("question") }.distinct().size)
        }
    }

    @Test fun generatesOneQuestionFromLongSourceWithoutDividingByZero() = runBlocking {
        var calls = 0
        val generator = DocumentQuizGenerator { request ->
            calls++
            assertEquals(1, questionSchema(request).getValue("maxItems").jsonPrimitive.int)
            response(listOf(question(1)))
        }
        assertEquals(1, generator.generate("long", "BEGIN " + "a".repeat(180_000) + " END", "en", 1)
            .getValue("questions").jsonArray.size)
        assertEquals(1, calls)
    }

    @Test fun emptyBatchSignalsInsufficientContentButPartialAndDuplicateBatchesAreRejected() = runBlocking {
        val emptyFailure = runCatching {
            DocumentQuizGenerator { response(emptyList()) }.generate("doc", "fact", "vi", 20)
        }.exceptionOrNull() as ApiError
        assertEquals(HttpStatusCode.UnprocessableEntity, emptyFailure.status)
        assertEquals("quiz_insufficient", emptyFailure.code)
        for (secondBatch in listOf(emptyList(), List(9) { question(it + 10) }, List(10) { question(it) })) {
            var calls = 0
            val failure = runCatching {
                DocumentQuizGenerator {
                    response(if (++calls == 1) List(10) { question(it) } else secondBatch)
                }.generate("doc", "fact", "vi", 20)
            }.exceptionOrNull() as ApiError
            assertEquals(if (secondBatch.isEmpty()) HttpStatusCode.UnprocessableEntity else HttpStatusCode.BadGateway, failure.status)
            assertEquals(2, calls)
        }
    }

    @Test fun invalidCountsFailBeforeGeminiAndCancellationStopsLaterBatches() = runBlocking {
        var calls = 0
        val generator = DocumentQuizGenerator { calls++; response(List(10) { question(it) }) }
        for (count in listOf(0, -1, 51, Int.MAX_VALUE)) {
            assertTrue(runCatching { generator.generate("doc", "fact", "vi", count) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertEquals(0, calls)
        val failure = runCatching {
            DocumentQuizGenerator {
                if (++calls == 2) throw CancellationException("cancel")
                response(List(10) { question(it) })
            }.generate("doc", "fact", "vi", 50)
        }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(2, calls)
    }

    private fun userPayload(request: JsonObject): JsonObject = Json.parseToJsonElement(
        request.getValue("contents").jsonArray.first().jsonObject.getValue("parts").jsonArray.first()
            .jsonObject.getValue("text").jsonPrimitive.content
    ).jsonObject

    private fun questionSchema(request: JsonObject): JsonObject = request.getValue("generationConfig").jsonObject
        .getValue("responseSchema").jsonObject.getValue("properties").jsonObject.getValue("questions").jsonObject

    @Test fun resolvesEvidenceIdsToExactOriginalMarkdownUnicodeAndWhitespace() = runBlocking {
        val original = "  # Tiêu đề 😀\r\n\t**Dữ kiện:**  Giữ  nguyên khoảng trắng.\r\n" +
            "a".repeat(1444) + "😀" + "\n\nKết luận: dữ liệu gốc.  "
        var suppliedPassages = emptyList<JsonObject>()
        val generator = DocumentQuizGenerator { request ->
            val prompt = request.getValue("contents").jsonArray.first().jsonObject
                .getValue("parts").jsonArray.first().jsonObject.getValue("text").jsonPrimitive.content
            val payload = Json.parseToJsonElement(prompt).jsonObject
            assertFalse(payload.containsKey("content"))
            suppliedPassages = payload.getValue("passages").jsonArray.map { it.jsonObject }
            val schemaIds = request.getValue("generationConfig").jsonObject.getValue("responseSchema").jsonObject
                .getValue("properties").jsonObject.getValue("questions").jsonObject.getValue("items").jsonObject
                .getValue("properties").jsonObject.getValue("evidenceId").jsonObject.getValue("enum").jsonArray
            assertEquals(suppliedPassages.map { it.getValue("id") }, schemaIds.toList())
            response(List(5) { question(it, suppliedPassages[it % suppliedPassages.size].getValue("id").jsonPrimitive.content) })
        }
        val result = generator.generate("markdown.md", original, "vi", 5)
        val texts = suppliedPassages.map { it.getValue("text").jsonPrimitive.content }
        assertEquals(original, texts.joinToString(""))
        assertTrue(texts.all { it.isNotBlank() && it.length <= 1500 && original.contains(it) })
        assertTrue(texts.none { it.first().isLowSurrogate() || it.last().isHighSurrogate() })
        result.getValue("questions").jsonArray.forEachIndexed { index, item ->
            val question = item.jsonObject
            assertEquals(texts[index % texts.size], question.getValue("evidence").jsonPrimitive.content)
            assertFalse(question.containsKey("evidenceId"))
        }
    }

    @Test fun doesNotSendBlankPassagesOrTrimOriginalEvidence() = runBlocking {
        val original = " ".repeat(3000) + "\t# Original 😀 fact\r\n  "
        val generator = DocumentQuizGenerator { request ->
            val prompt = request.getValue("contents").jsonArray.first().jsonObject
                .getValue("parts").jsonArray.first().jsonObject.getValue("text").jsonPrimitive.content
            val passages = Json.parseToJsonElement(prompt).jsonObject.getValue("passages").jsonArray
            assertEquals(1, passages.size)
            assertEquals("\t# Original 😀 fact\r\n  ", passages.first().jsonObject.getValue("text").jsonPrimitive.content)
            response(List(5) { question(it) })
        }
        val questions = generator.generate("doc", original, "auto", 5).getValue("questions").jsonArray
        assertEquals("\t# Original 😀 fact\r\n  ", questions.first().jsonObject.getValue("evidence").jsonPrimitive.content)
    }

    @Test fun rejectsInvalidGroundingSchemaCountsAndTruncation() = runBlocking {
        val valid = List(5) { question(it) }
        val first = valid.first()
        val invalidQuestions = listOf(
            first + ("evidenceId" to JsonPrimitive("invented")),
            first - "evidenceId",
            first + ("evidenceId" to JsonPrimitive(" ")),
            first + ("evidenceId" to JsonPrimitive(" p1")),
            first + ("evidenceId" to JsonPrimitive("p1 ")),
            first + ("evidenceId" to JsonPrimitive(1)),
            first + ("evidenceId" to JsonPrimitive("p2")),
            first + ("correctAnswerIndex" to JsonPrimitive(4)),
            first + ("correctAnswerIndex" to JsonPrimitive("0")),
            first + ("options" to buildJsonArray { add("same"); add("Same"); add("x"); add("y") }),
            first + ("options" to buildJsonArray { add("one"); add("two"); add("three") }),
            first + ("question" to JsonPrimitive(" ")),
            first + ("question" to JsonPrimitive("x".repeat(2001))),
            first + ("explanation" to JsonPrimitive("x".repeat(3001))),
            first + ("explanation" to JsonPrimitive(4)),
            first + ("options" to buildJsonArray { add("x".repeat(501)); add("a"); add("b"); add("c") })
        )
        val invalidResponses = invalidQuestions.map { response(listOf(JsonObject(it)) + valid.drop(1)) } +
            listOf(response(valid.take(4)), response(List(5) { first }), response(valid, "MAX_TOKENS"), buildJsonObject {})
        for (invalid in invalidResponses) {
            val failure = runCatching { DocumentQuizGenerator { invalid }.generate("doc", "Original fact", "auto", 5) }.exceptionOrNull()
            assertTrue("Must reject $invalid", failure is ApiError)
            assertEquals(HttpStatusCode.BadGateway, (failure as ApiError).status)
        }
    }

    @Test fun preservesQuotaErrorsAndDoesNotReturnPartialQuizzes() = runBlocking {
        var calls = 0
        val failure = runCatching {
            DocumentQuizGenerator {
                if (++calls == 2) throw ApiError(HttpStatusCode.TooManyRequests, "quota")
                response(listOf(question(calls)))
            }.generate("doc", "a".repeat(180_000), "auto", 5)
        }.exceptionOrNull()
        assertTrue(failure is ApiError)
        assertEquals(HttpStatusCode.TooManyRequests, (failure as ApiError).status)
        assertEquals(2, calls)
        val client = HttpClient(MockEngine { respond("private upstream body", HttpStatusCode.TooManyRequests) })
        try {
            val quota = runCatching {
                GeminiGateway(client, "test-key").quiz(buildJsonObject {
                    put("title", "doc"); put("content", "fact"); put("language", "vi"); put("questionCount", 5)
                })
            }.exceptionOrNull()
            assertTrue(quota is ApiError)
            assertEquals("quota", (quota as ApiError).code)
            assertFalse(quota.message.orEmpty().contains("private"))
        } finally { client.close() }
    }

    @Test fun oversizedContentAndCancellationFailWithoutCallingAgain() = runBlocking {
        var calls = 0
        val generator = DocumentQuizGenerator { calls++; throw CancellationException("cancel") }
        val large = runCatching { generator.generate("doc", "x".repeat(2_000_001), "vi", 5) }.exceptionOrNull()
        assertEquals(HttpStatusCode.PayloadTooLarge, (large as ApiError).status)
        assertEquals(0, calls)
        assertTrue(runCatching { generator.generate("doc", "fact", "vi", 5) }.exceptionOrNull() is CancellationException)
        assertEquals(1, calls)
    }
}
