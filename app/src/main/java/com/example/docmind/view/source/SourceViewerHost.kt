package com.example.docmind.view.source

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.docmind.R
import com.example.docmind.model.source.CitationResolution
import com.example.docmind.viewmodel.SourceViewerState

@Composable
fun SourceViewerHost(state: SourceViewerState, onDismiss: () -> Unit, onRetry: () -> Unit) {
    if (state == SourceViewerState.Hidden) return
    val resolution = (state as? SourceViewerState.Resolved)?.resolution
    if (resolution is CitationResolution.Ready) {
        SourceDocumentViewerDialog(resolution.document, resolution.canonical, resolution.locator, onDismiss)
        return
    }
    val citation = when (resolution) {
        is CitationResolution.DeletedDocument -> resolution.citation
        is CitationResolution.MissingFile -> resolution.citation
        is CitationResolution.StaleSource -> resolution.citation
        is CitationResolution.UnsupportedLocator -> resolution.citation
        is CitationResolution.NoExactLocation -> resolution.citation
        else -> null
    }
    val reason = when (resolution) {
        is CitationResolution.DeletedDocument -> R.string.source_deleted
        is CitationResolution.MissingFile -> R.string.source_missing
        is CitationResolution.StaleSource -> R.string.source_stale
        is CitationResolution.UnsupportedLocator -> R.string.source_unsupported
        is CitationResolution.NoExactLocation -> R.string.source_no_exact_location
        CitationResolution.AccessDenied -> R.string.source_denied
        else -> R.string.source_failed
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(citation?.labelSnapshot ?: stringResource(R.string.source_open)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (state is SourceViewerState.Loading) CircularProgressIndicator()
                else {
                    Text(stringResource(reason))
                    citation?.let {
                        Text(stringResource(R.string.source_snapshot), Modifier.padding(top = 16.dp))
                        SelectionContainer { Text(it.evidenceText, Modifier.padding(top = 8.dp)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        dismissButton = {
            if (state !is SourceViewerState.Loading && resolution != CitationResolution.AccessDenied) {
                TextButton(onClick = onRetry) { Text(stringResource(R.string.source_retry)) }
            }
        })
}
