package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.*
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.session.UserSession
import com.example.docmind.model.source.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CitationResolverTest {
    @Test fun verifiesOwnerFileVersionAndHistoricalSourceOutsideCurrentScope() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val database = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java).build()
        val file = File.createTempFile("resolver-", ".txt", context.cacheDir)
        try {
            val repository = DocMindRepository(database)
            val userId = repository.insertUser(UserEntity(fullName = "Owner", email = "owner@resolver.test",
                passwordHash = "x", createdAt = "now"))
            val otherId = repository.insertUser(UserEntity(fullName = "Other", email = "other@resolver.test",
                passwordHash = "x", createdAt = "now"))
            val session = UserSession({}, {})
            instrumentation.runOnMainSync { session.signIn(UserEntity(userId = userId, fullName = "Owner",
                email = "owner@resolver.test", passwordHash = "x", createdAt = "now")) }
            val original = "Đáp án nằm ở đoạn này."
            file.writeText(original)
            val canonical = CanonicalDocumentParser.parse(file.readBytes(), "txt")
            val documentId = repository.insertDocument(DocumentEntity(userId = userId, fileName = file.name,
                filePath = file.absolutePath, fileType = "text/plain", fileSize = file.length(),
                processingStatus = "READY", uploadDate = 1))
            val chunk = canonical.chunks().single()
            repository.replaceQaIndex(userId, documentId, listOf(DocumentChunkEntity(documentId = documentId,
                chunkIndex = 0, content = chunk.text, locatorPayload = chunk.locatorPayload,
                sourceFingerprint = chunk.sourceFingerprint, sourceVersion = chunk.sourceVersion)))
            val revision = repository.ownedDocument(userId, documentId).indexRevision
            val conversationId = repository.createQaConversation(userId, "History")
            val questionId = repository.beginQaQuestion(userId, conversationId, "Question", null)
            val snapshot = CitedSourceSnapshot("d$documentId:c0", documentId, 0, revision, file.name,
                original, canonical.fingerprint, canonical.sourceVersion, chunk.locatorPayload)
            repository.completeQaAnswer(userId, conversationId, questionId, "Answer [1]", citations = listOf(snapshot))
            val citation = repository.getCitationsByConversationId(conversationId).first().single()
            val resolver = CitationResolver(repository, session, context)
            assertTrue(resolver.resolve(citation.citationId) is CitationResolution.Ready)
            val otherDocument = repository.insertDocument(DocumentEntity(userId = userId, fileName = "other.txt",
                filePath = "/unused", fileType = "text/plain", fileSize = 1, processingStatus = "INDEXED", uploadDate = 1))
            repository.updateQaScope(userId, conversationId, false, listOf(otherDocument))
            assertTrue(resolver.resolve(citation.citationId) is CitationResolution.Ready)
            file.writeText("Changed")
            assertTrue(resolver.resolve(citation.citationId) is CitationResolution.StaleSource)
            file.writeText(original)
            repository.replaceQaIndex(userId, documentId, listOf(DocumentChunkEntity(documentId = documentId,
                chunkIndex = 0, content = chunk.text, locatorPayload = chunk.locatorPayload,
                sourceFingerprint = chunk.sourceFingerprint, sourceVersion = chunk.sourceVersion)))
            assertTrue(resolver.resolve(citation.citationId) is CitationResolution.Ready)
            file.delete()
            assertTrue(resolver.resolve(citation.citationId) is CitationResolution.MissingFile)
            repository.deleteDocument(repository.ownedDocument(userId, documentId))
            assertEquals(original, (resolver.resolve(citation.citationId) as CitationResolution.DeletedDocument).citation.evidenceText)
            instrumentation.runOnMainSync {
                session.signIn(UserEntity(userId = otherId, fullName = "Other", email = "other@resolver.test",
                    passwordHash = "x", createdAt = "now"))
            }
            assertEquals(CitationResolution.AccessDenied, resolver.resolve(citation.citationId))
            instrumentation.runOnMainSync { session.logout() }
            assertEquals(CitationResolution.AccessDenied, resolver.resolve(citation.citationId))
        } finally {
            database.close()
            file.delete()
        }
    }
}
