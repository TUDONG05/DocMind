package com.example.docmind.model.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "DocumentGroups",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["userId"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["userId"])]
)
data class DocumentGroupEntity(
    @PrimaryKey(autoGenerate = true)
    val groupId: Long = 0,
    val userId: Long,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long
)
