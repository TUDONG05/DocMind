package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.repository.DocMindRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CitationMigrationTest {
    @Test fun migratesBothLegacyVersionsWithoutChangingSavedContent() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (version in 1..2) {
            val name = "citation-migration-${UUID.randomUUID()}.db"
            val legacyAnswer = "Nội dung trả lời [1].\n\nNguồn tài liệu:\n[1] saved.md\nSaved evidence"
            LegacyDatabaseFixture.create(context, name, version, assistantContent = legacyAnswer)
            val database = Room.databaseBuilder(context, DocMindDatabase::class.java, name)
                .addMigrations(DocMindDatabase.MIGRATION_1_2, DocMindDatabase.MIGRATION_2_3, DocMindDatabase.MIGRATION_3_4, DocMindDatabase.MIGRATION_4_5, DocMindDatabase.MIGRATION_5_6, DocMindDatabase.MIGRATION_6_7).addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
            try {
                val repository = DocMindRepository(database)
                assertEquals("Saved user", repository.findUserById(1)!!.fullName)
                val messages = repository.getMessagesByConversationId(1).first()
                assertEquals(2, messages.size)
                assertEquals("Saved question", messages.first().content)
                assertEquals(legacyAnswer, messages.last().content)
                assertEquals("assistant", messages.last().role)
                assertEquals("Saved evidence", repository.getChunksByDocumentId(1).first().single().content)
                assertNull(repository.ownedDocument(1, 1).sourceFingerprint)
                assertEquals(0L, repository.ownedDocument(1, 1).indexRevision)
                assertTrue(repository.getCitationsByConversationId(1).first().isEmpty())
                assertNull(repository.getDocumentSummary(1, 1))
                assertEquals(7, database.openHelper.readableDatabase.version)
                val cursor = database.openHelper.readableDatabase.query("PRAGMA foreign_key_check")
                cursor.use { assertFalse(it.moveToNext()) }
            } finally {
                database.close()
                context.deleteDatabase(name)
            }
        }
    }
}
