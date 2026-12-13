package com.example.docmind.backend

import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class QuizRouteTest {
    private fun request(count: JsonElement = JsonPrimitive(5)) = buildJsonObject {
        put("title", "doc.pdf"); put("content", "Original fact"); put("language", "vi"); put("questionCount", count)
    }

    @Test fun forwardsValidCountsAndRejectsInvalidFieldsBeforeGateway() = testApplication {
        var calls = 0
        application { qaModule(object : Gateway {
            override suspend fun embed(request: JsonObject): JsonObject = error("unused")
            override suspend fun answer(request: JsonObject): JsonObject = error("unused")
            override suspend fun summarize(request: JsonObject): JsonObject = error("unused")
            override suspend fun quiz(request: JsonObject): JsonObject { calls++; return request }
        }) }
        for (count in listOf(1, 5, 10, 20, 50)) {
            assertEquals(HttpStatusCode.OK, client.post("/quiz") { setBody(request(JsonPrimitive(count)).toString()) }.status)
        }
        val invalid = listOf(
            request(JsonPrimitive(0)), request(JsonPrimitive(51)), request(JsonPrimitive(-1)),
            request(JsonPrimitive("5")), request(JsonPrimitive(5.5)), request(JsonPrimitive(2147483648L)),
            request(JsonPrimitive(1.0)),
            JsonObject(request() - "questionCount"), JsonObject(request() - "content"), JsonObject(request() - "language"),
            JsonObject(request() + ("content" to JsonPrimitive(123))),
            JsonObject(request() + ("content" to JsonPrimitive(""))),
            JsonObject(request() + ("title" to JsonPrimitive("x".repeat(301)))),
            JsonObject(request() + ("language" to JsonNull)),
            JsonObject(request() + ("language" to JsonPrimitive("fr")))
        )
        for (body in invalid) {
            assertEquals(HttpStatusCode.BadRequest, client.post("/quiz") { setBody(body.toString()) }.status)
        }
        assertEquals(5, calls)
    }

    @Test fun rejectsOversizedTextAndBody() = testApplication {
        application { qaModule() }
        assertEquals(HttpStatusCode.PayloadTooLarge, client.post("/quiz") {
            setBody(JsonObject(request() + ("content" to JsonPrimitive("a".repeat(2_000_001)))).toString())
        }.status)
        assertEquals(HttpStatusCode.PayloadTooLarge, client.post("/quiz") {
            setBody(" ".repeat(16 * 1024 * 1024 + 1))
        }.status)
    }

    @Test fun returnsInsufficientContentWithoutChangingItsStatus() = testApplication {
        application { qaModule(object : Gateway {
            override suspend fun embed(request: JsonObject): JsonObject = error("unused")
            override suspend fun answer(request: JsonObject): JsonObject = error("unused")
            override suspend fun summarize(request: JsonObject): JsonObject = error("unused")
            override suspend fun quiz(request: JsonObject): JsonObject = throw ApiError(HttpStatusCode.UnprocessableEntity, "quiz_insufficient")
        }) }
        val response = client.post("/quiz") { setBody(request().toString()) }
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertTrue(response.bodyAsText().contains("quiz_insufficient"))
    }

    @Test fun returnsSanitizedQuotaFailure() = testApplication {
        application { qaModule(object : Gateway {
            override suspend fun embed(request: JsonObject): JsonObject = error("unused")
            override suspend fun answer(request: JsonObject): JsonObject = error("unused")
            override suspend fun summarize(request: JsonObject): JsonObject = error("unused")
            override suspend fun quiz(request: JsonObject): JsonObject = throw ApiError(HttpStatusCode.TooManyRequests, "quota")
        }) }
        assertEquals(HttpStatusCode.TooManyRequests, client.post("/quiz") { setBody(request().toString()) }.status)
    }
}
