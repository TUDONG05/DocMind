package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.UserEntity
import com.example.docmind.model.qa.DocumentSummaryResult
import com.example.docmind.model.qa.DocumentSummaryService
import com.example.docmind.model.qa.DocumentTextExtractor
import com.example.docmind.model.qa.EmbeddingBatch
import com.example.docmind.model.qa.QaApi
import com.example.docmind.model.qa.QaAnswer
import com.example.docmind.model.qa.QaHistory
import com.example.docmind.model.qa.QaSource
import com.example.docmind.model.repository.DocMindRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DocumentSummaryServiceTest {
    @Test fun summarizesCachesInvalidatesOnFileChangeAndCascadesOnDelete() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java).build()
        val file = File(context.cacheDir, "summary-test-${UUID.randomUUID()}.md")
        try {
            val longContent = "# Kien truc\n" + "DocMind dung MVVM va Room. ".repeat(10_000) + "KET LUAN CUOI"
            file.writeText(longContent)
            val repo = DocMindRepository(db)
            val ownerId = repo.insertUser(
                UserEntity(fullName = "Owner", email = "summary-owner@test.com", passwordHash = "x", createdAt = "now")
            )
            val otherId = repo.insertUser(
                UserEntity(fullName = "Other", email = "summary-other@test.com", passwordHash = "x", createdAt = "now")
            )
            val docId = repo.insertDocument(
                DocumentEntity(
                    userId = ownerId,
                    fileName = "architecture.md",
                    filePath = file.absolutePath,
                    fileType = "text/markdown",
                    fileSize = file.length(),
                    processingStatus = "READY",
                    uploadDate = 1L
                )
            )
            var apiCalls = 0
            val api = object : QaApi {
                override suspend fun embed(texts: List<String>, query: Boolean): EmbeddingBatch = error("unused")
                override suspend fun answer(question: String, history: List<QaHistory>, sources: List<QaSource>): QaAnswer = error("unused")
                override suspend fun summarize(title: String, content: String, language: String): DocumentSummaryResult {
                    apiCalls++
                    if (apiCalls <= 2) assertEquals(longContent, content)
                    return DocumentSummaryResult(
                        summary = "Tom tat lan $apiCalls cho $title",
                        keyPoints = listOf("MVVM", "Room")
                    )
                }
            }
            val service = DocumentSummaryService(repo, DocumentTextExtractor(context), api)

            val first = service.summarize(ownerId, docId, language = "vi")
            assertFalse(first.fromCache)
            assertEquals(1, apiCalls)
            assertEquals("Tom tat lan 1 cho architecture.md", first.summary)
            assertEquals(listOf("MVVM", "Room"), first.keyPoints)

            val cached = service.summarize(ownerId, docId, language = "vi")
            assertTrue(cached.fromCache)
            assertEquals(1, apiCalls)

            val forced = service.summarize(ownerId, docId, language = "vi", forceRefresh = true)
            assertFalse(forced.fromCache)
            assertEquals(2, apiCalls)

            file.writeText("# Kien truc moi\nBo sung tinh nang tom tat.")
            val refreshed = service.summarize(ownerId, docId, language = "vi")
            assertFalse(refreshed.fromCache)
            assertEquals(3, apiCalls)

            val denied = runCatching { service.summarize(otherId, docId, language = "vi") }.exceptionOrNull()
            assertTrue(denied is IllegalArgumentException)

            repo.deleteDocument(repo.ownedDocument(ownerId, docId))
            assertNull(db.documentSummaryDao().findByDocumentId(docId))
        } finally {
            db.close()
            file.delete()
        }
    }
}
