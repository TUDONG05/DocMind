package com.example.docmind.view.source

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.example.docmind.R
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.source.CanonicalDocument
import com.example.docmind.model.source.CanonicalDocumentParser
import com.example.docmind.model.source.SourceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DocumentSourceLoader(document: DocumentEntity, onDismiss: () -> Unit, target: SourceLocator? = null) {
    val context = LocalContext.current
    var canonical by remember(document.documentId, document.filePath) { mutableStateOf<CanonicalDocument?>(null) }
    var failed by remember(document.documentId, document.filePath) { mutableStateOf(false) }
    LaunchedEffect(document.documentId, document.filePath) {
        try {
            canonical = withContext(Dispatchers.IO) {
                val bytes = CanonicalDocumentParser.read(context, document.filePath)
                CanonicalDocumentParser.parse(bytes, document.fileName.substringAfterLast('.', ""), document.fileType)
                    .also { parsed -> target?.let { parsed.evidence(it) } }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }
    val parsed = canonical
    if (parsed != null) SourceDocumentViewerDialog(document, parsed, target, onDismiss)
    else AlertDialog(onDismissRequest = onDismiss, title = { Text(document.fileName) },
        text = { if (failed) Text(stringResource(R.string.preview_failed)) else CircularProgressIndicator() },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } })
}
