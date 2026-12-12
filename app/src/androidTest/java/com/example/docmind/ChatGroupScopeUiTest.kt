package com.example.docmind

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.DocumentGroupEntity
import com.example.docmind.model.local.relation.DocumentGroupWithDocuments
import com.example.docmind.view.screens.ConversationScopeDialog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ChatGroupScopeUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun multipleGroupsUnionWithManualSelectionAndIndividualRemovalWithoutDuplicates() {
        val documents = (1L..4L).map { document(it) }
        var applied: Pair<Boolean, List<Long>>? = null
        compose.setContent {
            MaterialTheme {
                ConversationScopeDialog(1, false, listOf(4), documents, false, null, {},
                    { all, ids -> applied = all to ids },
                    groups = listOf(group(1, documents.take(2)), group(2, documents.subList(1, 3))))
            }
        }
        reveal("chat_scope_add_group_1").performClick()
        reveal("chat_scope_add_group_1").assertIsEnabled().assertIsOn()
        reveal("chat_scope_add_group_2").assert(partiallySelected()).performClick()
        reveal("chat_scope_document_2").assertIsOn().performClick().assertIsOff()
        reveal("chat_scope_add_group_1").assert(partiallySelected())
        reveal("chat_scope_add_group_2").assert(partiallySelected())
        compose.onNodeWithTag("chat_scope_apply").performClick()
        compose.runOnIdle {
            assertEquals(false, applied!!.first)
            assertEquals(setOf(1L, 3L, 4L), applied!!.second.toSet())
            assertEquals(3, applied!!.second.size)
        }
    }

    @Test fun groupCandidatesUseCurrentIndexedOwnedDocumentsAndEmptyGroupsAreDisabled() {
        val indexed = document(1)
        val pending = document(2, "READY")
        val foreign = document(3).copy(userId = 9)
        val missing = document(7)
        var applied: List<Long>? = null
        val groups = listOf(
            group(1, listOf(indexed, pending.copy(processingStatus = "INDEXED"), foreign, missing)),
            group(2, listOf(pending.copy(processingStatus = "INDEXED"))),
            group(3, emptyList())
        )
        compose.setContent {
            MaterialTheme {
                ConversationScopeDialog(1, false, listOf(2, 7), listOf(indexed, pending), false, null, {},
                    { _, ids -> applied = ids }, groups)
            }
        }
        reveal("chat_scope_add_group_1").performClick()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(context.getString(R.string.chat_groups_scope_ready, 1, 3)).assertExists()
        reveal("chat_scope_add_group_2").assertIsNotEnabled()
        reveal("chat_scope_add_group_3").assertIsNotEnabled()
        compose.onNodeWithTag("chat_scope_apply").performClick()
        compose.runOnIdle { assertEquals(listOf(1L), applied) }
        compose.onNodeWithTag("chat_scope_document_2").assertDoesNotExist()
        compose.onNodeWithTag("chat_scope_document_3").assertDoesNotExist()
    }

    @Test fun allModeHidesGroupControlsAndAppliesNoManualIds() {
        val documents = listOf(document(1))
        var applied: Pair<Boolean, List<Long>>? = null
        compose.setContent {
            MaterialTheme {
                ConversationScopeDialog(1, true, listOf(1), documents, false, null, {},
                    { all, ids -> applied = all to ids }, listOf(group(1, documents)))
            }
        }
        compose.onNodeWithTag("chat_scope_add_group_1").assertDoesNotExist()
        compose.onNodeWithTag("chat_scope_apply").performClick()
        compose.runOnIdle { assertEquals(true to emptyList<Long>(), applied) }
        reveal("chat_scope_manual").performClick()
        reveal("chat_scope_add_group_1").assertIsEnabled().assertIsOff()
        compose.onNodeWithTag("chat_scope_apply").assertIsNotEnabled()
        reveal("chat_scope_document_1").assertIsOff()
        reveal("chat_scope_add_group_1").performClick().assertIsOn()
        reveal("chat_scope_all").performClick()
        reveal("chat_scope_manual").performClick()
        reveal("chat_scope_add_group_1").assertIsOn()
        reveal("chat_scope_all").performClick()
        compose.onNodeWithTag("chat_scope_apply").performClick()
        compose.runOnIdle { assertEquals(true to emptyList<Long>(), applied) }
    }

    @Test fun groupDeselectUpdatesOverlapsAndClearAllRemovesManualSelection() {
        val documents = (1L..4L).map { document(it) }
        var applied: List<Long>? = null
        compose.setContent {
            MaterialTheme {
                ConversationScopeDialog(1, false, listOf(4), documents, false, null, {},
                    { _, ids -> applied = ids },
                    listOf(group(1, documents.take(2)), group(2, documents.subList(1, 3))))
            }
        }
        reveal("chat_scope_document_4").assertIsOn()
        reveal("chat_scope_add_group_1").assertIsOff().performClick().assertIsOn()
        reveal("chat_scope_add_group_2").assert(partiallySelected()).performClick().assertIsOn()
        reveal("chat_scope_add_group_1").performClick().assertIsOff()
        reveal("chat_scope_add_group_2").assert(partiallySelected())
        reveal("chat_scope_document_2").assertIsOff()
        reveal("chat_scope_document_3").assertIsOn()
        reveal("chat_scope_document_4").assertIsOn()
        compose.onNodeWithTag("chat_scope_apply").performClick()
        compose.runOnIdle { assertEquals(setOf(3L, 4L), applied!!.toSet()) }
        reveal("chat_scope_add_group_2").performClick().assertIsOn()
        reveal("chat_scope_clear").assertIsEnabled().performClick()
        reveal("chat_scope_clear").assertIsNotEnabled()
        compose.onNodeWithTag("chat_scope_apply").assertIsNotEnabled()
        reveal("chat_scope_add_group_1").assertIsOff()
        reveal("chat_scope_add_group_2").assertIsOff()
        reveal("chat_scope_document_4").assertIsOff()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        reveal("chat_scope_selected_count")
            .assertTextEquals(context.getString(R.string.chat_groups_scope_selected, 0))
    }

    @Test fun savingDisablesGroupClearModesApplyAndCancelWithoutChangingTheDraft() {
        val documents = listOf(document(1))
        val saving = mutableStateOf(false)
        var dismissals = 0
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.setContent {
            MaterialTheme {
                ConversationScopeDialog(1, false, listOf(1), documents, saving.value, null,
                    { dismissals++ }, { _, _ -> error("Must not apply during this test") },
                    listOf(group(1, documents)))
            }
        }
        reveal("chat_scope_add_group_1").assertIsOn().assertIsEnabled()
        compose.runOnIdle { saving.value = true }
        reveal("chat_scope_add_group_1").assertIsOn().assertIsNotEnabled()
        reveal("chat_scope_clear").assertIsNotEnabled()
        reveal("chat_scope_manual").assertIsNotEnabled()
        reveal("chat_scope_all").assertIsNotEnabled()
        compose.onNodeWithTag("chat_scope_apply").assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.settings_cancel)).assertIsNotEnabled()
        compose.runOnIdle { saving.value = false }
        reveal("chat_scope_document_1").assertIsOn()
        compose.onNodeWithText(context.getString(R.string.settings_cancel)).performClick()
        compose.runOnIdle { assertEquals(1, dismissals) }
    }

    @Test fun groupMembershipChangesNeverChangeAppliedOrInProgressManualSnapshot() {
        val first = document(1)
        val second = document(2)
        val groups = mutableStateOf(listOf(group(1, listOf(first))))
        val snapshots = mutableListOf<List<Long>>()
        compose.setContent {
            MaterialTheme {
                ConversationScopeDialog(1, false, emptyList(), listOf(first, second), false, null, {},
                    { _, ids -> snapshots += ids }, groups.value)
            }
        }
        reveal("chat_scope_add_group_1").performClick()
        compose.onNodeWithTag("chat_scope_apply").performClick()
        compose.runOnIdle { groups.value = listOf(group(1, listOf(second))) }
        compose.onNodeWithTag("chat_scope_apply").performClick()
        compose.runOnIdle {
            assertEquals(listOf(listOf(1L), listOf(1L)), snapshots)
            groups.value = emptyList()
        }
        reveal("chat_scope_document_1").assertIsOn()
        reveal("chat_scope_document_2").assertIsOff()
    }

    @Test fun longGroupsRemainScrollableWithLargeFontAndApplyAccessible() {
        val documents = (1L..12L).map { document(it) }
        var applied: List<Long>? = null
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.8f)) {
                MaterialTheme {
                    ConversationScopeDialog(1, false, emptyList(), documents, false, null, {},
                        { _, ids -> applied = ids },
                        documents.map { group(it.documentId, listOf(it), "Long document group ${it.documentId} for study and revision") })
                }
            }
        }
        reveal("chat_scope_add_group_12").assertIsDisplayed().performClick()
        compose.onNodeWithTag("chat_scope_apply").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(12L), applied) }
    }

    private fun partiallySelected() = SemanticsMatcher.expectValue(
        SemanticsProperties.ToggleableState, ToggleableState.Indeterminate)

    private fun reveal(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("chat_scope_list").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag)
    }

    private fun document(id: Long, status: String = "INDEXED") = DocumentEntity(
        documentId = id, userId = 1, fileName = "Document $id.md", filePath = "/unused/$id.md",
        fileType = "text/markdown", fileSize = 1, processingStatus = status, uploadDate = 1)

    private fun group(id: Long, documents: List<DocumentEntity>, name: String = "Group $id") =
        DocumentGroupWithDocuments(DocumentGroupEntity(id, 1, name, 1, 1), documents)
}
