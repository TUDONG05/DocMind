package com.example.docmind.model.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.docmind.model.local.entity.DocumentGroupDocumentEntity
import com.example.docmind.model.local.entity.DocumentGroupEntity
import com.example.docmind.model.local.relation.DocumentGroupWithDocuments
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentGroupDao {
    @Transaction
    @Query("SELECT * FROM DocumentGroups WHERE userId = :userId ORDER BY updatedAt DESC, groupId DESC")
    fun observeGroups(userId: Long): Flow<List<DocumentGroupWithDocuments>>

    @Query("SELECT * FROM DocumentGroups WHERE groupId = :groupId AND userId = :userId LIMIT 1")
    suspend fun ownedGroup(userId: Long, groupId: Long): DocumentGroupEntity?

    @Insert
    suspend fun insertGroup(group: DocumentGroupEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDocuments(documents: List<DocumentGroupDocumentEntity>)

    @Query("UPDATE DocumentGroups SET name = :name, updatedAt = :updatedAt WHERE groupId = :groupId AND userId = :userId")
    suspend fun renameGroup(userId: Long, groupId: Long, name: String, updatedAt: Long): Int

    @Query("UPDATE DocumentGroups SET updatedAt = :updatedAt WHERE groupId = :groupId AND userId = :userId")
    suspend fun touchGroup(userId: Long, groupId: Long, updatedAt: Long): Int

    @Query("DELETE FROM DocumentGroupDocuments WHERE groupId = :groupId AND documentId IN (:documentIds)")
    suspend fun removeDocuments(groupId: Long, documentIds: List<Long>)

    @Query("DELETE FROM DocumentGroups WHERE groupId = :groupId AND userId = :userId")
    suspend fun deleteGroup(userId: Long, groupId: Long): Int
}
