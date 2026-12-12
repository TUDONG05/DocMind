package com.example.docmind

import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.*
import com.example.docmind.model.qa.*
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.session.UserSession
import com.example.docmind.viewmodel.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class ChatQuizRoutingTest {
    @Test fun imperativeLaunchesAllScopedFilesWithoutRagAndSelectionIsOneShot() = runBlocking {
        fixture { repository, owner, documents, conversation, session, viewModel ->
            main { viewModel.sendMessage(conversation, "tạo20câu") }
            await { viewModel.quizRequest.value != null }
            val request = viewModel.quizRequest.value!!
            assertEquals(documents.map { it.documentId }.toSet(), request.documents.map { it.documentId }.toSet())
            assertEquals(owner.userId, request.userId)
            assertEquals(session.generation, request.generation)
            assertEquals(20, request.questionCount)
            val messages = repository.getMessagesByConversationId(conversation).first()
            assertEquals(listOf("user", "assistant"), messages.map { it.role })
            val selected = CompletableDeferred<Pair<List<Long>, Int>>()
            var calls = 0
            main {
                viewModel.launchQuiz { chosen, count ->
                    calls++
                    selected.complete(chosen.map { it.documentId } to count)
                }
                viewModel.launchQuiz { _, _ -> calls++ }
            }
            assertEquals(documents.map { it.documentId } to 20, withTimeout(5000) { selected.await() })
            assertEquals(1, calls)
            assertNull(viewModel.quizRequest.value)
        }
    }

    @Test fun explicitFileAndTenQuestionsSelectOnlyThatDocument() = runBlocking {
        fixture { _, _, documents, conversation, _, viewModel ->
            main { viewModel.sendMessage(conversation, "Tạo 10 câu trắc nghiệm từ second.txt") }
            await { viewModel.quizRequest.value != null }
            assertEquals(listOf(documents[1].documentId), viewModel.quizRequest.value!!.documents.map { it.documentId })
            assertEquals(10, viewModel.quizRequest.value!!.questionCount)
            val selected = CompletableDeferred<List<Long>>()
            main { viewModel.launchQuiz { chosen, _ -> selected.complete(chosen.map { it.documentId }) } }
            assertEquals(listOf(documents[1].documentId), withTimeout(5000) { selected.await() })
        }
    }

    @Test fun unknownFilenameAndUnsupportedCountReturnErrorsWithoutRag() = runBlocking {
        fixture { repository, _, _, conversation, _, viewModel ->
            listOf("tạo trắc nghiệm missing.pdf", "tạo 51 câu trắc nghiệm").forEach { request ->
                main { viewModel.sendMessage(conversation, request) }
                await { viewModel.qaStates.value[conversation]?.error != null }
                assertNull(viewModel.quizRequest.value)
            }
            assertTrue(repository.getMessagesByConversationId(conversation).first().isEmpty())
        }
    }

    @Test fun dismissedScopeChangedAndLoggedOutRequestsCannotLaunchQuiz() = runBlocking {
        fixture { repository, owner, documents, conversation, session, viewModel ->
            var launches = 0
            suspend fun request() {
                main { viewModel.sendMessage(conversation, "tạo trắc nghiệm đi") }
                await { viewModel.quizRequest.value != null }
            }
            request()
            main {
                viewModel.dismissQuizRequest()
                viewModel.launchQuiz { _, _ -> launches++ }
            }
            assertEquals(0, launches)
            request()
            repository.updateIndexStatus(owner.userId, documents[0].documentId, "INDEXED")
            repository.updateQaScope(owner.userId, conversation, false, listOf(documents[0].documentId))
            main { viewModel.launchQuiz { _, _ -> launches++ } }
            delay(300)
            main { assertEquals(0, launches) }
            request()
            main {
                session.logout()
                viewModel.launchQuiz { _, _ -> launches++ }
            }
            assertEquals(0, launches)
            assertNull(viewModel.quizRequest.value)
        }
    }

    @Test fun retryOldFailedQuizMessageDoesNotDuplicateQuestion() = runBlocking {
        fixture { repository, _, _, conversation, _, viewModel ->
            val question = "tạo trắc nghiệm đi"
            val questionId = repository.insertMessage(MessageEntity(conversationId = conversation,
                role = "user", content = question, createdAt = 1))
            await { viewModel.selectedConversationDetails.value?.messages?.any { it.messageId == questionId } == true }
            main { viewModel.retryQa(conversation) }
            await { viewModel.quizRequest.value != null }
            val messages = repository.getMessagesByConversationId(conversation).first()
            assertEquals(2, messages.size)
            assertEquals(questionId, messages.single { it.role == "user" }.messageId)
            assertEquals(1, messages.count { it.role == "assistant" })
        }
    }

    @Test fun leavingAndReenteringConversationInvalidatesLaunchAlreadyBeingConsumed() = runBlocking {
        fixture { _, _, _, conversation, _, viewModel ->
            main { viewModel.sendMessage(conversation, "tạo 20 câu trắc nghiệm") }
            await { viewModel.quizRequest.value != null }
            var calls = 0
            main {
                viewModel.launchQuiz { _, _ -> calls++ }
                viewModel.selectConversation(null)
                viewModel.selectConversation(conversation)
            }
            delay(300)
            main { assertEquals(0, calls) }
            assertNull(viewModel.quizRequest.value)
        }
    }

    @Test fun moreThanTenSourcesFailBeforeRecordingTheRequest() = runBlocking {
        fixture { repository, owner, documents, conversation, _, viewModel ->
            repeat(9) { index ->
                repository.insertDocument(documents.first().copy(documentId = 0,
                    userId = owner.userId, fileName = "extra-$index.txt"))
            }
            main { viewModel.sendMessage(conversation, "tạo 20 câu trắc nghiệm") }
            await { viewModel.qaStates.value[conversation]?.error != null }
            assertNull(viewModel.quizRequest.value)
            assertTrue(repository.getMessagesByConversationId(conversation).first().isEmpty())
        }
    }

    @Test fun fewerQuestionsThanSourcesFailBeforeRecordingTheRequest() = runBlocking {
        fixture { repository, _, _, conversation, _, viewModel ->
            main { viewModel.sendMessage(conversation, "tạo 1 câu trắc nghiệm") }
            await { viewModel.qaStates.value[conversation]?.error != null }
            assertNull(viewModel.quizRequest.value)
            assertTrue(repository.getMessagesByConversationId(conversation).first().isEmpty())
        }
    }

    @Test fun sourceAddedToAllDocumentsScopeInvalidatesPendingLaunch() = runBlocking {
        fixture { repository, owner, documents, conversation, _, viewModel ->
            main { viewModel.sendMessage(conversation, "tạo 20 câu trắc nghiệm") }
            await { viewModel.quizRequest.value != null }
            repository.insertDocument(documents.first().copy(documentId = 0, userId = owner.userId, fileName = "new.txt"))
            var calls = 0
            main { viewModel.launchQuiz { _, _ -> calls++ } }
            delay(300)
            main { assertEquals(0, calls) }
            assertNull(viewModel.quizRequest.value)
        }
    }

    private suspend fun await(condition: () -> Boolean) {
        withTimeout(10_000) { while (!condition()) delay(20) }
    }

    private fun main(block: () -> Unit) =
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private suspend fun fixture(block: suspend (DocMindRepository, UserEntity, List<DocumentEntity>,
        Long, UserSession, ChatViewModel) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java).build()
        val store = ViewModelStore()
        val session = UserSession({}, {})
        try {
            val repository = DocMindRepository(database)
            val owner = UserEntity(fullName = "Owner", email = "chat-quiz@test.com", passwordHash = "x", createdAt = "now")
                .let { it.copy(userId = repository.insertUser(it)) }
            val documents = listOf("first.txt", "second.txt").map { name ->
                DocumentEntity(userId = owner.userId, fileName = name, filePath = "/must-not-extract",
                    fileType = "text/plain", fileSize = 20, processingStatus = "FAILED", uploadDate = 1)
                    .let { it.copy(documentId = repository.insertDocument(it)) }
            }
            val conversation = repository.createQaConversation(owner.userId, "Quiz")
            val api = object : QaApi {
                override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch = error("Quiz routing must not embed")
                override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer = error("Quiz routing must not use RAG")
            }
            lateinit var viewModel: ChatViewModel
            main {
                session.signIn(owner)
                viewModel = ChatViewModel(repository, DocumentQaService(repository, DocumentTextExtractor(context), api),
                    session, UiMessages(context), QaCancellation())
                store.put("chat", viewModel)
                viewModel.selectConversation(conversation)
            }
            await { viewModel.selectedConversationDetails.value != null }
            block(repository, owner, documents, conversation, session, viewModel)
        } finally {
            main {
                session.logout()
                store.clear()
            }
            database.close()
        }
    }
}
