package com.example.docmind.model.qa

import com.example.docmind.model.quiz.QuizAttempt
import com.example.docmind.model.quiz.QuizQuestion
import com.example.docmind.model.quiz.QuizSource
import com.example.docmind.model.quiz.QuizValidation
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.repository.QuizRepository
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

class DocumentQuizService(
    private val documents: DocMindRepository,
    private val quizzes: QuizRepository,
    private val extractor: DocumentTextExtractor,
    private val api: QaApi
) {
    suspend fun generate(userId: Long, documentId: Long, questionCount: Int, language: String): QuizAttempt =
        generate(userId, listOf(documentId), questionCount, language)

    suspend fun generate(userId: Long, documentIds: List<Long>, questionCount: Int, language: String): QuizAttempt {
        if (questionCount !in QuizValidation.MIN_QUESTIONS..QuizValidation.MAX_QUESTIONS) throw QaFailure("quiz_count")
        if (documentIds.isEmpty() || documentIds.size > QuizValidation.MAX_SOURCES || documentIds.distinct().size != documentIds.size) {
            throw QaFailure("quiz_sources_limit")
        }
        if (questionCount < documentIds.size) throw QaFailure("quiz_count_sources")
        return try {
            withTimeout(900_000) {
                val prepared = mutableListOf<Pair<QuizSource, String>>()
                var totalChars = 0
                for (documentId in documentIds.sorted()) {
                    currentCoroutineContext().ensureActive()
                    val document = documents.ownedDocument(userId, documentId)
                    val source = extractor.extractCanonical(document, DocumentSummaryService.MAX_SUMMARY_CHARS)
                    val content = DocumentSummaryService.buildSummaryContent(source)
                    if (content.isBlank()) throw QaFailure("empty", document.fileName)
                    totalChars += content.length
                    if (totalChars > DocumentSummaryService.MAX_SUMMARY_CHARS) throw QaFailure("large")
                    prepared += QuizSource(documentId, document.fileName, source.fingerprint, source.sourceVersion) to content
                }
                val questions = mutableListOf<QuizQuestion>()
                prepared.forEachIndexed { index, (source, content) ->
                    currentCoroutineContext().ensureActive()
                    val count = questionCount / prepared.size + if (index < questionCount % prepared.size) 1 else 0
                    val generated = api.generateQuiz(source.documentName, content, count, language)
                    validateGenerated(generated, count)
                    if (generated.any { !content.contains(it.evidence) }) throw QaFailure("response")
                    questions += generated.map {
                        it.copy(sourceDocumentId = source.documentId, sourceDocumentName = source.documentName)
                    }
                }
                validateGenerated(questions, questionCount)
                for ((source, _) in prepared) {
                    val document = documents.ownedDocument(userId, source.documentId)
                    if (extractor.fingerprint(document) != source.sourceFingerprint) {
                        throw QaFailure("quiz_changed", source.documentName)
                    }
                }
                currentCoroutineContext().ensureActive()
                quizzes.create(userId, prepared.map { it.first }, questions)
            }
        } catch (_: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw QaFailure("quiz_timeout")
        }
    }

    private fun validateGenerated(questions: List<QuizQuestion>, expectedCount: Int) {
        try {
            QuizValidation.validateQuestions(questions, expectedCount)
        } catch (_: IllegalArgumentException) {
            throw QaFailure("response")
        }
    }
}
