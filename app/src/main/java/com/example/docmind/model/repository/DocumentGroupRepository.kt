package com.example.docmind.model.repository

import androidx.room.withTransaction
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.DocumentGroupDocumentEntity
import com.example.docmind.model.local.entity.DocumentGroupEntity
import com.example.docmind.model.local.relation.DocumentGroupWithDocuments
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class DocumentGroupRepository(private val database: DocMindDatabase) {
    private val dao = database.documentGroupDao()

    fun observeGroups(userId: Long): Flow<List<DocumentGroupWithDocuments>> = dao.observeGroups(userId).map { groups ->
        groups.map { entry ->
            entry.copy(documents = entry.documents.filter { it.userId == userId }.sortedBy { it.documentId })
        }
    }

    suspend fun createGroup(userId: Long, name: String, documentIds: List<Long>): Long = database.withTransaction {
        requireNotNull(database.userDao().findUserById(userId)) { "User unavailable" }
        val normalizedName = normalizeName(name)
        val ids = ownedDocumentIds(userId, documentIds)
        val now = System.currentTimeMillis()
        val groupId = dao.insertGroup(DocumentGroupEntity(userId = userId, name = normalizedName, createdAt = now, updatedAt = now))
        dao.insertDocuments(ids.map { DocumentGroupDocumentEntity(groupId, it) })
        groupId
    }

    suspend fun renameGroup(userId: Long, groupId: Long, name: String) = database.withTransaction {
        requireNotNull(dao.ownedGroup(userId, groupId)) { "Group unavailable" }
        val normalizedName = normalizeName(name)
        check(dao.renameGroup(userId, groupId, normalizedName, System.currentTimeMillis()) == 1)
    }

    suspend fun addDocuments(userId: Long, groupId: Long, documentIds: List<Long>) = database.withTransaction {
        requireNotNull(dao.ownedGroup(userId, groupId)) { "Group unavailable" }
        val ids = ownedDocumentIds(userId, documentIds)
        dao.insertDocuments(ids.map { DocumentGroupDocumentEntity(groupId, it) })
        check(dao.touchGroup(userId, groupId, System.currentTimeMillis()) == 1)
    }

    suspend fun removeDocuments(userId: Long, groupId: Long, documentIds: List<Long>) = database.withTransaction {
        requireNotNull(dao.ownedGroup(userId, groupId)) { "Group unavailable" }
        val ids = ownedDocumentIds(userId, documentIds)
        dao.removeDocuments(groupId, ids)
        check(dao.touchGroup(userId, groupId, System.currentTimeMillis()) == 1)
    }

    suspend fun deleteGroup(userId: Long, groupId: Long) = database.withTransaction {
        requireNotNull(dao.ownedGroup(userId, groupId)) { "Group unavailable" }
        check(dao.deleteGroup(userId, groupId) == 1)
    }

    private suspend fun ownedDocumentIds(userId: Long, documentIds: List<Long>): List<Long> =
        documentIds.distinct().also { ids ->
            ids.forEach { documentId ->
                val document = database.documentDao().getDocumentById(documentId).first()
                require(document != null && document.userId == userId) { "Document unavailable" }
            }
        }

    private fun normalizeName(name: String): String {
        val normalized = buildString {
            var pendingSpace = false
            name.forEach { character ->
                if (character.isWhitespace() || character == '\u0085') {
                    if (isNotEmpty()) pendingSpace = true
                } else {
                    if (pendingSpace) append(' ')
                    append(character)
                    pendingSpace = false
                }
            }
        }
        require(normalized.isNotEmpty() && normalized.length <= 80) { "Invalid group name" }
        return normalized
    }
}
