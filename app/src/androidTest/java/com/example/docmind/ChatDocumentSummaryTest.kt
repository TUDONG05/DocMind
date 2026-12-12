package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.*
import com.example.docmind.model.qa.*
import com.example.docmind.model.repository.DocMindRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ChatDocumentSummaryTest {
    @Test fun chatSummarizesEntireUnindexedDocumentCachesAndRetriesWithoutDuplicateQuestions() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java).build()
        val file = File.createTempFile("chat-summary-", ".txt", context.cacheDir)
        val longContent = "Full text. ".repeat(25_000) + "FINAL FINDING"
        file.writeText(longContent)
        try {
            val repo = DocMindRepository(db)
            val owner = repo.insertUser(UserEntity(fullName = "Owner", email = "chat-summary@test.com", passwordHash = "x", createdAt = "now"))
            val other = repo.insertUser(UserEntity(fullName = "Other", email = "other-summary@test.com", passwordHash = "x", createdAt = "now"))
            val docId = repo.insertDocument(DocumentEntity(userId = owner, fileName = "report.txt",
                filePath = file.absolutePath, fileType = "text/plain", fileSize = file.length(),
                processingStatus = "FAILED", uploadDate = 1))
            repo.insertDocument(DocumentEntity(userId = other, fileName = "private.txt",
                filePath = "/must-not-read", fileType = "text/plain", fileSize = 1,
                processingStatus = "READY", uploadDate = 1))
            val conversation = repo.createQaConversation(owner, "Summary")
            var calls = 0
            var fail = true
            val api = object : QaApi {
                override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch = error("Summary must not embed")
                override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer = error("Summary must not use RAG answer")
                override suspend fun summarize(title: String, content: String, language: String): DocumentSummaryResult {
                    calls++
                    assertEquals("report.txt", title)
                    assertEquals("vi", language)
                    assertTrue(content.endsWith("FINAL FINDING"))
                    assertEquals(longContent, content)
                    if (fail) throw QaFailure("network")
                    return DocumentSummaryResult("Whole document overview", listOf("Final finding"))
                }
            }
            val service = DocumentQaService(repo, DocumentTextExtractor(context), api)
            var questionId: Long? = null
            val failed = runCatching {
                service.ask(owner, conversation, "tóm tắt", null, "Sources", "None", { questionId = it }, {}, language = "vi")
            }
            assertTrue(failed.isFailure)
            assertNotNull(questionId)
            assertNull(repo.getDocumentSummary(owner, docId))
            assertEquals(1, repo.getMessagesByConversationId(conversation).first().size)
            fail = false
            val answer = service.ask(owner, conversation, "tóm tắt", questionId, "Sources", "None", {}, {}, language = "vi")
            assertTrue(answer.contains("report.txt"))
            assertTrue(answer.contains("Whole document overview"))
            assertTrue(answer.contains("Final finding"))
            assertEquals(2, calls)
            assertEquals(2, repo.getMessagesByConversationId(conversation).first().size)
            assertTrue(repo.getCitationsByConversationId(conversation).first().isEmpty())
            service.ask(owner, conversation, "hãy tóm tắt tài liệu này", null, "Sources", "None", {}, {}, language = "vi")
            assertEquals(2, calls)
            assertEquals(4, repo.getMessagesByConversationId(conversation).first().size)
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test fun multipleDocumentsAskForSelectionAndNamedFileRespectsScope() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java).build()
        val file = File.createTempFile("chat-scope-", ".txt", context.cacheDir).apply { writeText("Entire document") }
        try {
            val repo = DocMindRepository(db)
            val owner = repo.insertUser(UserEntity(fullName = "Owner", email = "scope-summary@test.com", passwordHash = "x", createdAt = "now"))
            val ids = listOf("first.txt", "second.txt").map { name ->
                repo.insertDocument(DocumentEntity(userId = owner, fileName = name, filePath = file.absolutePath,
                    fileType = "text/plain", fileSize = file.length(), processingStatus = "INDEXED", uploadDate = 1))
            }
            val conversation = repo.createQaConversation(owner, "Scope")
            val titles = mutableListOf<String>()
            val api = object : QaApi {
                override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch = error("unused")
                override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer = error("unused")
                override suspend fun summarize(title: String, content: String, language: String): DocumentSummaryResult {
                    titles += title
                    return DocumentSummaryResult("Overview of $title", listOf("Finding"))
                }
            }
            val service = DocumentQaService(repo, DocumentTextExtractor(context), api)
            val clarification = service.ask(owner, conversation, "tóm tắt", null, "Sources", "None", {}, {},
                chooseSummaryDocument = "Choose a file")
            assertTrue(clarification.startsWith("Choose a file"))
            assertTrue(titles.isEmpty())
            service.ask(owner, conversation, "tóm tắt second.txt", null, "Sources", "None", {}, {})
            assertEquals(listOf("second.txt"), titles)
            repo.updateQaScope(owner, conversation, false, listOf(ids.first()))
            val outside = service.ask(owner, conversation, "tóm tắt second.txt", null, "Sources", "None", {}, {},
                chooseSummaryDocument = "Choose a file")
            assertTrue(outside.startsWith("Choose a file"))
            assertEquals(listOf("second.txt"), titles)
            service.ask(owner, conversation, "tóm tắt", null, "Sources", "None", {}, {})
            assertEquals(listOf("second.txt", "first.txt"), titles)
        } finally {
            db.close()
            file.delete()
        }
    }
}
