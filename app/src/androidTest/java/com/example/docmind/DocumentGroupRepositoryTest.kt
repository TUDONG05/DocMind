package com.example.docmind

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.DocumentGroupDocumentEntity
import com.example.docmind.model.local.entity.UserEntity
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.repository.DocumentGroupRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DocumentGroupRepositoryTest {
    @Test fun createsEmptyGroupsNormalizesNamesAndSupportsManyToManyWithoutDuplicateLinks() = runBlocking {
        fixture { database, documents, owner, _, first, second, _ ->
            val groups = DocumentGroupRepository(database)
            val empty = groups.createGroup(owner, "\u00a0 Môn\n học\u2003 ", emptyList())
            val populated = groups.createGroup(owner, "Ôn thi", listOf(first.documentId, first.documentId))
            groups.addDocuments(owner, populated, listOf(first.documentId, second.documentId, second.documentId))
            groups.addDocuments(owner, empty, listOf(first.documentId))
            var saved = groups.observeGroups(owner).first().associateBy { it.group.groupId }
            assertEquals("Môn học", saved.getValue(empty).group.name)
            assertEquals(listOf(first.documentId), saved.getValue(empty).documents.map { it.documentId })
            assertEquals(listOf(first.documentId, second.documentId), saved.getValue(populated).documents.map { it.documentId })
            assertTrue(saved.values.all { it.group.createdAt > 0 && it.group.updatedAt >= it.group.createdAt })
            groups.renameGroup(owner, empty, "  📚\u202fAndroid  ")
            groups.removeDocuments(owner, populated, listOf(first.documentId, first.documentId))
            saved = groups.observeGroups(owner).first().associateBy { it.group.groupId }
            assertEquals("📚 Android", saved.getValue(empty).group.name)
            assertEquals(listOf(second.documentId), saved.getValue(populated).documents.map { it.documentId })
            groups.removeDocuments(owner, populated, listOf(second.documentId))
            assertTrue(groups.observeGroups(owner).first().single { it.group.groupId == populated }.documents.isEmpty())
            assertEquals(first, documents.ownedDocument(owner, first.documentId))
        }
    }

    @Test fun rejectsInvalidNamesForeignGroupsAndMixedOwnershipAtomically() = runBlocking {
        fixture { database, _, owner, other, first, second, foreign ->
            val groups = DocumentGroupRepository(database)
            val id = groups.createGroup(owner, "Owner", listOf(first.documentId))
            for (name in listOf("", " \n\u00a0\u0085", "a".repeat(81), "📚".repeat(41))) {
                reject { groups.createGroup(owner, name, emptyList()) }
                reject { groups.renameGroup(owner, id, name) }
            }
            val atLimit = groups.createGroup(owner, "📚".repeat(40), emptyList())
            assertEquals(80, groups.observeGroups(owner).first().single { it.group.groupId == atLimit }.group.name.length)
            reject { groups.createGroup(owner, "Mixed", listOf(first.documentId, foreign.documentId)) }
            reject { groups.createGroup(Long.MAX_VALUE, "Missing", emptyList()) }
            reject { groups.renameGroup(other, id, "Stolen") }
            reject { groups.addDocuments(other, id, listOf(foreign.documentId)) }
            reject { groups.removeDocuments(other, id, listOf(first.documentId)) }
            reject { groups.deleteGroup(other, id) }
            reject { groups.addDocuments(owner, id, listOf(second.documentId, foreign.documentId)) }
            reject { groups.removeDocuments(owner, id, listOf(first.documentId, foreign.documentId)) }
            reject { groups.addDocuments(owner, id, listOf(Long.MAX_VALUE)) }
            val saved = groups.observeGroups(owner).first().single { it.group.groupId == id }
            assertEquals("Owner", saved.group.name)
            assertEquals(listOf(first.documentId), saved.documents.map { it.documentId })
            assertEquals(2, groups.observeGroups(owner).first().size)
            assertTrue(groups.observeGroups(other).first().isEmpty())
        }
    }

    @Test fun filtersMalformedCrossAccountLinksFromObservedGroups() = runBlocking {
        fixture { database, _, owner, other, first, _, foreign ->
            val groups = DocumentGroupRepository(database)
            val ownerGroup = groups.createGroup(owner, "Owner", listOf(first.documentId))
            val foreignGroup = groups.createGroup(other, "Other", listOf(foreign.documentId))
            database.documentGroupDao().insertDocuments(listOf(
                DocumentGroupDocumentEntity(ownerGroup, foreign.documentId),
                DocumentGroupDocumentEntity(foreignGroup, first.documentId)
            ))
            val owned = groups.observeGroups(owner).first().single()
            assertEquals(ownerGroup, owned.group.groupId)
            assertEquals(listOf(first.documentId), owned.documents.map { it.documentId })
            val others = groups.observeGroups(other).first().single()
            assertEquals(foreignGroup, others.group.groupId)
            assertEquals(listOf(foreign.documentId), others.documents.map { it.documentId })
        }
    }

    @Test fun deletingGroupsOnlyUnlinksWhileDocumentAndAccountDeletionCascadeMemberships() = runBlocking {
        fixture { database, documents, owner, other, first, second, foreign ->
            val groups = DocumentGroupRepository(database)
            val firstGroup = groups.createGroup(owner, "First", listOf(first.documentId, second.documentId))
            val secondGroup = groups.createGroup(owner, "Second", listOf(first.documentId))
            val foreignGroup = groups.createGroup(other, "Foreign", listOf(foreign.documentId))
            groups.deleteGroup(owner, firstGroup)
            assertEquals(first, documents.ownedDocument(owner, first.documentId))
            assertEquals(second, documents.ownedDocument(owner, second.documentId))
            assertTrue(File(first.filePath).exists())
            assertEquals(listOf(secondGroup), groups.observeGroups(owner).first().map { it.group.groupId })
            documents.deleteDocument(first)
            assertTrue(groups.observeGroups(owner).first().single().documents.isEmpty())
            database.userDao().deleteUser(requireNotNull(database.userDao().findUserById(owner)))
            assertTrue(groups.observeGroups(owner).first().isEmpty())
            assertEquals(foreignGroup, groups.observeGroups(other).first().single().group.groupId)
            database.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToNext()) }
        }
    }

    @Test fun groupEditsDoNotChangeAnExistingConversationDocumentSnapshot() = runBlocking {
        fixture { database, documents, owner, _, first, second, _ ->
            val groups = DocumentGroupRepository(database)
            val group = groups.createGroup(owner, "Study", listOf(first.documentId))
            val snapshot = groups.observeGroups(owner).first().single().documents.map { it.documentId }
            val conversation = documents.createQaConversation(owner, "Group chat")
            documents.updateQaScope(owner, conversation, false, snapshot)
            val before = documents.qaContext(owner, conversation)
            groups.addDocuments(owner, group, listOf(second.documentId))
            groups.removeDocuments(owner, group, listOf(first.documentId))
            groups.renameGroup(owner, group, "Changed")
            groups.deleteGroup(owner, group)
            val after = documents.qaContext(owner, conversation)
            assertEquals(before.conversation.scopeRevision, after.conversation.scopeRevision)
            assertEquals(listOf(first.documentId), after.documents.map { it.documentId })
            assertFalse(after.conversation.allDocuments)
        }
    }

    private suspend fun fixture(
        block: suspend (DocMindDatabase, DocMindRepository, Long, Long, DocumentEntity, DocumentEntity, DocumentEntity) -> Unit
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java)
            .addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
        val files = mutableListOf<File>()
        try {
            val repository = DocMindRepository(database)
            suspend fun user(name: String) = repository.insertUser(UserEntity(
                fullName = name, email = "$name@test.com", passwordHash = "x", createdAt = "now"
            ))
            val owner = user("owner")
            val other = user("other")
            suspend fun document(userId: Long, name: String): DocumentEntity {
                val file = File(context.cacheDir, "group-${UUID.randomUUID()}-$name").apply { writeText("Evidence") }
                files += file
                val entity = DocumentEntity(
                    userId = userId, fileName = name, filePath = file.absolutePath, fileType = "text/plain",
                    fileSize = file.length(), processingStatus = "INDEXED", uploadDate = 1
                )
                return entity.copy(documentId = repository.insertDocument(entity))
            }
            block(database, repository, owner, other, document(owner, "first.txt"), document(owner, "second.txt"), document(other, "foreign.txt"))
        } finally {
            database.close()
            files.forEach { it.delete() }
        }
    }

    private suspend fun reject(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected group operation to be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }
}
