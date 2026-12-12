package com.example.docmind.model.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.docmind.model.local.dao.ConversationDao
import com.example.docmind.model.local.dao.ConversationDocumentDao
import com.example.docmind.model.local.dao.DocumentChunkDao
import com.example.docmind.model.local.dao.DocumentDao
import com.example.docmind.model.local.dao.DocumentSummaryDao
import com.example.docmind.model.local.dao.MessageDao
import com.example.docmind.model.local.dao.MessageCitationDao
import com.example.docmind.model.local.dao.UserDao
import com.example.docmind.model.local.entity.ConversationDocumentEntity
import com.example.docmind.model.local.entity.ConversationEntity
import com.example.docmind.model.local.entity.DocumentChunkEntity
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.DocumentSummaryEntity
import com.example.docmind.model.local.entity.MessageEntity
import com.example.docmind.model.local.entity.MessageCitationEntity
import com.example.docmind.model.local.entity.UserEntity

@Database(
    entities = [
        UserEntity::class,
        DocumentEntity::class,
        DocumentChunkEntity::class,
        DocumentSummaryEntity::class,
        ConversationEntity::class,
        ConversationDocumentEntity::class,
        MessageEntity::class,
        MessageCitationEntity::class,
    ],
    version = 4,
    exportSchema = true
)
abstract class DocMindDatabase : RoomDatabase() {

    abstract fun userDao(): UserDao
    abstract fun documentDao(): DocumentDao
    abstract fun documentChunkDao(): DocumentChunkDao
    abstract fun documentSummaryDao(): DocumentSummaryDao
    abstract fun conversationDao(): ConversationDao
    abstract fun conversationDocumentDao(): ConversationDocumentDao
    abstract fun messageDao(): MessageDao
    abstract fun messageCitationDao(): MessageCitationDao

    companion object {
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Conversations ADD COLUMN allDocuments INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE Conversations ADD COLUMN scopeRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE Conversations ADD COLUMN scopeStartMessageId INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE Documents ADD COLUMN sourceFingerprint TEXT")
                db.execSQL("ALTER TABLE Documents ADD COLUMN sourceVersion TEXT")
                db.execSQL("ALTER TABLE Documents ADD COLUMN indexRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE DocumentChunks ADD COLUMN locatorPayload TEXT")
                db.execSQL("ALTER TABLE DocumentChunks ADD COLUMN sourceFingerprint TEXT")
                db.execSQL("ALTER TABLE DocumentChunks ADD COLUMN sourceVersion TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS MessageCitations (citationId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, messageId INTEGER NOT NULL, ordinal INTEGER NOT NULL, documentId INTEGER, labelSnapshot TEXT NOT NULL, evidenceText TEXT NOT NULL, sourceFingerprint TEXT, sourceVersion TEXT, locatorVersion INTEGER, locatorPayload TEXT, FOREIGN KEY(messageId) REFERENCES Messages(messageId) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(documentId) REFERENCES Documents(documentId) ON UPDATE NO ACTION ON DELETE SET NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_MessageCitations_messageId_ordinal ON MessageCitations(messageId, ordinal)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_MessageCitations_documentId ON MessageCitations(documentId)")
            }
        }
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS DocumentSummaries (documentId INTEGER NOT NULL, summaryText TEXT NOT NULL, keyPointsPayload TEXT NOT NULL, sourceFingerprint TEXT NOT NULL, sourceVersion TEXT NOT NULL, languageTag TEXT NOT NULL, generatedAt INTEGER NOT NULL, PRIMARY KEY(documentId), FOREIGN KEY(documentId) REFERENCES Documents(documentId) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_DocumentSummaries_documentId ON DocumentSummaries(documentId)")
            }
        }

        @Volatile
        private var INSTANCE: DocMindDatabase? = null

        fun getInstance(context: Context): DocMindDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    DocMindDatabase::class.java,
                    "docmind_database.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
