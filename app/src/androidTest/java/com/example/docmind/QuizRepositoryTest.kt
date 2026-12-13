package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.UserEntity
import com.example.docmind.model.quiz.QuizQuestion
import com.example.docmind.model.quiz.QuizSource
import com.example.docmind.model.repository.QuizRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuizRepositoryTest {
    private fun questions() = List(5) { index ->
        QuizQuestion(
            question = "Câu hỏi $index",
            options = listOf("A", "B", "C", "D"),
            correctAnswerIndex = index % 4,
            explanation = "Giải thích $index",
            evidence = "Đoạn trích $index"
        )
    }

    @Test fun persistsDraftResumesGradesAndKeepsSubmittedAttemptsImmutable() = runBlocking {
        val database = database()
        try {
            val (owner, _, document) = seed(database)
            val repository = QuizRepository(database)
            val created = repository.create(owner.userId, document.documentId, questions(), "fingerprint", "v1")
            assertEquals(List(5) { null }, created.answers)
            reject { repository.submit(owner.userId, created.id) }
            repository.answer(owner.userId, created.id, 0, 0)
            val resumed = QuizRepository(database).get(owner.userId, created.id)
            assertEquals(0, resumed.answers[0])
            assertNull(resumed.submittedAt)
            for (index in 1..4) repository.answer(owner.userId, created.id, index, index % 4)
            val submitted = repository.submit(owner.userId, created.id)
            assertNotNull(submitted.submittedAt)
            assertEquals(5, submitted.correctCount)
            assertEquals(100, submitted.scorePercent)
            reject { repository.answer(owner.userId, created.id, 0, 1) }
            assertEquals(submitted, repository.submit(owner.userId, created.id))
            assertEquals(submitted, repository.get(owner.userId, created.id))
            val newer = repository.create(owner.userId, document.documentId, questions(), "fingerprint", "v1")
            assertEquals(listOf(newer.id, created.id), repository.list(owner.userId, document.documentId).map { it.id })
        } finally {
            database.close()
        }
    }

    @Test fun rejectsCrossAccountAccessInvalidAnswersAndInvalidGenerationWithoutSaving() = runBlocking {
        val database = database()
        try {
            val (owner, other, document) = seed(database)
            val repository = QuizRepository(database)
            reject { repository.create(other.userId, document.documentId, questions(), "fingerprint", "v1") }
            reject { repository.create(owner.userId, document.documentId, emptyList(), "fingerprint", "v1") }
            assertTrue(repository.list(owner.userId, document.documentId).isEmpty())
            val attempt = repository.create(owner.userId, document.documentId, questions(), "fingerprint", "v1")
            reject { repository.get(other.userId, attempt.id) }
            reject { repository.list(other.userId, document.documentId) }
            reject { repository.answer(other.userId, attempt.id, 0, 0) }
            reject { repository.submit(other.userId, attempt.id) }
            reject { repository.answer(owner.userId, attempt.id, -1, 0) }
            reject { repository.answer(owner.userId, attempt.id, 5, 0) }
            reject { repository.answer(owner.userId, attempt.id, 0, 4) }
            assertEquals(List(5) { null }, repository.get(owner.userId, attempt.id).answers)
        } finally {
            database.close()
        }
    }

    @Test fun deletingDocumentOrAccountCascadesAttempts() = runBlocking {
        val database = database()
        try {
            val (owner, _, document) = seed(database)
            val repository = QuizRepository(database)
            val attempt = repository.create(owner.userId, document.documentId, questions(), "fingerprint", "v1")
            database.documentDao().deleteDocument(document)
            reject { repository.get(owner.userId, attempt.id) }
            assertNull(database.quizAttemptDao().findOwned(owner.userId, attempt.id))
            assertEquals(0, rowCount(database))
            val nextDocument = document.copy(documentId = database.documentDao().insertDocument(document.copy(documentId = 0)))
            val next = repository.create(owner.userId, nextDocument.documentId, questions(), "fingerprint", "v1")
            database.userDao().deleteUser(owner)
            assertNull(database.quizAttemptDao().findOwned(owner.userId, next.id))
            assertEquals(0, rowCount(database))
        } finally {
            database.close()
        }
    }

    @Test fun readsMaximumFiftyQuestionUnicodePayloadThroughRoomCursorWindow() = runBlocking {
        val database = database()
        try {
            val (owner, _, initial) = seed(database)
            val document = initial.copy(documentId = 0, fileName = "界".repeat(500))
                .let { it.copy(documentId = database.documentDao().insertDocument(it)) }
            val questions = List(50) { index ->
                QuizQuestion(
                    question = "$index".padEnd(2_000, '界'),
                    options = List(4) { "選$it" + "界".repeat(498) },
                    correctAnswerIndex = index % 4,
                    explanation = "界".repeat(3_000),
                    evidence = "界".repeat(1_500),
                    sourceDocumentId = document.documentId,
                    sourceDocumentName = document.fileName
                )
            }
            val repository = QuizRepository(database)
            val created = repository.create(owner.userId, document.documentId, questions, "fp", "v1")
            assertEquals(questions, QuizRepository(database).get(owner.userId, created.id).questions)
            assertEquals(created, repository.list(owner.userId, document.documentId).single())
            for (index in questions.indices) repository.answer(owner.userId, created.id, index, index % 4)
            assertEquals(100, repository.submit(owner.userId, created.id).scorePercent)
        } finally {
            database.close()
        }
    }

    @Test fun combinedHistoryUsesExactSetAndDeletingAnySourceDeletesWholeQuiz() = runBlocking {
        val database = database()
        try {
            val (owner, other, first) = seed(database)
            val second = first.copy(documentId = 0, fileName = "second.md")
                .let { it.copy(documentId = database.documentDao().insertDocument(it)) }
            val foreign = first.copy(documentId = 0, userId = other.userId, fileName = "foreign.md")
                .let { it.copy(documentId = database.documentDao().insertDocument(it)) }
            fun source(document: DocumentEntity) = QuizSource(document.documentId, document.fileName, "fp", "v1")
            val sources = listOf(source(second), source(first))
            val combinedQuestions = questions().mapIndexed { index, question ->
                val document = if (index % 2 == 0) first else second
                question.copy(sourceDocumentId = document.documentId, sourceDocumentName = document.fileName)
            }
            val repository = QuizRepository(database)
            reject { repository.create(owner.userId, listOf(source(first), source(foreign)), combinedQuestions) }
            val single = repository.create(owner.userId, first.documentId, questions(), "fp", "v1")
            val combined = repository.create(owner.userId, sources, combinedQuestions)
            assertEquals(listOf(single.id), repository.list(owner.userId, first.documentId).map { it.id })
            assertEquals(listOf(combined.id), repository.list(owner.userId, listOf(second.documentId, first.documentId)).map { it.id })
            assertEquals(sources.sortedBy { it.documentId }, repository.get(owner.userId, combined.id).sources)
            reject { repository.get(other.userId, combined.id) }
            database.documentDao().deleteDocument(second)
            reject { repository.get(owner.userId, combined.id) }
            assertEquals(1, rowCount(database))
            assertEquals(single.id, repository.get(owner.userId, single.id).id)
            val third = first.copy(documentId = 0, fileName = "third.md")
                .let { it.copy(documentId = database.documentDao().insertDocument(it)) }
            val anchorQuestions = questions().mapIndexed { index, question ->
                val document = if (index % 2 == 0) first else third
                question.copy(sourceDocumentId = document.documentId, sourceDocumentName = document.fileName)
            }
            repository.create(owner.userId, listOf(source(first), source(third)), anchorQuestions)
            database.documentDao().deleteDocument(first)
            assertEquals(0, rowCount(database))
        } finally {
            database.close()
        }
    }

    @Test fun nonAnchorOwnershipIsRequiredForReadAnswerSubmitAndHistory() = runBlocking {
        val database = database()
        try {
            val (owner, other, first) = seed(database)
            val second = first.copy(documentId = 0, fileName = "second.md")
                .let { it.copy(documentId = database.documentDao().insertDocument(it)) }
            val repository = QuizRepository(database)
            val sources = listOf(first, second).map { QuizSource(it.documentId, it.fileName, "fp", "v1") }
            val attributed = questions().mapIndexed { index, question ->
                val source = sources[index % 2]
                question.copy(sourceDocumentId = source.documentId, sourceDocumentName = source.documentName)
            }
            val attempt = repository.create(owner.userId, sources, attributed)
            database.openHelper.writableDatabase.execSQL("UPDATE Documents SET userId = ? WHERE documentId = ?", arrayOf(other.userId, second.documentId))
            reject { repository.get(owner.userId, attempt.id) }
            reject { repository.answer(owner.userId, attempt.id, 0, 0) }
            reject { repository.submit(owner.userId, attempt.id) }
            reject { repository.list(owner.userId, listOf(first.documentId, second.documentId)) }
            assertTrue(repository.list(owner.userId, first.documentId).isEmpty())
        } finally {
            database.close()
        }
    }

    private fun database() = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, DocMindDatabase::class.java
    ).addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()

    private suspend fun seed(database: DocMindDatabase): Triple<UserEntity, UserEntity, DocumentEntity> {
        val owner = UserEntity(fullName = "Owner", email = "quiz-owner@test.com", passwordHash = "x", createdAt = "now")
            .let { it.copy(userId = database.userDao().insertUser(it)) }
        val other = UserEntity(fullName = "Other", email = "quiz-other@test.com", passwordHash = "x", createdAt = "now")
            .let { it.copy(userId = database.userDao().insertUser(it)) }
        val document = DocumentEntity(
            userId = owner.userId, fileName = "quiz.md", filePath = "/quiz.md",
            fileType = "text/markdown", fileSize = 10, processingStatus = "READY", uploadDate = 1
        ).let { it.copy(documentId = database.documentDao().insertDocument(it)) }
        return Triple(owner, other, document)
    }

    private fun rowCount(database: DocMindDatabase): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM QuizAttempts").use {
            check(it.moveToFirst())
            it.getInt(0)
        }

    private suspend fun reject(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected quiz operation to be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }
}
