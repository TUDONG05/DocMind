package com.example.docmind

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.DocumentGroupEntity
import com.example.docmind.model.local.relation.DocumentGroupWithDocuments
import com.example.docmind.view.screens.DocumentLibraryScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DocumentGroupsUiTest {
    @get:Rule val compose = createComposeRule()

    private val first = document(1, "Giải tích.md")
    private val second = document(2, "Đại số.md")
    private val sampleGroup = DocumentGroupWithDocuments(
        DocumentGroupEntity(groupId = 7, userId = 1, name = "Toán học", createdAt = 1, updatedAt = 1),
        listOf(first)
    )

    @Test fun createEmptyGroupValidatesNameAndKeepsServerErrorRecoverable() {
        val error = mutableStateOf<String?>(null)
        val created = mutableListOf<Pair<String, List<Long>>>()
        compose.setContent {
            Content(error = error.value, clearError = { error.value = null },
                create = { name, ids, done ->
                    created += name to ids
                    if (created.size == 1) error.value = "Tên nhóm đã tồn tại" else done()
                })
        }
        compose.onNodeWithTag("group_tab_1").performClick()
        compose.onNodeWithTag("group_create").performClick()
        compose.onNodeWithTag("group_name_save").assertIsNotEnabled()
        compose.onNodeWithTag("group_name").performTextInput(" ".repeat(3))
        compose.onNodeWithTag("group_name_save").assertIsNotEnabled()
        compose.onNodeWithTag("group_name").performTextReplacement("a".repeat(81))
        compose.onNodeWithTag("group_name_save").assertIsNotEnabled()
        compose.onNodeWithTag("group_name").performTextReplacement("  Toán học  ")
        compose.onNodeWithTag("group_name_save").performClick()
        compose.onNodeWithTag("group_error").assertIsDisplayed()
        compose.onNodeWithTag("group_name").performTextReplacement("Vật lý")
        compose.onNodeWithTag("group_name_save").performClick()
        compose.onNodeWithTag("group_name").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf("Toán học" to emptyList<Long>(), "Vật lý" to emptyList<Long>()), created)
        }
    }

    @Test fun longPressAndExplicitSelectionAddDistinctDocumentsToExistingGroup() {
        val added = mutableListOf<Pair<Long, List<Long>>>()
        compose.setContent {
            Content(groups = listOf(sampleGroup),
                add = { id, ids, done -> added += id to ids; done() })
        }
        compose.onNodeWithTag("group_document_1").performTouchInput { longClick(Offset(12f, 12f)) }
        compose.onNodeWithTag("group_assign").assertIsEnabled()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithTag("group_document_2").performClick()
        compose.onNodeWithTag("group_assign").performClick()
        compose.onNodeWithTag("group_assign_7").performClick()
        compose.onNodeWithTag("group_assign").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(7L to listOf(1L, 2L)), added) }
        compose.onNodeWithTag("group_start_selection").performClick()
        compose.onNodeWithTag("group_assign").assertIsNotEnabled()
    }

    @Test fun selectedDocumentsCanCreateNewGroupAndDeletedDocumentsArePruned() {
        val documents = mutableStateOf(listOf(first, second))
        var created: Pair<String, List<Long>>? = null
        compose.setContent {
            Content(documents = documents.value, groups = listOf(sampleGroup),
                create = { name, ids, done -> created = name to ids; done() })
        }
        compose.onNodeWithTag("group_start_selection").performClick()
        compose.onNodeWithTag("group_document_1").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        compose.onNodeWithTag("group_document_2").performClick()
        compose.runOnIdle { documents.value = listOf(second) }
        compose.onNodeWithTag("group_assign").performClick()
        compose.onNodeWithTag("group_assign_new").performClick()
        compose.onNodeWithTag("group_name").performTextInput("Ôn tập")
        compose.onNodeWithTag("group_name_save").performClick()
        compose.runOnIdle { assertEquals("Ôn tập" to listOf(2L), created) }
    }

    @Test fun renameAndDeleteNeedConfirmationAndDeletionDoesNotDeleteDocuments() {
        val renamed = mutableListOf<Pair<Long, String>>()
        val deletedGroups = mutableListOf<Long>()
        val deletedDocuments = mutableListOf<Long>()
        compose.setContent {
            Content(groups = listOf(sampleGroup),
                rename = { id, name, done -> renamed += id to name; done() },
                delete = { id, done -> deletedGroups += id; done() },
                deleteDocument = { deletedDocuments += it.documentId })
        }
        compose.onNodeWithTag("group_tab_1").performClick()
        compose.onNodeWithTag("group_open_7").performClick()
        compose.onNodeWithTag("group_rename").performClick()
        compose.onNodeWithTag("group_name").performTextReplacement("Toán nâng cao")
        compose.onNodeWithTag("group_name_save").performClick()
        compose.onNodeWithTag("group_delete").performClick()
        compose.onNodeWithTag("group_dialog_cancel").performClick()
        compose.runOnIdle { assertTrue(deletedGroups.isEmpty()) }
        compose.onNodeWithTag("group_delete").performClick()
        compose.onNodeWithTag("group_confirm").performClick()
        compose.onNodeWithTag("group_detail").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(7L to "Toán nâng cao"), renamed)
            assertEquals(listOf(7L), deletedGroups)
            assertTrue(deletedDocuments.isEmpty())
        }
    }

    @Test fun addAndRemoveMembershipOnlyAndSavingDialogCanBeCancelled() {
        val saving = mutableStateOf(false)
        var added: List<Long> = emptyList()
        var removed: List<Long> = emptyList()
        compose.setContent {
            Content(groups = listOf(sampleGroup), saving = saving.value,
                add = { _, ids, _ -> added = ids; saving.value = true },
                remove = { _, ids, done -> removed = ids; done() })
        }
        compose.onNodeWithTag("group_tab_1").performClick()
        compose.onNodeWithTag("group_open_7").performClick()
        compose.onNodeWithTag("group_add_members").performClick()
        compose.onNodeWithTag("group_picker_1").assertDoesNotExist()
        compose.onNodeWithTag("group_picker_2").performClick()
        compose.onNodeWithTag("group_picker_add").performClick()
        compose.onNodeWithTag("group_picker_add").assertIsNotEnabled()
        compose.onNodeWithTag("group_dialog_cancel").performClick()
        compose.onNodeWithTag("group_picker_add").assertDoesNotExist()
        compose.runOnIdle { saving.value = false; assertEquals(listOf(2L), added) }
        compose.onNodeWithTag("group_remove_1").performScrollTo().performClick()
        compose.onNodeWithTag("group_confirm").performClick()
        compose.runOnIdle { assertEquals(listOf(1L), removed) }
    }

    @Composable
    private fun Content(
        documents: List<DocumentEntity> = listOf(first, second),
        groups: List<DocumentGroupWithDocuments> = emptyList(),
        saving: Boolean = false, error: String? = null, clearError: () -> Unit = {},
        create: (String, List<Long>, () -> Unit) -> Unit = { _, _, _ -> },
        rename: (Long, String, () -> Unit) -> Unit = { _, _, _ -> },
        add: (Long, List<Long>, () -> Unit) -> Unit = { _, _, _ -> },
        remove: (Long, List<Long>, () -> Unit) -> Unit = { _, _, _ -> },
        delete: (Long, () -> Unit) -> Unit = { _, _ -> },
        deleteDocument: (DocumentEntity) -> Unit = {}
    ) {
        MaterialTheme {
            DocumentLibraryScreen(documents, emptyMap(), {}, {}, deleteDocument,
                groups = groups, groupSaving = saving, groupError = error,
                onClearGroupError = clearError, onCreateGroup = create, onRenameGroup = rename,
                onAddGroupDocuments = add, onRemoveGroupDocuments = remove, onDeleteGroup = delete)
        }
    }

    private fun document(id: Long, name: String) = DocumentEntity(
        documentId = id, userId = 1, fileName = name, filePath = "/unused-$id.md",
        fileType = "text/markdown", fileSize = 123, processingStatus = "INDEXED", uploadDate = 1
    )
}
