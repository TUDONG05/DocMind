package com.example.docmind.model.qa

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import kotlin.coroutines.coroutineContext

class QaApiClient(private val baseUrl: String, private val debug: Boolean) : QaApi {
    override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch {
        val result = post("/embeddings", JSONObject()
            .put("texts", JSONArray(texts))
            .put("task", if (query) "RETRIEVAL_QUERY" else "RETRIEVAL_DOCUMENT"))
        try {
            val model = result.getString("model")
            val dimensions = result.getInt("dimensions")
            val items = result.getJSONArray("vectors")
            require(model.isNotBlank() && model.length <= 200 && dimensions in 1..3072 && items.length() == texts.size)
            val vectors = (0 until items.length()).map { index ->
                val values = items.getJSONArray(index)
                require(values.length() == dimensions)
                FloatArray(dimensions) { values.getDouble(it).toFloat() }.also { require(RagMath.valid(it)) }
            }
            return EmbeddingBatch(model, vectors)
        } catch (_: Exception) { throw QaFailure("response") }
    }

    override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer {
        val result = post("/answer", JSONObject().put("question", question)
            .put("history", JSONArray(history.map { JSONObject().put("role", it.role).put("content", it.content) }))
            .put("sources", JSONArray(sources.map { JSONObject().put("id", it.id).put("text", it.text) })))
        try {
            val answer = result.getString("answer")
            val ids = result.getJSONArray("sourceIds")
            val sourceIds = (0 until ids.length()).map { ids.getString(it) }.distinct()
            val grounded = result.getBoolean("grounded")
            require(answer.isNotBlank() && answer.length <= 16000)
            require(sourceIds.all { id -> sources.any { it.id == id } })
            require(if (grounded) sourceIds.isNotEmpty() else sourceIds.isEmpty())
            return QaAnswer(answer, sourceIds, grounded)
        } catch (_: Exception) { throw QaFailure("response") }
    }

    override suspend fun summarize(title: String, content: String, language: String): DocumentSummaryResult {
        val safeTitle = title.trim().ifBlank { "document" }.take(300)
        val safeLanguage = if (language in setOf("vi", "en", "auto")) language else "auto"
        val result = post("/summarize", JSONObject()
            .put("title", safeTitle)
            .put("content", content)
            .put("language", safeLanguage))
        try {
            val summary = result.getString("summary").trim()
            val pointsJson = result.getJSONArray("keyPoints")
            val keyPoints = (0 until pointsJson.length())
                .map { pointsJson.getString(it).trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            require(summary.isNotBlank() && summary.length <= 16_000)
            require(keyPoints.isNotEmpty() && keyPoints.size <= 20 && keyPoints.all { it.length <= 2_000 })
            return DocumentSummaryResult(summary, keyPoints)
        } catch (_: Exception) { throw QaFailure("response") }
    }

    override suspend fun generateQuiz(title: String, content: String, questionCount: Int, language: String): List<com.example.docmind.model.quiz.QuizQuestion> {
        require(questionCount in 1..50)
        val result = post("/quiz", JSONObject()
            .put("title", title.trim().ifBlank { "document" }.take(300))
            .put("content", content)
            .put("questionCount", questionCount)
            .put("language", language.takeIf { it in setOf("vi", "en", "auto") } ?: "auto"))
        return try {
            val entries = result.getJSONArray("questions")
            val questions = (0 until entries.length()).map { index ->
                val item = entries.getJSONObject(index)
                val options = item.getJSONArray("options")
                val correct = item.get("correctAnswerIndex")
                require(correct is Int)
                fun text(key: String): String = (item.get(key) as? String)?.trim()
                    ?: throw IllegalArgumentException()
                com.example.docmind.model.quiz.QuizQuestion(
                    question = text("question"),
                    options = (0 until options.length()).map { option -> (options.get(option) as? String)?.trim() ?: throw IllegalArgumentException() },
                    correctAnswerIndex = correct,
                    explanation = text("explanation"),
                    evidence = text("evidence")
                )
            }
            com.example.docmind.model.quiz.QuizValidation.validateQuestions(questions, questionCount)
            require(questions.all { content.contains(it.evidence) })
            questions
        } catch (_: Exception) {
            throw QaFailure("response")
        }
    }

    private suspend fun post(path: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val uri = runCatching { URI(baseUrl.trimEnd('/') + path) }.getOrNull()
            ?: throw QaFailure("configuration")
        if (uri.userInfo != null || uri.fragment != null || uri.host == null ||
            !(uri.scheme == "https" || (debug && uri.scheme == "http" && uri.host in listOf("127.0.0.1", "localhost"))))
            throw QaFailure("configuration")
        val connection = uri.toURL().openConnection() as HttpURLConnection
        val requestContext = coroutineContext
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { connection.disconnect() }
        try {
            requestContext.ensureActive()
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = when (path) {
                "/summarize", "/quiz" -> 960_000
                "/embeddings" -> 300_000
                else -> 90_000
            }
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val input = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = ByteArrayOutputStream()
            input?.use {
                val buffer = ByteArray(8192)
                while (true) {
                    requestContext.ensureActive()
                    val count = it.read(buffer)
                    if (count < 0) break
                    val responseLimit = if (path == "/quiz") 2_097_152 else 1_048_576
                    if (bytes.size() + count > responseLimit) throw QaFailure("response")
                    bytes.write(buffer, 0, count)
                }
            }
            requestContext.ensureActive()
            if (status !in 200..299) {
                val responseCode = runCatching { JSONObject(bytes.toString("UTF-8")).optString("code") }.getOrNull()
                val code = responseCode?.takeIf { it in setOf("response", "large", "quota", "configuration", "quiz_insufficient") }
                    ?: when (status) { 413 -> "large"; 429 -> "quota"; 503 -> "configuration"; else -> "network" }
                throw QaFailure(code)
            }
            val result = try { JSONObject(bytes.toString("UTF-8")) } catch (_: Exception) { throw QaFailure("response") }
            continuation.resume(result)
        } catch (error: Exception) {
            if (continuation.isActive) {
                continuation.resumeWithException(if (error is java.io.IOException) QaFailure("network") else error)
            }
        } finally { connection.disconnect() }
        }
    }
}
