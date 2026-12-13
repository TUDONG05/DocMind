package com.example.docmind.model.local.relation

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.DocumentGroupDocumentEntity
import com.example.docmind.model.local.entity.DocumentGroupEntity

data class DocumentGroupWithDocuments(
    @Embedded
    val group: DocumentGroupEntity,
    @Relation(
        parentColumn = "groupId",
        entityColumn = "documentId",
        associateBy = Junction(DocumentGroupDocumentEntity::class)
    )
    val documents: List<DocumentEntity>
)
