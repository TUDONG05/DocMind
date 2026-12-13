package com.example.docmind.model.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "QuizAttempts",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["userId"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["userId"]), Index(value = ["documentId"])]
)
data class QuizAttemptEntity(
    @PrimaryKey(autoGenerate = true)
    val quizId: Long = 0,
    val userId: Long,
    val documentId: Long,
    val documentNameSnapshot: String,
    val questionsPayload: String,
    val answersPayload: String,
    val sourceFingerprint: String,
    val sourceVersion: String,
    val createdAt: Long,
    val submittedAt: Long? = null
)
