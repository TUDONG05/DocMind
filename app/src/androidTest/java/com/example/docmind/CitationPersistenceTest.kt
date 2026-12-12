package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.*
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.source.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CitationPersistenceTest {
    @Test fun atomicValidationKeepsQuestionAndSnapshotSurvivesDocumentDeletion() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java).build()
        try {
            val repository = DocMindRepository(db)
            val user = repository.insertUser(UserEntity(fullName = "Citation", email = "citation@test",
                passwordHash = "x", createdAt = "now"))
            val other = repository.insertUser(UserEntity(fullName = "Other", email = "other@test",
                passwordHash = "x", createdAt = "now"))
            val documentId = repository.insertDocument(DocumentEntity(userId = user, fileName = "same.txt",
                filePath = "/missing", fileType = "text/plain", fileSize = 3,
                processingStatus = "READY", uploadDate = 1))
            val payload = SourceLocator(SourceKind.TEXT, listOf(SourceSpan(0, 3))).encode()
            repository.replaceQaIndex(user, documentId, listOf(DocumentChunkEntity(documentId = documentId,
                chunkIndex = 0, content = "abc", locatorPayload = payload,
                sourceFingerprint = "fingerprint", sourceVersion = "version")))
            val document = repository.ownedDocument(user, documentId)
            val conversation = repository.createQaConversation(user, "Sources")
            val question = repository.beginQaQuestion(user, conversation, "Question?", null)
            val source = CitedSourceSnapshot("d$documentId:c0", documentId, 0,
                document.indexRevision, "same.txt", "abc", "fingerprint", "version", payload)
            assertTrue(runCatching {
                repository.completeQaAnswer(user, conversation, question, "Answer [1]", citations =
                    listOf(source, source.copy(sourceId = "d$documentId:c1", chunkIndex = 1)))
            }.isFailure)
            assertEquals(1, repository.getMessagesByConversationId(conversation).first().size)
            assertTrue(repository.getCitationsByConversationId(conversation).first().isEmpty())
            repository.completeQaAnswer(user, conversation, question, "Answer [1]", citations = listOf(source))
            val citation = repository.getCitationsByConversationId(conversation).first().single()
            assertNull(repository.findOwnedCitation(other, citation.citationId))
            assertEquals("abc", repository.findOwnedCitation(user, citation.citationId)?.evidenceText)
            assertTrue(runCatching {
                repository.completeQaAnswer(user, conversation, question, "Duplicate", citations = listOf(source))
            }.isFailure)
            val assistant = repository.getMessagesByConversationId(conversation).first().last()
            db.messageDao().updateMessage(assistant.copy(content = "Updated [1]"))
            assertEquals(1, repository.getCitationsByConversationId(conversation).first().size)
            repository.deleteDocument(document)
            val retained = repository.getCitationsByConversationId(conversation).first().single()
            assertNull(retained.documentId)
            assertEquals("abc", retained.evidenceText)
            db.conversationDao().deleteConversationById(conversation)
            assertNull(repository.findOwnedCitation(user, citation.citationId))
        } finally {
            db.close()
        }
    }

    @Test fun changedIndexRejectsCompletionWithoutWritingAssistant() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java).build()
        try {
            val repository = DocMindRepository(db)
            val user = repository.insertUser(UserEntity(fullName = "Race", email = "race@test", passwordHash = "x", createdAt = "now"))
            val documentId = repository.insertDocument(DocumentEntity(userId = user, fileName = "x.txt",
                filePath = "/missing", fileType = "text/plain", fileSize = 3, processingStatus = "READY", uploadDate = 1))
            val payload = SourceLocator(SourceKind.TEXT, listOf(SourceSpan(0, 3))).encode()
            val chunk = DocumentChunkEntity(documentId = documentId, chunkIndex = 0, content = "abc",
                locatorPayload = payload, sourceFingerprint = "hash", sourceVersion = "v")
            repository.replaceQaIndex(user, documentId, listOf(chunk))
            val revision = repository.ownedDocument(user, documentId).indexRevision
            val conversation = repository.createQaConversation(user, "Race")
            val question = repository.beginQaQuestion(user, conversation, "Question?", null)
            val source = CitedSourceSnapshot("d$documentId:c0", documentId, 0, revision, "x.txt", "abc", "hash", "v", payload)
            repository.replaceQaIndex(user, documentId, listOf(chunk))
            assertTrue(runCatching {
                repository.completeQaAnswer(user, conversation, question, "Answer", citations = listOf(source))
            }.isFailure)
            assertEquals(1, repository.getMessagesByConversationId(conversation).first().size)
        } finally {
            db.close()
        }
    }
}
