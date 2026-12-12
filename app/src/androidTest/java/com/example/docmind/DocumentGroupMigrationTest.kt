package com.example.docmind

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.repository.DocumentGroupRepository
import com.example.docmind.model.repository.QuizRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DocumentGroupMigrationTest {
    @Test fun migratesPopulatedVersionSixPreservesAllContentAndTheQuizSourceDeletionTrigger() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "groups-migration-${UUID.randomUUID()}.db"
        LegacyDatabaseFixture.create(context, name, 2, assistantContent = "Saved answer")
        val legacy = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("Existing database required")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        check(oldVersion == 2 && newVersion == 6)
                        DocMindDatabase.MIGRATION_2_3.migrate(db)
                        DocMindDatabase.MIGRATION_3_4.migrate(db)
                        DocMindDatabase.MIGRATION_4_5.migrate(db)
                        DocMindDatabase.MIGRATION_5_6.migrate(db)
                    }
                }).build()
        )
        legacy.writableDatabase.apply {
            execSQL("INSERT INTO DocumentSummaries(documentId,summaryText,keyPointsPayload,sourceFingerprint,sourceVersion,languageTag,generatedAt) VALUES(1,'Saved summary','points','fp','v1','vi',1)")
            execSQL("INSERT INTO MessageCitations(messageId,ordinal,documentId,labelSnapshot,evidenceText) VALUES(2,1,1,'saved.md','Saved evidence')")
            execSQL(
                "INSERT INTO QuizAttempts(quizId,userId,documentId,documentNameSnapshot,questionsPayload,answersPayload,sourceFingerprint,sourceVersion,createdAt,submittedAt) VALUES(1,1,1,'saved.md',?,'000000010000000100000002','fp','v1',1,2)",
                arrayOf("000000010000000100015100014100014200014300014400000002000145000158")
            )
            execSQL("INSERT INTO QuizAttemptSources(quizId,documentId,documentNameSnapshot,sourceFingerprint,sourceVersion) VALUES(1,1,'saved.md','fp','v1')")
        }
        legacy.close()
        var database: DocMindDatabase? = null
        try {
            val migrated = Room.databaseBuilder(context, DocMindDatabase::class.java, name)
                .addMigrations(DocMindDatabase.MIGRATION_6_7).build()
            database = migrated
            assertEquals(7, migrated.openHelper.readableDatabase.version)
            val repository = DocMindRepository(migrated)
            assertEquals("Saved user", repository.findUserById(1)?.fullName)
            assertEquals("saved.md", repository.ownedDocument(1, 1).fileName)
            assertEquals("Saved evidence", repository.getChunksByDocumentId(1).first().single().content)
            assertEquals("Saved summary", migrated.documentSummaryDao().findByDocumentId(1)?.summaryText)
            val conversation = repository.qaContext(1, 1)
            assertEquals("Saved chat", conversation.conversation.title)
            assertEquals(listOf(1L), conversation.documents.map { it.documentId })
            assertEquals(listOf("Saved question", "Saved answer"), conversation.messages.map { it.content })
            val citations = repository.getCitationsByConversationId(1).first()
            assertEquals("Saved evidence", citations.single().evidenceText)
            assertEquals(100, QuizRepository(migrated).get(1, 1).scorePercent)
            val groups = DocumentGroupRepository(migrated)
            assertTrue(groups.observeGroups(1).first().isEmpty())
            val groupId = groups.createGroup(1, "Saved group", listOf(1))
            migrated.close()

            val reopened = Room.databaseBuilder(context, DocMindDatabase::class.java, name)
                .addMigrations(DocMindDatabase.MIGRATION_6_7).build()
            database = reopened
            val saved = DocumentGroupRepository(reopened).observeGroups(1).first().single()
            assertEquals(groupId, saved.group.groupId)
            assertEquals("Saved group", saved.group.name)
            assertEquals(listOf(1L), saved.documents.map { it.documentId })

            reopened.openHelper.writableDatabase.apply {
                execSQL("INSERT INTO Documents(documentId,userId,fileName,filePath,fileType,fileSize,processingStatus,uploadDate) VALUES(2,1,'second.md','/second','text/plain',1,'INDEXED',1)")
                execSQL("INSERT INTO QuizAttemptSources(quizId,documentId,documentNameSnapshot,sourceFingerprint,sourceVersion) VALUES(1,2,'second.md','fp2','v1')")
                execSQL("DELETE FROM Documents WHERE documentId = 2")
            }
            reopened.openHelper.readableDatabase.query("SELECT COUNT(*) FROM QuizAttempts").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
            assertEquals(listOf(1L), DocumentGroupRepository(reopened).observeGroups(1).first().single().documents.map { it.documentId })
            reopened.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToNext()) }
        } finally {
            database?.close()
            context.deleteDatabase(name)
        }
    }
}
