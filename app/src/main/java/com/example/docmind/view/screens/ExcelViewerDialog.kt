package com.example.docmind.view.screens

import androidx.compose.runtime.Composable
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.source.SourceLocator
import com.example.docmind.view.source.DocumentSourceLoader

@Composable
fun ExcelViewerDialog(document: DocumentEntity, onDismiss: () -> Unit, target: SourceLocator? = null) {
    DocumentSourceLoader(document, onDismiss, target)
}
