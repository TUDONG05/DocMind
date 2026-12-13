package com.example.docmind.view.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.example.docmind.R
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.relation.DocumentGroupWithDocuments

@Composable
fun ConversationScopeDialog(
    conversationId: Long,
    allDocuments: Boolean,
    selectedIds: List<Long>,
    documents: List<DocumentEntity>,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onApply: (Boolean, List<Long>) -> Unit,
    groups: List<DocumentGroupWithDocuments> = emptyList()
) {
    var all by rememberSaveable(conversationId) { mutableStateOf(allDocuments) }
    var selected by rememberSaveable(conversationId) {
        mutableStateOf(if (allDocuments) emptyList() else selectedIds.distinct())
    }
    val ready = documents.filter { it.processingStatus == "INDEXED" }.distinctBy { it.documentId }
    val readyById = ready.associateBy { it.documentId }
    val effectiveIds = selected.filter { it in readyById }.distinct()
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.qa_scope_title)) },
        text = {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 400.dp).testTag("chat_scope_list"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Column(Modifier.selectableGroup()) {
                        Row(Modifier.fillMaxWidth().testTag("chat_scope_all")
                            .selectable(selected = all, enabled = !saving, role = Role.RadioButton, onClick = { all = true })
                            .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = all, onClick = null, enabled = !saving)
                            Text(stringResource(R.string.qa_scope_all_option), Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth().testTag("chat_scope_manual")
                            .selectable(selected = !all, enabled = !saving, role = Role.RadioButton, onClick = { all = false })
                            .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = !all, onClick = null, enabled = !saving)
                            Text(stringResource(R.string.qa_scope_custom_option), Modifier.weight(1f))
                        }
                    }
                }
                item { Text(stringResource(R.string.qa_scope_hint), style = MaterialTheme.typography.bodySmall) }
                if (!all) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.chat_groups_scope_selected, effectiveIds.size),
                                Modifier.weight(1f).testTag("chat_scope_selected_count"),
                                style = MaterialTheme.typography.titleSmall)
                            TextButton(onClick = { selected = emptyList() },
                                enabled = !saving && effectiveIds.isNotEmpty(),
                                modifier = Modifier.testTag("chat_scope_clear")) {
                                Text(stringResource(R.string.chat_groups_scope_clear))
                            }
                        }
                    }
                    if (groups.isNotEmpty()) {
                        item {
                            Text(stringResource(R.string.chat_groups_scope_title), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.chat_groups_scope_hint), style = MaterialTheme.typography.bodySmall)
                        }
                        items(groups.distinctBy { it.group.groupId }, key = { "group-${it.group.groupId}" }) { group ->
                            val members = group.documents.filter { it.userId == group.group.userId }
                                .distinctBy { it.documentId }
                            val eligibleIds = members.mapNotNull { member ->
                                readyById[member.documentId]?.takeIf { it.userId == group.group.userId }?.documentId
                            }
                            val selectedCount = eligibleIds.count { it in selected }
                            val groupState = when {
                                selectedCount == 0 -> ToggleableState.Off
                                selectedCount == eligibleIds.size -> ToggleableState.On
                                else -> ToggleableState.Indeterminate
                            }
                            val enabled = !saving && eligibleIds.isNotEmpty()
                            Row(Modifier.fillMaxWidth().testTag("chat_scope_add_group_${group.group.groupId}")
                                .triStateToggleable(state = groupState, enabled = enabled, role = Role.Checkbox, onClick = {
                                    selected = if (groupState == ToggleableState.On) selected - eligibleIds.toSet()
                                        else (selected + eligibleIds).distinct()
                                }).heightIn(min = 56.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                TriStateCheckbox(state = groupState, onClick = null, enabled = enabled)
                                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                    Text(group.group.name, style = MaterialTheme.typography.titleSmall)
                                    Text(stringResource(R.string.chat_groups_scope_ready, eligibleIds.size, members.size),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    item { Text(stringResource(R.string.chat_groups_scope_individual), style = MaterialTheme.typography.titleSmall) }
                    if (ready.isEmpty()) item { Text(stringResource(R.string.qa_scope_no_ready)) }
                    items(ready, key = { "document-${it.documentId}" }) { document ->
                        val checked = document.documentId in selected
                        Row(Modifier.fillMaxWidth().testTag("chat_scope_document_${document.documentId}")
                            .toggleable(value = checked, enabled = !saving, role = Role.Checkbox, onValueChange = { value ->
                                selected = if (value) (selected + document.documentId).distinct() else selected - document.documentId
                            }).heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, onCheckedChange = null, enabled = !saving)
                            Text(document.fileName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                item { Text(stringResource(R.string.qa_scope_history_hint), style = MaterialTheme.typography.bodySmall) }
                error?.let { message ->
                    item { Text(message, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && (all || effectiveIds.isNotEmpty()),
                modifier = Modifier.testTag("chat_scope_apply"),
                onClick = { onApply(all, if (all) emptyList() else effectiveIds) }) {
                Text(stringResource(if (saving) R.string.qa_scope_saving else R.string.qa_scope_save))
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) {
                Text(stringResource(R.string.settings_cancel))
            }
        }
    )
}
