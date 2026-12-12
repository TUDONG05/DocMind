package com.example.docmind

import android.content.Context
import android.database.sqlite.SQLiteDatabase

object LegacyDatabaseFixture {
    fun create(context: Context, name: String, version: Int, assistantContent: String? = null) {
        require(version in 1..2)
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(path, null).use { database ->
            val tables = listOf(
                "CREATE TABLE Users (userId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, fullName TEXT NOT NULL, email TEXT NOT NULL, passwordHash TEXT NOT NULL, avatarUrl TEXT, createdAt TEXT NOT NULL)",
                "CREATE TABLE Documents (documentId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, userId INTEGER NOT NULL, fileName TEXT NOT NULL, filePath TEXT NOT NULL, fileType TEXT NOT NULL, fileSize INTEGER NOT NULL, processingStatus TEXT NOT NULL, uploadDate INTEGER NOT NULL, FOREIGN KEY(userId) REFERENCES Users(userId) ON UPDATE NO ACTION ON DELETE CASCADE)",
                "CREATE TABLE DocumentChunks (chunkId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, documentId INTEGER NOT NULL, chunkIndex INTEGER NOT NULL, content TEXT NOT NULL, pageNumber INTEGER, embedding BLOB, embeddingModel TEXT, FOREIGN KEY(documentId) REFERENCES Documents(documentId) ON UPDATE NO ACTION ON DELETE CASCADE)",
                "CREATE TABLE Conversations (conversationId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, userId INTEGER NOT NULL, title TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL" +
                    (if (version == 2) ", allDocuments INTEGER NOT NULL DEFAULT 0, scopeRevision INTEGER NOT NULL DEFAULT 0, scopeStartMessageId INTEGER NOT NULL DEFAULT 0" else "") +
                    ", FOREIGN KEY(userId) REFERENCES Users(userId) ON UPDATE NO ACTION ON DELETE CASCADE)",
                "CREATE TABLE ConversationDocuments (conversationDocumentId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, documentId INTEGER NOT NULL, conversationId INTEGER NOT NULL, addedAt INTEGER NOT NULL, FOREIGN KEY(documentId) REFERENCES Documents(documentId) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(conversationId) REFERENCES Conversations(conversationId) ON UPDATE NO ACTION ON DELETE CASCADE)",
                "CREATE TABLE Messages (messageId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, conversationId INTEGER NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, createdAt INTEGER NOT NULL, FOREIGN KEY(conversationId) REFERENCES Conversations(conversationId) ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            tables.forEach(database::execSQL)
            listOf("Users" to "email", "Documents" to "userId", "DocumentChunks" to "documentId",
                "Conversations" to "userId", "Messages" to "conversationId",
                "ConversationDocuments" to "documentId", "ConversationDocuments" to "conversationId").forEach { (table, column) ->
                database.execSQL("CREATE ${if (table == "Users") "UNIQUE " else ""}INDEX index_${table}_${column} ON $table($column)")
            }
            database.execSQL("CREATE UNIQUE INDEX index_ConversationDocuments_conversationId_documentId ON ConversationDocuments(conversationId, documentId)")
            database.execSQL("INSERT INTO Users VALUES(1, 'Saved user', 'migration@test.com', 'hash', NULL, 'now')")
            database.execSQL("INSERT INTO Documents VALUES(1, 1, 'saved.md', '/saved', 'text/markdown', 1, 'INDEXED', 1)")
            database.execSQL("INSERT INTO Conversations(conversationId,userId,title,createdAt,updatedAt) VALUES(1,1,'Saved chat',1,1)")
            database.execSQL("INSERT INTO ConversationDocuments VALUES(1,1,1,1)")
            database.execSQL("INSERT INTO Messages VALUES(1,1,'user','Saved question',1)")
            assistantContent?.let { content ->
                database.execSQL("INSERT INTO Messages VALUES(2,1,'assistant',?,2)", arrayOf(content))
            }
            database.execSQL("INSERT INTO DocumentChunks VALUES(1,1,0,'Saved evidence',NULL,NULL,NULL)")
            database.version = version
        }
    }
}
