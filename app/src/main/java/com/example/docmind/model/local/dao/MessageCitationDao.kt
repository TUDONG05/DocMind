package com.example.docmind.model.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.docmind.model.local.entity.MessageCitationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageCitationDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCitations(citations: List<MessageCitationEntity>)

    @Query("SELECT * FROM MessageCitations WHERE citationId = :citationId AND messageId IN (SELECT messageId FROM Messages WHERE conversationId IN (SELECT conversationId FROM Conversations WHERE userId = :userId))")
    suspend fun findOwnedCitation(userId: Long, citationId: Long): MessageCitationEntity?

    @Query("SELECT MessageCitations.* FROM MessageCitations INNER JOIN Messages ON Messages.messageId = MessageCitations.messageId WHERE Messages.conversationId = :conversationId ORDER BY MessageCitations.messageId, ordinal")
    fun getCitationsByConversationId(conversationId: Long): Flow<List<MessageCitationEntity>>
}
