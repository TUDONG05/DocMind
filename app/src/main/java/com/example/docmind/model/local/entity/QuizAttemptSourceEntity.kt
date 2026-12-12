package com.example.docmind.model.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "QuizAttemptSources",
    primaryKeys = ["quizId", "documentId"],
    foreignKeys = [
        ForeignKey(
            entity = QuizAttemptEntity::class,
            parentColumns = ["quizId"],
            childColumns = ["quizId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["documentId"])]
)
data class QuizAttemptSourceEntity(
    val quizId: Long,
    val documentId: Long,
    val documentNameSnapshot: String,
    val sourceFingerprint: String,
    val sourceVersion: String
)
