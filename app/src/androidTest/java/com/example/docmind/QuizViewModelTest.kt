package com.example.docmind

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.UserEntity
import com.example.docmind.model.qa.*
import com.example.docmind.model.quiz.QuizQuestion
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.repository.QuizRepository
import com.example.docmind.model.session.UserSession
import com.example.docmind.viewmodel.QuizViewModel
import com.example.docmind.viewmodel.UiMessages
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class QuizViewModelTest {
    @Test fun draftRestoresFromSavedSelectionAndLogoutClearsState() = runBlocking {
        fixture { database, documents, quizzes, owner, document, session ->
            val attempt = quizzes.create(owner.userId, document.documentId, questions(), "hash", "v1")
            quizzes.answer(owner.userId, attempt.id, 0, 2)
            val handle = SavedStateHandle(mapOf("quiz.owner" to owner.userId,
                "quiz.document" to document.documentId, "quiz.attempt" to attempt.id))
            val store = ViewModelStore()
            lateinit var viewModel: QuizViewModel
            main {
                viewModel = QuizViewModel(documents, quizzes, generator(documents, quizzes) { questions() },
                    session, UiMessages(InstrumentationRegistry.getInstrumentation().targetContext), handle)
                store.put("quiz", viewModel)
            }
            try {
                withTimeout(10_000) { while (viewModel.state.value.attempt == null) delay(20) }
                assertEquals(2, viewModel.state.value.attempt!!.answers[0])
                assertNull(viewModel.state.value.attempt!!.submittedAt)
                main { session.logout() }
                assertNull(viewModel.state.value.documentId)
                assertNull(viewModel.state.value.attempt)
                assertEquals(2, quizzes.get(owner.userId, attempt.id).answers[0])
                assertNotNull(database)
            } finally {
                main { store.clear() }
            }
        }
    }

    @Test fun logoutDuringGenerationCancelsWithoutPersistingAttempt() = runBlocking {
        fixture { _, documents, quizzes, owner, document, session ->
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val store = ViewModelStore()
            lateinit var viewModel: QuizViewModel
            main {
                viewModel = QuizViewModel(documents, quizzes, generator(documents, quizzes) {
                    started.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled.complete(Unit)
                    }
                }, session, UiMessages(InstrumentationRegistry.getInstrumentation().targetContext))
                store.put("quiz", viewModel)
                viewModel.open(document)
            }
            try {
                withTimeout(10_000) { while (viewModel.state.value.loading) delay(20) }
                main { viewModel.generate() }
                withTimeout(10_000) { started.await() }
                main { session.logout() }
                withTimeout(10_000) { cancelled.await() }
                assertNull(viewModel.state.value.documentId)
                assertNull(viewModel.state.value.attempt)
                assertTrue(quizzes.list(owner.userId, document.documentId).isEmpty())
            } finally {
                main { store.clear() }
            }
        }
    }

    @Test fun chatStartsGenerationImmediatelyWithRequestedCount() = runBlocking {
        fixture { _, documents, quizzes, _, document, session ->
            val requested = CompletableDeferred<Int>()
            val store = ViewModelStore()
            lateinit var viewModel: QuizViewModel
            val api = object : QaApi {
                override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch = error("unused")
                override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer = error("unused")
                override suspend fun generateQuiz(title: String, content: String, questionCount: Int, language: String): List<QuizQuestion> {
                    requested.complete(questionCount)
                    return List(questionCount) { index ->
                        QuizQuestion("Question $index", listOf("A", "B", "C", "D"), 0, "Explanation", "Source evidence")
                    }
                }
            }
            main {
                viewModel = QuizViewModel(documents, quizzes,
                    DocumentQuizService(documents, quizzes,
                        DocumentTextExtractor(InstrumentationRegistry.getInstrumentation().targetContext), api),
                    session, UiMessages(InstrumentationRegistry.getInstrumentation().targetContext))
                store.put("quiz", viewModel)
                viewModel.startFromChat(document, 10)
            }
            try {
                assertEquals(10, withTimeout(5000) { requested.await() })
                withTimeout(5000) { while (viewModel.state.value.loading) delay(20) }
                assertEquals(10, viewModel.state.value.questionCount)
                assertEquals(10, viewModel.state.value.attempt!!.questions.size)
                assertNull(viewModel.state.value.error)
            } finally {
                main { store.clear() }
            }
        }
    }

    @Test fun multiDocumentChatGeneratesTwentyAndRestoresAllSourcesAndCustomCount() = runBlocking {
        fixture { _, documents, quizzes, owner, document, session ->
            val second = document.copy(documentId = 0, fileName = "second.md")
                .let { it.copy(documentId = documents.insertDocument(it)) }
            val expectedIds = listOf(document.documentId, second.documentId).sorted()
            val counts = mutableListOf<Int>()
            val api = object : QaApi {
                override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch = error("unused")
                override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer = error("unused")
                override suspend fun generateQuiz(title: String, content: String, questionCount: Int, language: String): List<QuizQuestion> {
                    counts += questionCount
                    return List(questionCount) { index ->
                        QuizQuestion("$title question $index", listOf("A", "B", "C", "D"), 0, "Explanation", "Source evidence")
                    }
                }
            }
            val handle = SavedStateHandle()
            val store = ViewModelStore()
            lateinit var viewModel: QuizViewModel
            fun newViewModel() = QuizViewModel(documents, quizzes,
                DocumentQuizService(documents, quizzes,
                    DocumentTextExtractor(InstrumentationRegistry.getInstrumentation().targetContext), api),
                session, UiMessages(InstrumentationRegistry.getInstrumentation().targetContext), handle)
            main {
                viewModel = newViewModel()
                store.put("quiz", viewModel)
                viewModel.startFromChat(listOf(second, document), 20)
            }
            try {
                withTimeout(10_000) { while (viewModel.state.value.loading) delay(20) }
                assertNull(viewModel.state.value.error)
                assertEquals(listOf(10, 10), counts)
                assertEquals(expectedIds, viewModel.state.value.documentIds)
                assertEquals(20, viewModel.state.value.attempt!!.questions.size)
                assertEquals(expectedIds, viewModel.state.value.attempt!!.sources.map { it.documentId })
                assertEquals(1, quizzes.list(owner.userId, expectedIds).size)
                main { viewModel.selectCount(37) }
                assertEquals(37, handle.get<Int>("quiz.count"))
                assertArrayEquals(expectedIds.toLongArray(), handle.get<LongArray>("quiz.documents"))
                main {
                    store.clear()
                    viewModel = newViewModel()
                    store.put("quiz", viewModel)
                }
                withTimeout(10_000) { while (viewModel.state.value.attempt == null) delay(20) }
                assertEquals(expectedIds, viewModel.state.value.documentIds)
                assertEquals(37, viewModel.state.value.questionCount)
                assertEquals(20, viewModel.state.value.attempt!!.questions.size)
            } finally {
                main { store.clear() }
            }
        }
    }

    @Test fun changingSourcesWithSameAnchorIgnoresOldGenerationFailure() = runBlocking {
        fixture { _, documents, quizzes, _, document, session ->
            val second = document.copy(documentId = 0, fileName = "second.md")
                .let { it.copy(documentId = documents.insertDocument(it)) }
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            var calls = 0
            val api = object : QaApi {
                override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch = error("unused")
                override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer = error("unused")
                override suspend fun generateQuiz(title: String, content: String, questionCount: Int, language: String): List<QuizQuestion> {
                    if (++calls == 1) {
                        started.complete(Unit)
                        withContext(NonCancellable) { release.await() }
                        finished.complete(Unit)
                        throw QaFailure("response")
                    }
                    return questions()
                }
            }
            val store = ViewModelStore()
            lateinit var viewModel: QuizViewModel
            main {
                viewModel = QuizViewModel(documents, quizzes, DocumentQuizService(documents, quizzes,
                    DocumentTextExtractor(InstrumentationRegistry.getInstrumentation().targetContext), api),
                    session, UiMessages(InstrumentationRegistry.getInstrumentation().targetContext))
                store.put("quiz", viewModel)
                viewModel.startFromChat(listOf(document, second), 20)
            }
            try {
                withTimeout(5000) { started.await() }
                main { viewModel.startFromChat(document, 5) }
                withTimeout(5000) { while (viewModel.state.value.loading) delay(20) }
                assertEquals(listOf(document.documentId), viewModel.state.value.documentIds)
                assertEquals(5, viewModel.state.value.attempt!!.questions.size)
                release.complete(Unit)
                withTimeout(5000) { finished.await() }
                main {
                    assertEquals(listOf(document.documentId), viewModel.state.value.documentIds)
                    assertNull(viewModel.state.value.error)
                    assertEquals(5, viewModel.state.value.attempt!!.questions.size)
                }
            } finally {
                release.complete(Unit)
                main { store.clear() }
            }
        }
    }

    @Test fun invalidAiResponseShowsGroundingErrorWithoutSavingQuiz() = runBlocking {
        fixture { _, documents, quizzes, owner, document, session ->
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val messages = UiMessages(context)
            val store = ViewModelStore()
            lateinit var viewModel: QuizViewModel
            main {
                viewModel = QuizViewModel(documents, quizzes,
                    generator(documents, quizzes) { throw QaFailure("response") }, session, messages)
                store.put("quiz", viewModel)
                viewModel.startFromChat(document, 5)
            }
            try {
                withTimeout(5000) { while (viewModel.state.value.loading) delay(20) }
                assertEquals(messages.text(R.string.quiz_response_error), viewModel.state.value.error)
                assertNull(viewModel.state.value.attempt)
                assertTrue(quizzes.list(owner.userId, document.documentId).isEmpty())
            } finally {
                main { store.clear() }
            }
        }
    }

    private fun generator(documents: DocMindRepository, quizzes: QuizRepository,
        result: suspend () -> List<QuizQuestion>) = DocumentQuizService(documents, quizzes,
        DocumentTextExtractor(InstrumentationRegistry.getInstrumentation().targetContext),
        object : QaApi {
            override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch = error("unused")
            override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer = error("unused")
            override suspend fun generateQuiz(title: String, content: String, questionCount: Int, language: String) = result()
        })

    private fun questions() = List(5) {
        QuizQuestion("Question $it", listOf("A", "B", "C", "D"), 0, "Explanation", "Source evidence")
    }

    private fun main(block: () -> Unit) =
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private suspend fun fixture(block: suspend (DocMindDatabase, DocMindRepository, QuizRepository,
        UserEntity, DocumentEntity, UserSession) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java)
            .addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
        val file = File(context.cacheDir, "quiz-viewmodel-${UUID.randomUUID()}.md")
        val storeSession = UserSession({}, {})
        try {
            file.writeText("Source evidence")
            val documents = DocMindRepository(database)
            val owner = UserEntity(fullName = "Owner", email = "vm@test.com", passwordHash = "x", createdAt = "now")
                .let { it.copy(userId = documents.insertUser(it)) }
            val document = DocumentEntity(userId = owner.userId, fileName = file.name, filePath = file.absolutePath,
                fileType = "text/markdown", fileSize = file.length(), processingStatus = "READY", uploadDate = 1)
                .let { it.copy(documentId = documents.insertDocument(it)) }
            main { storeSession.signIn(owner) }
            block(database, documents, QuizRepository(database), owner, document, storeSession)
        } finally {
            main { storeSession.logout() }
            database.close()
            file.delete()
        }
    }
}
