package com.example.docmind.model.repository

import androidx.room.withTransaction
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.QuizAttemptEntity
import com.example.docmind.model.local.entity.QuizAttemptSourceEntity
import com.example.docmind.model.quiz.QuizAttempt
import com.example.docmind.model.quiz.QuizPayloadCodec
import com.example.docmind.model.quiz.QuizQuestion
import com.example.docmind.model.quiz.QuizSource
import com.example.docmind.model.quiz.QuizValidation

class QuizRepository(private val database: DocMindDatabase) {
    private val dao = database.quizAttemptDao()

    suspend fun create(
        userId: Long,
        documentId: Long,
        questions: List<QuizQuestion>,
        sourceFingerprint: String,
        sourceVersion: String
    ): QuizAttempt = database.withTransaction {
        val document = requireNotNull(dao.ownedDocument(userId, documentId)) { "Document unavailable" }
        create(userId, listOf(QuizSource(documentId, document.fileName, sourceFingerprint, sourceVersion)), questions)
    }

    suspend fun create(
        userId: Long,
        sources: List<QuizSource>,
        questions: List<QuizQuestion>
    ): QuizAttempt = database.withTransaction {
        QuizValidation.validateQuestions(questions)
        require(sources.size in 1..QuizValidation.MAX_SOURCES && sources.map { it.documentId }.distinct().size == sources.size) { "Invalid quiz sources" }
        require(sources.size <= questions.size) { "Every source needs a question" }
        val canonicalSources = sources.sortedBy { it.documentId }
        canonicalSources.forEach { source ->
            val document = requireNotNull(dao.ownedDocument(userId, source.documentId)) { "Document unavailable" }
            require(source.documentId > 0 && source.documentName == document.fileName && source.documentName.length <= QuizValidation.MAX_SOURCE_NAME_LENGTH) { "Invalid source snapshot" }
            require(source.sourceFingerprint.isNotBlank() && source.sourceFingerprint.length <= 500 && source.sourceVersion.isNotBlank() && source.sourceVersion.length <= 500) { "Missing source identity" }
        }
        val attributedQuestions = questions.map { question ->
            val source = if (canonicalSources.size == 1 && question.sourceDocumentId == null) canonicalSources.single()
            else requireNotNull(canonicalSources.find { it.documentId == question.sourceDocumentId }) { "Unknown question source" }
            require(question.sourceDocumentName == null || question.sourceDocumentName == source.documentName) { "Invalid question source snapshot" }
            question.copy(sourceDocumentId = source.documentId, sourceDocumentName = source.documentName)
        }
        require(canonicalSources.all { source -> attributedQuestions.any { it.sourceDocumentId == source.documentId } }) { "Missing source questions" }
        val anchor = canonicalSources.first()
        val entity = QuizAttemptEntity(
            userId = userId,
            documentId = anchor.documentId,
            documentNameSnapshot = anchor.documentName,
            questionsPayload = QuizPayloadCodec.encodeQuestions(attributedQuestions),
            answersPayload = QuizPayloadCodec.encodeAnswers(List(questions.size) { null }),
            sourceFingerprint = anchor.sourceFingerprint,
            sourceVersion = anchor.sourceVersion,
            createdAt = System.currentTimeMillis()
        )
        val inserted = entity.copy(quizId = dao.insert(entity))
        dao.insertSources(canonicalSources.map { source ->
            QuizAttemptSourceEntity(inserted.quizId, source.documentId, source.documentName, source.sourceFingerprint, source.sourceVersion)
        })
        inserted.toModel()
    }

    suspend fun list(userId: Long, documentId: Long): List<QuizAttempt> = list(userId, listOf(documentId))

    suspend fun list(userId: Long, documentIds: List<Long>): List<QuizAttempt> = database.withTransaction {
        val ids = documentIds.distinct().sorted()
        require(ids.size in 1..QuizValidation.MAX_SOURCES && ids.all { it > 0 }) { "Invalid quiz sources" }
        ids.forEach { requireNotNull(dao.ownedDocument(userId, it)) { "Document unavailable" } }
        dao.listExactSources(userId, ids, ids.size).filter { entity ->
            hasOwnedSources(userId, entity)
        }.map { it.toModel() }
    }

    suspend fun get(userId: Long, attemptId: Long): QuizAttempt = database.withTransaction {
        owned(userId, attemptId).toModel()
    }

    suspend fun answer(
        userId: Long,
        attemptId: Long,
        questionIndex: Int,
        optionIndex: Int
    ): QuizAttempt = database.withTransaction {
        val entity = owned(userId, attemptId)
        require(entity.submittedAt == null) { "Quiz already submitted" }
        val attempt = entity.toModel()
        require(questionIndex in attempt.questions.indices && optionIndex in 0..3) { "Invalid answer" }
        val answers = attempt.answers.toMutableList().apply { this[questionIndex] = optionIndex }
        val payload = QuizPayloadCodec.encodeAnswers(answers)
        check(dao.saveAnswers(userId, attemptId, payload) == 1) { "Quiz changed" }
        entity.copy(answersPayload = payload).toModel()
    }

    suspend fun submit(userId: Long, attemptId: Long): QuizAttempt = database.withTransaction {
        val entity = owned(userId, attemptId)
        val attempt = entity.toModel()
        if (attempt.submittedAt != null) return@withTransaction attempt
        require(attempt.answers.all { it != null }) { "Answer every question before submitting" }
        val submittedAt = System.currentTimeMillis()
        check(dao.markSubmitted(userId, attemptId, submittedAt) == 1) { "Quiz changed" }
        entity.copy(submittedAt = submittedAt).toModel()
    }

    private suspend fun hasOwnedSources(userId: Long, entity: QuizAttemptEntity): Boolean {
        val sources = dao.sources(entity.quizId)
        return sources.size in 1..QuizValidation.MAX_SOURCES &&
            sources.any { it.documentId == entity.documentId } &&
            sources.all { dao.ownedDocument(userId, it.documentId) != null }
    }

    private suspend fun owned(userId: Long, attemptId: Long): QuizAttemptEntity {
        val entity = requireNotNull(dao.findOwned(userId, attemptId)) { "Quiz unavailable" }
        require(hasOwnedSources(userId, entity)) { "Quiz source unavailable" }
        return entity
    }

    private suspend fun QuizAttemptEntity.toModel(): QuizAttempt {
        val sources = dao.sources(quizId).map {
            QuizSource(it.documentId, it.documentNameSnapshot, it.sourceFingerprint, it.sourceVersion)
        }
        require(sources.isNotEmpty()) { "Missing quiz sources" }
        val questions = QuizPayloadCodec.decodeQuestions(questionsPayload).map { question ->
            val source = if (question.sourceDocumentId == null && sources.size == 1) sources.single()
            else requireNotNull(sources.find { it.documentId == question.sourceDocumentId }) { "Unknown question source" }
            require(question.sourceDocumentName == null || question.sourceDocumentName == source.documentName) { "Invalid question source snapshot" }
            question.copy(sourceDocumentId = source.documentId, sourceDocumentName = source.documentName)
        }
        val answers = QuizPayloadCodec.decodeAnswers(answersPayload)
        require(answers.size == questions.size) { "Invalid quiz answers" }
        require(submittedAt == null || answers.all { it != null }) { "Incomplete submitted quiz" }
        return QuizAttempt(
            id = quizId,
            documentId = documentId,
            documentName = documentNameSnapshot,
            questions = questions,
            answers = answers,
            createdAt = createdAt,
            submittedAt = submittedAt,
            sourceFingerprint = sourceFingerprint,
            sourceVersion = sourceVersion,
            sources = sources
        )
    }
}
