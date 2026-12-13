package com.example.docmind.view.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.docmind.R
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.relation.DocumentGroupWithDocuments

@Composable
internal fun GroupNameDialog(
    initialName: String, @StringRes title: Int, saving: Boolean, error: String?, revision: Int,
    onDismiss: () -> Unit, onSave: (String) -> Unit
) {
    var name by rememberSaveable(revision) { mutableStateOf(initialName) }
    var edited by rememberSaveable(revision) { mutableStateOf(false) }
    val valid = name.trim().length in 1..80
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it; edited = true },
                    enabled = !saving, singleLine = true, isError = edited && !valid,
                    label = { Text(stringResource(R.string.group_name)) },
                    supportingText = { Text(stringResource(
                        if (edited && !valid) R.string.group_name_error else R.string.group_name_hint)) },
                    modifier = Modifier.fillMaxWidth().testTag("group_name"))
                if (error != null) GroupInlineError(error)
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name.trim()) }, enabled = valid && !saving,
                modifier = Modifier.testTag("group_name_save")) { Text(stringResource(R.string.group_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("group_dialog_cancel")) {
                Text(stringResource(R.string.group_cancel))
            }
        })
}

@Composable
internal fun GroupAssignmentDialog(
    groups: List<DocumentGroupWithDocuments>, saving: Boolean, error: String?,
    onDismiss: () -> Unit, onNew: () -> Unit, onSelect: (Long) -> Unit
) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_choose)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (error != null) GroupInlineError(error)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (groups.isEmpty()) {
                        item { Text(stringResource(R.string.group_no_groups_hint)) }
                    }
                    items(groups, key = { it.group.groupId }) { group ->
                        OutlinedButton(onClick = { onSelect(group.group.groupId) }, enabled = !saving,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .testTag("group_assign_${group.group.groupId}")) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(group.group.name)
                                Text(stringResource(R.string.group_document_count, group.documents.size),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = onNew, enabled = !saving, modifier = Modifier.testTag("group_assign_new")) {
                Text(stringResource(R.string.group_create_with_selected))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("group_dialog_cancel")) {
                Text(stringResource(R.string.group_cancel))
            }
        })
}

@Composable
internal fun GroupDocumentPicker(
    documents: List<DocumentEntity>, allDocumentsEmpty: Boolean, saving: Boolean, error: String?,
    revision: Int, onDismiss: () -> Unit, onAdd: (List<Long>) -> Unit
) {
    var selectedIds by rememberSaveable(revision) { mutableStateOf(listOf<Long>()) }
    val selected = selectedIds.intersect(documents.map { it.documentId }.toSet()).sorted()
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.group_add_documents)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.group_selected_count, selected.size),
                    style = MaterialTheme.typography.labelLarge)
                if (error != null) GroupInlineError(error)
                if (documents.isEmpty()) {
                    Text(stringResource(if (allDocumentsEmpty) R.string.group_no_documents
                        else R.string.group_no_available_documents))
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        items(documents, key = { it.documentId }) { document ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .testTag("group_picker_${document.documentId}")
                                .toggleable(value = document.documentId in selected, enabled = !saving,
                                    role = Role.Checkbox, onValueChange = { checked ->
                                        selectedIds = if (checked) selected + document.documentId
                                            else selected - document.documentId
                                    }).padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = document.documentId in selected, onCheckedChange = null,
                                    enabled = !saving)
                                Spacer(Modifier.width(8.dp))
                                Text(document.fileName, Modifier.weight(1f))
                            }
                        }
                    }
                }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = { onAdd(selected) }, enabled = selected.isNotEmpty() && !saving,
                modifier = Modifier.testTag("group_picker_add")) {
                Text(stringResource(R.string.group_add_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("group_dialog_cancel")) {
                Text(stringResource(R.string.group_cancel))
            }
        })
}

@Composable
internal fun GroupConfirmationDialog(
    title: String, message: String, @StringRes confirmLabel: Int, saving: Boolean, error: String?,
    onDismiss: () -> Unit, onConfirm: () -> Unit
) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message)
                if (error != null) GroupInlineError(error)
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !saving,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError),
                modifier = Modifier.testTag("group_confirm")) { Text(stringResource(confirmLabel)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("group_dialog_cancel")) {
                Text(stringResource(R.string.group_cancel))
            }
        })
}
