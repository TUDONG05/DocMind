package com.example.docmind.view.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.docmind.R
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.util.PdfRenderSession
import com.example.docmind.util.PdfRenderUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

data class PdfHighlightRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerDialog(
    document: DocumentEntity,
    onDismiss: () -> Unit,
    initialPage: Int = 1,
    expectedFingerprint: String? = null,
    highlights: Map<Int, List<PdfHighlightRect>> = emptyMap(),
    evidenceText: String? = null
) {
    val context = LocalContext.current
    var session by remember(document.filePath, expectedFingerprint) { mutableStateOf<PdfRenderSession?>(null) }
    var failed by remember(document.filePath) { mutableStateOf(false) }
    var page by rememberSaveable(document.documentId, initialPage) { mutableIntStateOf((initialPage - 1).coerceAtLeast(0)) }
    var bitmap by remember(session, page) { mutableStateOf<Bitmap?>(null) }
    val scroll = rememberScrollState()
    var showEvidence by rememberSaveable { mutableStateOf(false) }
    if (showEvidence && evidenceText != null) {
        androidx.compose.material3.AlertDialog(onDismissRequest = { showEvidence = false },
            title = { Text(stringResource(R.string.source_snapshot)) },
            text = { Text(evidenceText, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { showEvidence = false }) {
                Text(stringResource(R.string.close))
            } })
    }

    LaunchedEffect(document.filePath, expectedFingerprint) {
        try {
            PdfRenderUtils.withSession(context, document.filePath, expectedFingerprint) { opened ->
                page = page.coerceIn(0, opened.pageCount - 1)
                session = opened
                awaitCancellation()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        } finally {
            session = null
        }
    }
    LaunchedEffect(session, page) {
        val active = session ?: return@LaunchedEffect
        bitmap = null
        failed = false
        scroll.scrollTo(0)
        try {
            bitmap = active.renderPage(page)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(topBar = {
            TopAppBar(title = { Text(document.fileName, maxLines = 1) }, navigationIcon = {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, stringResource(R.string.close))
                }
            })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (evidenceText != null) {
                    Text(stringResource(if (highlights[page + 1].isNullOrEmpty()) R.string.source_pdf_without_highlight else R.string.source_evidence_hint), Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodySmall)
                    androidx.compose.material3.TextButton(onClick = { showEvidence = true }) {
                        Text(stringResource(R.string.source_snapshot))
                    }
                }
                val active = session
                if (active != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { page-- }, enabled = page > 0) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.source_previous_page))
                        }
                        Text(stringResource(R.string.source_page, page + 1, active.pageCount))
                        IconButton(onClick = { page++ }, enabled = page + 1 < active.pageCount) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.source_next_page))
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val rendered = bitmap
                    when {
                        failed -> Text(stringResource(R.string.preview_failed), color = MaterialTheme.colorScheme.error)
                        rendered == null -> CircularProgressIndicator()
                        else -> Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                            Box(Modifier.fillMaxWidth().aspectRatio(rendered.width.toFloat() / rendered.height)) {
                                Image(rendered.asImageBitmap(),
                                    stringResource(R.string.source_page, page + 1, active?.pageCount ?: 1),
                                    Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                                val rects = highlights[page + 1].orEmpty()
                                Canvas(Modifier.fillMaxSize()) {
                                    rects.forEach { rect ->
                                        drawRect(Color(0x66FFC107),
                                            Offset(rect.left * size.width, rect.top * size.height),
                                            Size((rect.right - rect.left) * size.width, (rect.bottom - rect.top) * size.height))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
