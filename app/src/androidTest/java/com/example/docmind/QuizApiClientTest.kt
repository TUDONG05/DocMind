package com.example.docmind

import com.example.docmind.model.qa.QaApiClient
import com.example.docmind.model.qa.QaFailure
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors

class QuizApiClientTest {
    @Test fun readsQuizOverRealHttp() = runBlocking {
        LocalResponse(payload()).use {
            val result = QaApiClient(it.url, true).generateQuiz("lesson.md", "Source evidence", 5, "vi")
            assertEquals(5, result.size)
            assertEquals("Question 0", result.first().question)
            assertEquals(listOf("A", "B", "C", "D"), result.first().options)
            assertEquals(1, result.first().correctAnswerIndex)
            assertEquals("Explanation 0", result.first().explanation)
            assertEquals("Source evidence", result.first().evidence)
        }
    }

    @Test fun rejectsInventedEvidenceAndNonIntegerAnswerIndex() = runBlocking {
        listOf(payload(evidence = "Invented evidence"), payload(index = 1.5), payload(index = "1")).forEach { body ->
            LocalResponse(body).use {
                val failure = runCatching {
                    QaApiClient(it.url, true).generateQuiz("lesson.md", "Source evidence", 5, "vi")
                }.exceptionOrNull()
                assertTrue(failure is QaFailure)
                assertEquals("response", (failure as QaFailure).code)
            }
        }
    }

    private fun payload(evidence: String = "Source evidence", index: Any = 1, count: Int = 5): String =
        JSONObject().put("questions", JSONArray(List(count) { number ->
            JSONObject().put("question", "Question $number")
                .put("options", JSONArray(listOf("A", "B", "C", "D")))
                .put("correctAnswerIndex", index).put("explanation", "Explanation $number")
                .put("evidence", evidence)
        })).toString()

    @Test fun preservesQuizValidationErrorsWithoutCallingThemNetworkFailures() = runBlocking {
        listOf("response" to "response", "quiz_insufficient" to "quiz_insufficient", "private_upstream_message" to "network").forEach { (code, expected) ->
            LocalResponse(JSONObject().put("code", code).toString(), 502).use {
                val failure = runCatching {
                    QaApiClient(it.url, true).generateQuiz("lesson.md", "Source evidence", 5, "vi")
                }.exceptionOrNull()
                assertTrue(failure is QaFailure)
                assertEquals(expected, (failure as QaFailure).code)
            }
        }
    }

    @Test fun readsFiftyQuestionsAndAllowsQuizResponsesAboveOneMiB() = runBlocking {
        val body = JSONObject(payload(count = 50)).put("padding", " ".repeat(1_048_576)).toString()
        LocalResponse(body).use {
            val result = QaApiClient(it.url, true).generateQuiz("lesson.md", "Source evidence", 50, "vi")
            assertEquals(50, result.size)
        }
    }

    @Test fun rejectsQuizResponsesAboveTwoMiB() = runBlocking {
        val body = JSONObject(payload()).put("padding", " ".repeat(2_097_152)).toString()
        LocalResponse(body).use {
            val failure = runCatching {
                QaApiClient(it.url, true).generateQuiz("lesson.md", "Source evidence", 5, "vi")
            }.exceptionOrNull()
            assertTrue(failure is QaFailure)
            assertEquals("response", (failure as QaFailure).code)
        }
    }

    private class LocalResponse(body: String, status: Int = 200) : Closeable {
        private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newSingleThreadExecutor()
        val url = "http://127.0.0.1:${server.localPort}"
        init {
            server.soTimeout = 5000
            executor.submit {
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val input = socket.getInputStream().bufferedReader()
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val bytes = body.toByteArray(Charsets.UTF_8)
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 $status Response\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes)
                        flush()
                    }
                }
            }
        }
        override fun close() {
            server.close()
            executor.shutdownNow()
        }
    }
}
