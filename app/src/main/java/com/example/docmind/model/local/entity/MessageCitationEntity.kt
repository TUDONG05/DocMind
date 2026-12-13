package com.example.docmind.model.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "MessageCitations",
    foreignKeys = [
        ForeignKey(entity = MessageEntity::class, parentColumns = ["messageId"],
            childColumns = ["messageId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = DocumentEntity::class, parentColumns = ["documentId"],
            childColumns = ["documentId"], onDelete = ForeignKey.SET_NULL)
    ],
    indices = [Index(value = ["messageId", "ordinal"], unique = true), Index(value = ["documentId"])]
)
data class MessageCitationEntity(
    @PrimaryKey(autoGenerate = true) val citationId: Long = 0,
    val messageId: Long,
    val ordinal: Int,
    val documentId: Long?,
    val labelSnapshot: String,
    val evidenceText: String,
    val sourceFingerprint: String?,
    val sourceVersion: String?,
    val locatorVersion: Int?,
    val locatorPayload: String?
)
