package com.example.docmind.model.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.QuizAttemptEntity
import com.example.docmind.model.local.entity.QuizAttemptSourceEntity

@Dao
interface QuizAttemptDao {
    @Insert
    suspend fun insert(attempt: QuizAttemptEntity): Long

    @Insert
    suspend fun insertSources(sources: List<QuizAttemptSourceEntity>)

    @Query("SELECT * FROM QuizAttemptSources WHERE quizId = :attemptId ORDER BY documentId")
    suspend fun sources(attemptId: Long): List<QuizAttemptSourceEntity>

    @Query("SELECT QuizAttempts.* FROM QuizAttempts WHERE userId = :userId AND (SELECT COUNT(*) FROM QuizAttemptSources WHERE quizId = QuizAttempts.quizId) = :sourceCount AND (SELECT COUNT(*) FROM QuizAttemptSources WHERE quizId = QuizAttempts.quizId AND documentId IN (:documentIds)) = :sourceCount ORDER BY createdAt DESC, quizId DESC")
    suspend fun listExactSources(userId: Long, documentIds: List<Long>, sourceCount: Int): List<QuizAttemptEntity>

    @Query("SELECT * FROM Documents WHERE documentId = :documentId AND userId = :userId LIMIT 1")
    suspend fun ownedDocument(userId: Long, documentId: Long): DocumentEntity?

    @Query("SELECT QuizAttempts.* FROM QuizAttempts INNER JOIN Documents ON Documents.documentId = QuizAttempts.documentId WHERE QuizAttempts.quizId = :attemptId AND QuizAttempts.userId = :userId AND Documents.userId = :userId LIMIT 1")
    suspend fun findOwned(userId: Long, attemptId: Long): QuizAttemptEntity?

    @Query("SELECT * FROM QuizAttempts WHERE userId = :userId AND documentId = :documentId ORDER BY createdAt DESC, quizId DESC")
    suspend fun list(userId: Long, documentId: Long): List<QuizAttemptEntity>

    @Query("UPDATE QuizAttempts SET answersPayload = :answersPayload WHERE quizId = :attemptId AND userId = :userId AND submittedAt IS NULL")
    suspend fun saveAnswers(userId: Long, attemptId: Long, answersPayload: String): Int

    @Query("UPDATE QuizAttempts SET submittedAt = :submittedAt WHERE quizId = :attemptId AND userId = :userId AND submittedAt IS NULL")
    suspend fun markSubmitted(userId: Long, attemptId: Long, submittedAt: Long): Int
}
