package com.example.docmind.view.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.docmind.R
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.relation.DocumentGroupWithDocuments
import com.example.docmind.model.qa.DocumentIndexProgress
import com.example.docmind.viewmodel.DocumentSummaryUiState

@Composable
fun DocumentLibraryScreen(
    documents: List<DocumentEntity>,
    indexProgress: Map<Long, DocumentIndexProgress>,
    onIndexDocument: (DocumentEntity) -> Unit,
    onUploadDocumentUri: (Uri) -> Unit,
    onDeleteDocument: (DocumentEntity) -> Unit,
    summaryState: DocumentSummaryUiState = DocumentSummaryUiState(),
    onSummarizeDocument: (DocumentEntity) -> Unit = {},
    onRegenerateSummary: () -> Unit = {},
    onDismissSummary: () -> Unit = {},
    onQuizDocument: (DocumentEntity) -> Unit = {},
    groups: List<DocumentGroupWithDocuments> = emptyList(),
    groupSaving: Boolean = false,
    groupError: String? = null,
    onClearGroupError: () -> Unit = {},
    onCreateGroup: (String, List<Long>, () -> Unit) -> Unit = { _, _, _ -> },
    onRenameGroup: (Long, String, () -> Unit) -> Unit = { _, _, _ -> },
    onAddGroupDocuments: (Long, List<Long>, () -> Unit) -> Unit = { _, _, _ -> },
    onRemoveGroupDocuments: (Long, List<Long>, () -> Unit) -> Unit = { _, _, _ -> },
    onDeleteGroup: (Long, () -> Unit) -> Unit = { _, _ -> }
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var activeGroupId by rememberSaveable { mutableStateOf<Long?>(null) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var dialogRevision by rememberSaveable { mutableIntStateOf(0) }
    var removedDocumentId by rememberSaveable { mutableStateOf<Long?>(null) }
    val activeGroup = groups.firstOrNull { it.group.groupId == activeGroupId }
    val ownedDocumentIds = documents.map { it.documentId }.toSet()
    val selected = selectedIds.filter { it in ownedDocumentIds }.distinct()

    fun closeDialog() {
        dialogRevision++
        dialog = null
        onClearGroupError()
    }
    fun openDialog(value: String) {
        dialogRevision++
        dialog = value
        onClearGroupError()
    }
    fun clearSelection() {
        selectedIds = emptyList()
        selectionMode = false
    }
    fun successFor(revision: Int, clear: Boolean = false): () -> Unit = {
        if (dialogRevision == revision) {
            closeDialog()
            if (clear) clearSelection()
        }
    }

    LaunchedEffect(ownedDocumentIds) {
        selectedIds = selectedIds.filter { it in ownedDocumentIds }.distinct()
        if (selectedIds.isEmpty() && dialog in listOf("assign", "createSelected")) closeDialog()
    }
    LaunchedEffect(activeGroup?.documents?.map { it.documentId }, removedDocumentId) {
        if (dialog == "remove" && activeGroup?.documents?.none { it.documentId == removedDocumentId } != false) {
            closeDialog()
        }
    }
    LaunchedEffect(groups.map { it.group.groupId }) {
        if (activeGroupId != null && activeGroup == null) {
            activeGroupId = null
            if (dialog in listOf("rename", "delete", "members", "remove")) closeDialog()
        }
    }
    BackHandler(enabled = dialog == null && (selectionMode || activeGroupId != null)) {
        if (selectionMode) clearSelection() else activeGroupId = null
    }

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            listOf(R.string.group_all_documents, R.string.group_groups).forEachIndexed { index, label ->
                Tab(selected = selectedTab == index, onClick = {
                    selectedTab = index
                    clearSelection()
                    activeGroupId = null
                    onClearGroupError()
                }, modifier = Modifier.testTag("group_tab_$index"),
                    text = { Text(stringResource(label)) })
            }
        }
        if (dialog == null && groupError != null) {
            GroupInlineError(groupError, onClearGroupError)
        }
        if (groupSaving) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.group_saving), style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        if (selectedTab == 0) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                if (selectionMode) {
                    Text(stringResource(R.string.group_selected_count, selected.size),
                        style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { openDialog("assign") },
                            enabled = selected.isNotEmpty() && !groupSaving,
                            modifier = Modifier.weight(1f).testTag("group_assign")) {
                            Text(stringResource(R.string.group_add_to))
                        }
                        TextButton(onClick = { clearSelection() }) {
                            Text(stringResource(R.string.group_clear_selection))
                        }
                    }
                } else {
                    TextButton(onClick = { selectionMode = true }, enabled = documents.isNotEmpty() && !groupSaving,
                        modifier = Modifier.testTag("group_start_selection")) {
                        Text(stringResource(R.string.group_select_document))
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                DocumentsScreen(documents = documents, indexProgress = indexProgress,
                    onIndexDocument = onIndexDocument, onUploadDocumentUri = onUploadDocumentUri,
                    onDeleteDocument = onDeleteDocument, summaryState = summaryState,
                    onSummarizeDocument = onSummarizeDocument, onRegenerateSummary = onRegenerateSummary,
                    onDismissSummary = onDismissSummary, onQuizDocument = onQuizDocument,
                    selectionMode = selectionMode, selectedDocumentIds = selected.toSet(),
                    selectionEnabled = !groupSaving,
                    onToggleDocumentSelection = { id ->
                        if (!groupSaving && id in ownedDocumentIds) {
                            selectionMode = true
                            selectedIds = if (id in selected) selected - id else selected + id
                        }
                    })
            }
        } else if (activeGroup == null) {
            DocumentGroupsList(groups, !groupSaving,
                onCreate = { openDialog("create") },
                onOpen = { activeGroupId = it })
        } else {
            DocumentGroupDetail(activeGroup, !groupSaving,
                onBack = { activeGroupId = null },
                onRename = { openDialog("rename") },
                onDelete = { openDialog("delete") },
                onAdd = { openDialog("members") },
                onRemove = { id -> removedDocumentId = id; openDialog("remove") })
        }
    }

    val revision = dialogRevision
    when (dialog) {
        "create", "createSelected", "rename" -> {
            val renaming = dialog == "rename"
            if (!renaming || activeGroup != null) {
                GroupNameDialog(
                    initialName = if (renaming) activeGroup!!.group.name else "",
                    title = if (renaming) R.string.group_rename else R.string.group_create_title,
                    saving = groupSaving, error = groupError, revision = revision,
                    onDismiss = { closeDialog() },
                    onSave = { name ->
                        if (renaming) {
                            onRenameGroup(activeGroup!!.group.groupId, name, successFor(revision))
                        } else {
                            val withSelection = dialog == "createSelected"
                            onCreateGroup(name, if (withSelection) selected else emptyList(),
                                successFor(revision, clear = withSelection))
                        }
                    })
            }
        }
        "assign" -> GroupAssignmentDialog(groups, groupSaving, groupError,
            onDismiss = { closeDialog() },
            onNew = { openDialog("createSelected") },
            onSelect = { id -> onAddGroupDocuments(id, selected, successFor(revision, clear = true)) })
        "members" -> activeGroup?.let { group ->
            val existing = group.documents.map { it.documentId }.toSet()
            GroupDocumentPicker(documents.filterNot { it.documentId in existing },
                allDocumentsEmpty = documents.isEmpty(), saving = groupSaving, error = groupError,
                revision = revision, onDismiss = { closeDialog() },
                onAdd = { ids -> onAddGroupDocuments(group.group.groupId, ids, successFor(revision)) })
        }
        "delete" -> activeGroup?.let { group ->
            GroupConfirmationDialog(
                title = stringResource(R.string.group_delete_title, group.group.name),
                message = stringResource(R.string.group_delete_hint),
                confirmLabel = R.string.group_delete, saving = groupSaving, error = groupError,
                onDismiss = { closeDialog() },
                onConfirm = {
                    onDeleteGroup(group.group.groupId) {
                        if (dialogRevision == revision) {
                            closeDialog()
                            activeGroupId = null
                        }
                    }
                })
        }
        "remove" -> activeGroup?.let { group ->
            group.documents.firstOrNull { it.documentId == removedDocumentId }?.let { document ->
                GroupConfirmationDialog(
                    title = stringResource(R.string.group_remove_title),
                    message = stringResource(R.string.group_remove_hint, document.fileName),
                    confirmLabel = R.string.group_remove_confirm, saving = groupSaving, error = groupError,
                    onDismiss = { closeDialog() },
                    onConfirm = {
                        onRemoveGroupDocuments(group.group.groupId, listOf(document.documentId), successFor(revision))
                    })
            }
        }
    }
}
