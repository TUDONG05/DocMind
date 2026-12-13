package com.example.docmind.view.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.docmind.R
import com.example.docmind.model.local.relation.DocumentGroupWithDocuments

@Composable
internal fun GroupInlineError(message: String, onDismiss: (() -> Unit)? = null) {
    Surface(color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(8.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(message, color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp).testTag("group_error"))
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.group_dismiss_error))
                }
            }
        }
    }
}

@Composable
internal fun DocumentGroupsList(
    groups: List<DocumentGroupWithDocuments>,
    enabled: Boolean,
    onCreate: () -> Unit,
    onOpen: (Long) -> Unit
) {
    LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize().testTag("group_list")) {
        item {
            Button(onClick = onCreate, enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("group_create")) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.group_create))
            }
        }
        item {
            Text(stringResource(R.string.group_add_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (groups.isEmpty()) {
            item {
                Column(Modifier.padding(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Folder, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                    Text(stringResource(R.string.group_empty), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.group_empty_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        items(groups, key = { it.group.groupId }) { group ->
            OutlinedCard(onClick = { onOpen(group.group.groupId) },
                modifier = Modifier.fillMaxWidth().testTag("group_open_${group.group.groupId}")) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(group.group.name, style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(stringResource(R.string.group_document_count, group.documents.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DocumentGroupDetail(
    group: DocumentGroupWithDocuments,
    enabled: Boolean,
    onBack: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (Long) -> Unit
) {
    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize().testTag("group_detail")) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.group_back)) }
                Text(group.group.name, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.group_document_count, group.documents.size),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRename, enabled = enabled,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("group_rename")) {
                        Text(stringResource(R.string.group_rename))
                    }
                    TextButton(onClick = onDelete, enabled = enabled,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("group_delete")) {
                        Text(stringResource(R.string.group_delete))
                    }
                }
                Button(onClick = onAdd, enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("group_add_members")) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.group_add_documents))
                }
            }
        }
        if (group.documents.isEmpty()) {
            item {
                Text(stringResource(R.string.group_members_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp))
            }
        }
        items(group.documents, key = { it.documentId }) { document ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(document.fileName, modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge)
                    IconButton(onClick = { onRemove(document.documentId) }, enabled = enabled,
                        modifier = Modifier.size(48.dp).testTag("group_remove_${document.documentId}")) {
                        Icon(Icons.Default.RemoveCircleOutline,
                            contentDescription = stringResource(R.string.group_remove_document, document.fileName),
                            tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
