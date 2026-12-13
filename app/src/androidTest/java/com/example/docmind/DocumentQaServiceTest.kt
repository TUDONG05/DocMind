package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.*
import com.example.docmind.model.qa.*
import com.example.docmind.model.repository.DocMindRepository
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DocumentQaServiceTest {
    @Test fun rejectsUnknownSourcesDeduplicatesKnownSourcesAndOmitsUngroundedEvidence() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("qa-trust-boundary-", ".txt", context.cacheDir)
            .apply { writeText("Thời hạn nộp báo cáo là 30 ngày.") }
        val db = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java).build()
        try {
            val repo = DocMindRepository(db)
            val user = repo.insertUser(UserEntity(fullName = "Trust", email = "trust@service.test",
                passwordHash = "x", createdAt = "now"))
            val document = repo.insertDocument(DocumentEntity(userId = user, fileName = file.name,
                filePath = file.absolutePath, fileType = "text/plain", fileSize = file.length(),
                processingStatus = "READY", uploadDate = 1))
            val conversation = repo.insertConversation(ConversationEntity(userId = user,
                title = "Trust", createdAt = 1, updatedAt = 1))
            repo.linkDocumentToConversation(conversation, document)
            var mode = 0
            val api = object : QaApi {
                override suspend fun embed(texts: List<String>, query: Boolean) =
                    EmbeddingBatch("test|2|v1", texts.map { floatArrayOf(1f, 0f) })

                override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer {
                    val known = sources.single().id
                    return when (mode) {
                        0 -> QaAnswer("Untrusted answer [d999999:c0]", listOf("d999999:c0"), true)
                        1 -> QaAnswer("30 ngày. [$known]", listOf(known, known), true)
                        else -> QaAnswer("Unsupported model answer", listOf(known), false)
                    }
                }
            }
            val service = DocumentQaService(repo, DocumentTextExtractor(context), api)
            var questionId: Long? = null
            val rejected = runCatching {
                service.ask(user, conversation, "Thời hạn?", null, "Nguồn", "Không có căn cứ",
                    { questionId = it }, {})
            }.exceptionOrNull()
            assertTrue(rejected is IllegalArgumentException)
            assertEquals("user", repo.getMessagesByConversationId(conversation).first().single().role)
            assertTrue(repo.getCitationsByConversationId(conversation).first().isEmpty())
            mode = 1
            assertEquals("30 ngày. [1]", service.ask(user, conversation, "Thời hạn?", questionId,
                "Nguồn", "Không có căn cứ", {}, {}))
            val citation = repo.getCitationsByConversationId(conversation).first().single()
            assertEquals(1, citation.ordinal)
            assertEquals(2, repo.getMessagesByConversationId(conversation).first().size)
            mode = 2
            assertEquals("Không có căn cứ", service.ask(user, conversation, "Câu hỏi khác?", null,
                "Nguồn", "Không có căn cứ", {}, {}))
            val messages = repo.getMessagesByConversationId(conversation).first()
            assertEquals(4, messages.size)
            assertEquals("Không có căn cứ", messages.last().content)
            assertEquals(listOf(citation), repo.getCitationsByConversationId(conversation).first())
        } finally {
            db.close()
            file.delete()
        }
    }

    @Test fun failedGenerationRetriesWithoutDuplicatingAndOnlyUsesLinkedSources() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir,"qa-service.txt").apply { writeText("Thời hạn nộp báo cáo là 30 ngày.") }
        val db = Room.inMemoryDatabaseBuilder(context,DocMindDatabase::class.java).build()
        try {
            val repo = DocMindRepository(db)
            val user = repo.insertUser(UserEntity(fullName="QA",email="qa@service.test",passwordHash="x",createdAt="now"))
            val doc = repo.insertDocument(DocumentEntity(userId=user,fileName=file.name,filePath=file.absolutePath,fileType="text/plain",fileSize=file.length(),processingStatus="READY",uploadDate=1))
            val conv = repo.insertConversation(ConversationEntity(userId=user,title="QA",createdAt=1,updatedAt=1))
            repo.linkDocumentToConversation(conv,doc)
            var fail = true
            var documentEmbeds = 0
            val api = object: QaApi {
                override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch {
                    if (!query) documentEmbeds++
                    return EmbeddingBatch("test|2|v1",texts.map { floatArrayOf(1f,0f) })
                }
                override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer {
                    assertEquals(1,sources.size)
                    assertTrue(sources.single().text.contains("30 ngày"))
                    if (fail) throw QaFailure("network")
                    return QaAnswer("Thời hạn là 30 ngày. [${sources.single().id}]",listOf(sources.single().id),true)
                }
            }
            val service = DocumentQaService(repo,DocumentTextExtractor(context),api)
            var id: Long? = null
            assertTrue(runCatching {
                service.ask(user,conv,"Thời hạn?",null,"Nguồn","Không có căn cứ",{id=it},{})
            }.isFailure)
            assertNotNull(id)
            fail = false
            val result = service.ask(user,conv,"Thời hạn?",id,"Nguồn","Không có căn cứ",{},{})
            assertTrue(result.contains("30 ngày"))
            assertFalse(result.contains(file.name))
            val citation = repo.getCitationsByConversationId(conv).first().single()
            assertEquals(file.name, citation.labelSnapshot)
            assertEquals(file.readText(), citation.evidenceText)
            assertNotNull(citation.locatorPayload)
            assertTrue(result.contains("[1]"))
            assertFalse(result.contains("[d$doc:c0]"))
            assertEquals(2,repo.getMessagesByConversationId(conv).first().size)
            assertEquals(1,documentEmbeds)
        } finally { db.close(); file.delete() }
    }
}
