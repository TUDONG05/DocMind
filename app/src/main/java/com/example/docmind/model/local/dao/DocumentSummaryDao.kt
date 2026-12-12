package com.example.docmind.model.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.docmind.model.local.entity.DocumentSummaryEntity

@Dao
interface DocumentSummaryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSummary(summary: DocumentSummaryEntity)

    @Query("SELECT * FROM DocumentSummaries WHERE documentId = :documentId LIMIT 1")
    suspend fun findByDocumentId(documentId: Long): DocumentSummaryEntity?

    @Query("DELETE FROM DocumentSummaries WHERE documentId = :documentId")
    suspend fun deleteByDocumentId(documentId: Long)
}
