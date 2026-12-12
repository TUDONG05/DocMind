package com.example.docmind.model.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "DocumentSummaries",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["documentId"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["documentId"], unique = true)
    ]
)
data class DocumentSummaryEntity(
    @PrimaryKey
    @ColumnInfo(name = "documentId")
    val documentId: Long,

    @ColumnInfo(name = "summaryText")
    val summaryText: String,

    @ColumnInfo(name = "keyPointsPayload")
    val keyPointsPayload: String,

    @ColumnInfo(name = "sourceFingerprint")
    val sourceFingerprint: String,

    @ColumnInfo(name = "sourceVersion")
    val sourceVersion: String,

    @ColumnInfo(name = "languageTag")
    val languageTag: String,

    @ColumnInfo(name = "generatedAt")
    val generatedAt: Long
)
