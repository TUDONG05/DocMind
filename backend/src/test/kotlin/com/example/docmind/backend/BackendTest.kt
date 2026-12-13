package com.example.docmind.backend

import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.testApplication
import org.junit.Assert.*
import org.junit.Test

class BackendTest {
    @Test fun rejectsMissingFieldsAndNonStringQuestions() = testApplication {
        application { qaModule(object: Gateway {
            override suspend fun embed(request: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject = error("must not call")
            override suspend fun answer(request: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject = error("must not call")
            override suspend fun summarize(request: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject = error("must not call")
        }) }
        assertEquals(HttpStatusCode.BadRequest, client.post("/embeddings") { setBody("{}") }.status)
        assertEquals(HttpStatusCode.BadRequest, client.post("/answer") {
            setBody("""{"question":123,"history":[],"sources":[{"id":"s1","text":"hello"}]}""")
        }.status)
        assertEquals(HttpStatusCode.BadRequest, client.post("/summarize") {
            setBody("""{"title":"doc.pdf","content":""}""")
        }.status)
        assertEquals(HttpStatusCode.BadRequest, client.post("/summarize") {
            setBody("""{"title":"doc.pdf","content":"hello","language":"fr"}""")
        }.status)
    }
    @Test fun rejectsOversizedBody() = testApplication {
        application { qaModule() }
        assertEquals(HttpStatusCode.PayloadTooLarge,client.post("/embeddings") { setBody(" ".repeat(262145)) }.status)
        assertEquals(HttpStatusCode.PayloadTooLarge,client.post("/summarize") { setBody(" ".repeat(16 * 1024 * 1024 + 1)) }.status)
    }

    @Test fun acceptsEntireLongSummaryContentAndRejectsOversizedText() = testApplication {
        var received = ""
        application { qaModule(object : Gateway {
            override suspend fun embed(request: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject = error("unused")
            override suspend fun answer(request: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject = error("unused")
            override suspend fun summarize(request: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
                received = request["content"].toString()
                return request
            }
        }) }
        val content = "a".repeat(250_000) + "FINAL"
        assertEquals(HttpStatusCode.OK, client.post("/summarize") {
            setBody("""{"title":"long.txt","content":"$content","language":"vi"}""")
        }.status)
        assertTrue(received.endsWith("FINAL\""))
        assertEquals(HttpStatusCode.PayloadTooLarge, client.post("/summarize") {
            setBody("""{"title":"long.txt","content":"${"a".repeat(DocumentSummarizer.MAX_DOCUMENT_CHARS + 1)}"}""")
        }.status)
    }

    @Test fun healthDoesNotNeedApiKey() = testApplication {
        application { qaModule() }
        assertEquals(HttpStatusCode.OK, client.get("/health").status)
    }
    @Test fun rejectsInvalidEmbeddingBeforeCallingGemini() = testApplication {
        application { qaModule() }
        val response = client.post("/embeddings") {
            contentType(ContentType.Application.Json)
            setBody("""{"texts":[],"task":"RETRIEVAL_QUERY"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, response.status)
    }
    @Test fun rejectsUnsupportedTaskAndTooManySources() = testApplication {
        application { qaModule() }
        assertEquals(HttpStatusCode.BadRequest, client.post("/embeddings") {
            setBody("""{"texts":["hello"],"task":"UNKNOWN"}""")
        }.status)
        assertEquals(HttpStatusCode.BadRequest, client.post("/answer") {
            setBody("""{"question":"hello","sources":[],"history":[]}""")
        }.status)
    }
}
