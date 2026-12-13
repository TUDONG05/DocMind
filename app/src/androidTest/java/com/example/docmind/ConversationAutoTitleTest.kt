package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.ConversationEntity
import com.example.docmind.model.local.entity.MessageEntity
import com.example.docmind.model.local.entity.UserEntity
import com.example.docmind.model.repository.ConversationTitle
import com.example.docmind.model.repository.DocMindRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConversationAutoTitleTest {
    @Test fun localizedAndEmptyDefaultsUseTheFirstPersistedUserQuestionDespiteAssistantGreeting() = runBlocking {
        fixture { repository, owner, _, _ ->
            for (initialTitle in listOf(null, "", " \t", "Cuộc trò chuyện mới", "New conversation")) {
                val conversation = createConversation(repository, owner, initialTitle)
                repository.insertMessage(MessageEntity(
                    conversationId = conversation, role = "assistant", content = "Xin chào!", createdAt = 1
                ))
                val question = "  Tóm\u00a0tắt\n tài liệu 📚 giúp tôi  "
                val messageId = repository.beginQaQuestion(owner, conversation, question, null)
                val saved = repository.getCompleteConversation(conversation).first()!!
                assertEquals("Tóm tắt tài liệu 📚 giúp tôi", saved.conversation.title)
                assertTrue(saved.conversation.updatedAt > 1)
                assertEquals(question, saved.messages.single { it.messageId == messageId }.content)
                assertEquals(listOf("assistant", "user"), saved.messages.map { it.role })
            }
        }
    }

    @Test fun preservesManualTitleSetBeforeTheFirstMessage() = runBlocking {
        fixture { repository, owner, _, _ ->
            val conversation = createConversation(repository, owner, "Cuộc trò chuyện mới")
            repository.renameConversation(owner, conversation, "Ghi chú môn Android")
            repository.beginQaQuestion(owner, conversation, "Tóm tắt chương 1", null)
            assertEquals("Ghi chú môn Android", repository.qaContext(owner, conversation).conversation.title)
        }
    }

    @Test fun laterMessagesAndRetriesNeverRetitleEvenWhenTitleLooksLikeADefaultAgain() = runBlocking {
        fixture { repository, owner, _, _ ->
            val conversation = createConversation(repository, owner, "New conversation")
            val firstId = repository.beginQaQuestion(owner, conversation, "First question", null)
            val firstTitle = repository.qaContext(owner, conversation).conversation.title
            assertEquals(firstId, repository.beginQaQuestion(owner, conversation, "First question", firstId))
            assertEquals(firstTitle, repository.qaContext(owner, conversation).conversation.title)
            repository.renameConversation(owner, conversation, "New conversation")
            val beforeRetry = repository.qaContext(owner, conversation).conversation
            assertEquals(firstId, repository.beginQaQuestion(owner, conversation, "First question", firstId))
            assertEquals(beforeRetry, repository.qaContext(owner, conversation).conversation)
            repository.beginQaQuestion(owner, conversation, "Second question", null)
            assertEquals("New conversation", repository.qaContext(owner, conversation).conversation.title)
            assertEquals(2, repository.getMessagesByConversationId(conversation).first().size)
        }
    }

    @Test fun wrongOwnerAndRejectedQuestionDoNotMutateTheConversation() = runBlocking {
        fixture { repository, owner, other, _ ->
            val conversation = createConversation(repository, owner, "Cuộc trò chuyện mới")
            val before = repository.qaContext(owner, conversation).conversation
            reject { repository.beginQaQuestion(other, conversation, "Private question", null) }
            reject { repository.beginQaQuestion(owner, conversation, " ", null) }
            reject { repository.beginQaQuestion(owner, conversation, "Question", null, expectedScopeRevision = 99) }
            assertEquals(before, repository.qaContext(owner, conversation).conversation)
            assertTrue(repository.getMessagesByConversationId(conversation).first().isEmpty())
        }
    }

    @Test fun persistedQuestionKeepsItsTitleWhenAnswerCompletionFails() = runBlocking {
        fixture { repository, owner, _, _ ->
            val conversation = createConversation(repository, owner, null)
            val question = "a".repeat(78) + "📚" + "b".repeat(20)
            val questionId = repository.beginQaQuestion(owner, conversation, question, null)
            reject { repository.completeQaAnswer(owner, conversation, questionId, "") }
            assertEquals(ConversationTitle.fromFirstQuestion(question), repository.qaContext(owner, conversation).conversation.title)
            assertEquals(listOf(questionId), repository.getMessagesByConversationId(conversation).first().map { it.messageId })
        }
    }

    @Test fun concurrentSendsUseTheFirstPersistedQuestionOnly() = runBlocking {
        fixture { repository, owner, _, _ ->
            val conversation = createConversation(repository, owner, "Cuộc trò chuyện mới")
            coroutineScope {
                val first = async(Dispatchers.IO) { repository.beginQaQuestion(owner, conversation, "Question A", null) }
                val second = async(Dispatchers.IO) { repository.beginQaQuestion(owner, conversation, "Question B", null) }
                first.await()
                second.await()
            }
            val saved = repository.getCompleteConversation(conversation).first()!!
            val firstUser = saved.messages.filter { it.role == "user" }.minBy { it.messageId }
            assertEquals(firstUser.content, saved.conversation.title)
            assertEquals(2, saved.messages.size)
        }
    }

    private suspend fun createConversation(repository: DocMindRepository, owner: Long, title: String?): Long =
        repository.insertConversation(ConversationEntity(
            userId = owner, title = title, createdAt = 1, updatedAt = 1, allDocuments = true
        ))

    private suspend fun fixture(block: suspend (DocMindRepository, Long, Long, DocMindDatabase) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java)
            .addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
        try {
            val repository = DocMindRepository(database)
            val owner = repository.insertUser(UserEntity(
                fullName = "Owner", email = "title-owner@test.com", passwordHash = "x", createdAt = "now"
            ))
            val other = repository.insertUser(UserEntity(
                fullName = "Other", email = "title-other@test.com", passwordHash = "x", createdAt = "now"
            ))
            block(repository, owner, other, database)
        } finally {
            database.close()
        }
    }

    private suspend fun reject(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected operation to be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }
}
