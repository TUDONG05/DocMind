package com.example.docmind

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.quiz.QuizQuestion
import com.example.docmind.model.repository.QuizRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class QuizMigrationTest {
    @Test fun migratesVersionFiveLegacyPayloadsAndPreservesDraftAndSubmittedResults() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "quiz-five-migration-${UUID.randomUUID()}.db"
        LegacyDatabaseFixture.create(context, name, 2)
        val legacy = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("Existing database required")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        DocMindDatabase.MIGRATION_2_3.migrate(db)
                        DocMindDatabase.MIGRATION_3_4.migrate(db)
                        DocMindDatabase.MIGRATION_4_5.migrate(db)
                    }
                }).build()
        )
        val oldQuestions = "000000010000000100015100014100014200014300014400000002000145000158"
        legacy.writableDatabase.execSQL(
            "INSERT INTO QuizAttempts(quizId,userId,documentId,documentNameSnapshot,questionsPayload,answersPayload,sourceFingerprint,sourceVersion,createdAt,submittedAt) VALUES(1,1,1,'original.md',?,'0000000100000001ffffffff','fp','v1',1,NULL)",
            arrayOf(oldQuestions)
        )
        legacy.writableDatabase.execSQL(
            "INSERT INTO QuizAttempts(quizId,userId,documentId,documentNameSnapshot,questionsPayload,answersPayload,sourceFingerprint,sourceVersion,createdAt,submittedAt) VALUES(2,1,1,'original.md',?,'000000010000000100000002','fp','v1',2,3)",
            arrayOf(oldQuestions)
        )
        legacy.close()
        var database: DocMindDatabase? = null
        try {
            val migrated = Room.databaseBuilder(context, DocMindDatabase::class.java, name)
                .addMigrations(DocMindDatabase.MIGRATION_5_6, DocMindDatabase.MIGRATION_6_7)
                .addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
            database = migrated
            val repository = QuizRepository(migrated)
            val draft = repository.get(1, 1)
            assertEquals(listOf<Int?>(null), draft.answers)
            assertNull(draft.submittedAt)
            assertEquals("original.md", draft.sources.single().documentName)
            assertEquals("original.md", draft.questions.single().sourceDocumentName)
            assertEquals(1L, draft.questions.single().sourceDocumentId)
            val submitted = repository.get(1, 2)
            assertEquals(100, submitted.scorePercent)
            assertEquals(3L, submitted.submittedAt)
            assertEquals(listOf(2L, 1L), repository.list(1, 1).map { it.id })
            migrated.close()
            val reopened = Room.databaseBuilder(context, DocMindDatabase::class.java, name)
                .addMigrations(DocMindDatabase.MIGRATION_5_6, DocMindDatabase.MIGRATION_6_7)
                .addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
            database = reopened
            assertEquals(submitted, QuizRepository(reopened).get(1, 2))
            reopened.openHelper.writableDatabase.execSQL("DELETE FROM Documents WHERE documentId = 1")
            reopened.openHelper.readableDatabase.query("SELECT COUNT(*) FROM QuizAttempts").use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
        } finally {
            database?.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun migratesVersionFourPreservesExistingDataAndResumesDraftAfterReopening() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "quiz-migration-${UUID.randomUUID()}.db"
        LegacyDatabaseFixture.create(context, name, 2, assistantContent = "Saved answer")
        val legacy = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) = error("Existing database required")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        check(oldVersion == 2 && newVersion == 4)
                        DocMindDatabase.MIGRATION_2_3.migrate(db)
                        DocMindDatabase.MIGRATION_3_4.migrate(db)
                    }
                }).build()
        )
        legacy.writableDatabase.execSQL(
            "INSERT INTO DocumentSummaries(documentId,summaryText,keyPointsPayload,sourceFingerprint,sourceVersion,languageTag,generatedAt) VALUES(1,'Saved summary','points','fp','v1','vi',1)"
        )
        legacy.close()
        var database: DocMindDatabase? = null
        try {
            val firstDatabase = Room.databaseBuilder(context, DocMindDatabase::class.java, name)
                .addMigrations(DocMindDatabase.MIGRATION_4_5, DocMindDatabase.MIGRATION_5_6, DocMindDatabase.MIGRATION_6_7).addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
            database = firstDatabase
            assertEquals(7, firstDatabase.openHelper.readableDatabase.version)
            assertEquals("Saved user", firstDatabase.userDao().findUserById(1)?.fullName)
            assertEquals("Saved summary", firstDatabase.documentSummaryDao().findByDocumentId(1)?.summaryText)
            firstDatabase.openHelper.readableDatabase.query("SELECT content FROM Messages WHERE messageId = 2").use {
                assertTrue(it.moveToFirst())
                assertEquals("Saved answer", it.getString(0))
            }
            val repository = QuizRepository(firstDatabase)
            val questions = listOf(QuizQuestion("Question?", listOf("A", "B", "C", "D"), 2, "Explanation", "Evidence"))
            val attempt = repository.create(1, 1, questions, "fp", "v1")
            repository.answer(1, attempt.id, 0, 2)
            firstDatabase.close()
            val reopened = Room.databaseBuilder(context, DocMindDatabase::class.java, name)
                .addMigrations(DocMindDatabase.MIGRATION_4_5, DocMindDatabase.MIGRATION_5_6, DocMindDatabase.MIGRATION_6_7).addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
            database = reopened
            val resumedRepository = QuizRepository(reopened)
            val resumed = resumedRepository.get(1, attempt.id)
            assertEquals(listOf(2), resumed.answers)
            assertNull(resumed.submittedAt)
            assertEquals(questions.map { it.copy(sourceDocumentId = 1, sourceDocumentName = "saved.md") }, resumed.questions)
            assertEquals(100, resumedRepository.submit(1, attempt.id).scorePercent)
            reopened.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use {
                assertFalse(it.moveToNext())
            }
        } finally {
            database?.close()
            context.deleteDatabase(name)
        }
    }
}
