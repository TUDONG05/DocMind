package com.example.docmind.view.source

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Tab
import androidx.compose.material3.SecondaryScrollableTabRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.docmind.R
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.source.CanonicalBlock
import com.example.docmind.model.source.CanonicalDocument
import com.example.docmind.model.source.CanonicalDocumentParser
import com.example.docmind.model.source.PdfTextGeometry
import com.example.docmind.model.source.SourceKind
import com.example.docmind.model.source.SourceLocator
import com.example.docmind.model.source.SourceSpan
import com.example.docmind.view.screens.PdfHighlightRect
import com.example.docmind.view.screens.PdfViewerDialog
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest

internal fun sameSourceLocation(first: SourceSpan, second: SourceSpan): Boolean =
    first.pageNumber == second.pageNumber && first.blockIndex == second.blockIndex &&
        first.tableIndex == second.tableIndex && first.row == second.row &&
        first.column == second.column && first.sheetId == second.sheetId &&
        first.cellReference == second.cellReference

internal fun highlightedSourceText(block: CanonicalBlock, spans: List<SourceSpan>): AnnotatedString =
    buildAnnotatedString {
        append(block.text)
        spans.filter { sameSourceLocation(it, block.span) }.forEach { span ->
            val start = (span.start - block.span.start).coerceAtLeast(0)
            val end = (span.end - block.span.start).coerceAtMost(block.text.length)
            if (start < end) addStyle(SpanStyle(background = Color(0xFFFFDE70), color = Color(0xFF261F00)), start, end)
        }
    }

internal data class DisplaySourceBlock(val text: String, val span: SourceSpan, val isHeading: Boolean = false)

internal fun sourceDisplayItems(canonical: CanonicalDocument, sheetId: String?): List<List<DisplaySourceBlock>> {
    val result = mutableListOf<MutableList<DisplaySourceBlock>>()
    canonical.blocks.filter { sheetId == null || it.span.sheetId == sheetId }.forEach { block ->
        if (canonical.kind == SourceKind.TEXT) {
            var offset = 0
            block.text.splitToSequence('\n').forEach { line ->
                val end = (offset + line.length + 1).coerceAtMost(block.text.length)
                if (end > offset) result += mutableListOf(DisplaySourceBlock(block.text.substring(offset, end),
                    block.span.copy(start = offset, end = end)))
                offset = end
            }
        } else {
            val item = DisplaySourceBlock(block.text, block.span, block.isHeading)
            val previous = result.lastOrNull()?.firstOrNull()?.span
            val table = block.span.cellReference != null || block.span.tableIndex != null
            if (table && previous != null && previous.sheetId == block.span.sheetId &&
                previous.blockIndex == block.span.blockIndex && previous.row == block.span.row &&
                previous.tableIndex == block.span.tableIndex) result.last().add(item)
            else result += mutableListOf(item)
        }
    }
    return result
}

internal fun highlightedDisplayText(block: DisplaySourceBlock, spans: List<SourceSpan>): AnnotatedString =
    buildAnnotatedString {
        append(block.text)
        spans.filter { sameSourceLocation(it, block.span) }.forEach { span ->
            val start = (span.start - block.span.start).coerceAtLeast(0)
            val end = (span.end - block.span.start).coerceAtMost(block.text.length)
            if (start < end) addStyle(SpanStyle(background = Color(0xFFFFDE70), color = Color(0xFF261F00)), start, end)
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceDocumentViewerDialog(
    document: DocumentEntity,
    canonical: CanonicalDocument,
    locator: SourceLocator?,
    onDismiss: () -> Unit
) {
    if (canonical.kind == SourceKind.PDF) {
        if (locator == null) PdfViewerDialog(document, onDismiss)
        else PdfSourceViewer(document, canonical, locator, onDismiss)
        return
    }
    var focused by rememberSaveable(document.documentId, locator?.encode()) { mutableIntStateOf(0) }
    val spans = locator?.spans.orEmpty()
    val activeSpan = spans.getOrNull(focused) ?: canonical.blocks.first().span
    val sheets = remember(canonical) { canonical.blocks.mapNotNull { it.span.sheetId }.distinct() }
    var sheetId by rememberSaveable(document.documentId) { mutableStateOf(activeSpan.sheetId ?: sheets.firstOrNull()) }
    val displayItems = remember(canonical, sheetId) { sourceDisplayItems(canonical, sheetId) }
    val listState = rememberLazyListState()
    LaunchedEffect(focused, canonical) {
        sheetId = activeSpan.sheetId ?: sheetId
    }
    LaunchedEffect(focused, displayItems) {
        val index = displayItems.indexOfFirst { row -> row.any {
            sameSourceLocation(it.span, activeSpan) && it.span.start < activeSpan.end && it.span.end > activeSpan.start
        } }
        if (index >= 0) listState.scrollToItem(index)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(topBar = {
            Column {
                TopAppBar(title = { Text(document.fileName, maxLines = 1) }, navigationIcon = {
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
                })
                if (locator != null) Text(stringResource(R.string.source_evidence_hint), Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall)
                if (locator != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { focused-- }, enabled = focused > 0) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.source_previous))
                    }
                    Text(sourcePositionLabel(activeSpan))
                    Text(stringResource(R.string.source_location_count, focused + 1, spans.size))
                    IconButton(onClick = { focused++ }, enabled = focused < spans.lastIndex) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.source_next))
                    }
                }
                if (sheets.size > 1) {
                    SecondaryScrollableTabRow(sheets.indexOf(sheetId).coerceAtLeast(0)) {
                        sheets.forEach { id ->
                            Tab(sheetId == id, onClick = { sheetId = id }, text = {
                                Text(canonical.blocks.first { it.span.sheetId == id }.span.sheetName ?: id)
                            })
                        }
                    }
                }
            }
        }) { padding ->
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(displayItems) { _, row ->
                    val horizontal = rememberScrollState()
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    LaunchedEffect(focused, row) {
                        val index = row.indexOfFirst { sameSourceLocation(it.span, activeSpan) }
                        if (index >= 0) horizontal.scrollTo(with(density) { (192.dp * index).roundToPx() })
                    }
                    val table = row.first().span.cellReference != null || row.first().span.tableIndex != null
                    Row(if (table) Modifier.fillMaxWidth().horizontalScroll(horizontal) else Modifier.fillMaxWidth()) {
                        row.forEach { block ->
                            Column((if (table) Modifier.width(192.dp) else Modifier.fillMaxWidth())
                                .padding(2.dp).background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp)) {
                                if (table) Text(sourcePositionLabel(block.span), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary)
                                Text(highlightedDisplayText(block, spans),
                                    style = if (block.isHeading) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (block.isHeading) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun sourcePositionLabel(span: SourceSpan): String = when {
    span.cellReference != null -> "${span.sheetName ?: span.sheetId}!${span.cellReference}"
    span.tableIndex != null -> stringResource(R.string.source_table_cell, span.tableIndex + 1, (span.row ?: 0) + 1, (span.column ?: 0) + 1)
    span.blockIndex != null -> stringResource(R.string.source_block_label, span.blockIndex + 1)
    span.pageNumber != null -> stringResource(R.string.source_page_label, span.pageNumber)
    else -> "${span.start + 1}–${span.end}"
}

@Composable
private fun PdfSourceViewer(
    document: DocumentEntity,
    canonical: CanonicalDocument,
    locator: SourceLocator,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var rectangles by remember(canonical.fingerprint, locator) { mutableStateOf<Map<Int, List<PdfHighlightRect>>?>(null) }
    var failed by remember(canonical.fingerprint, locator) { mutableStateOf(false) }
    var openWithoutHighlight by rememberSaveable(canonical.fingerprint, locator.encode()) { mutableStateOf(false) }
    LaunchedEffect(canonical.fingerprint, locator) {
        try {
            val mappedResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val bytes = CanonicalDocumentParser.read(context, document.filePath)
            val fingerprint = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            require(fingerprint == canonical.fingerprint)
            val mapped = mutableMapOf<Int, MutableList<PdfHighlightRect>>()
            locator.spans.forEach { span ->
                val page = requireNotNull(span.pageNumber)
                val geometry = PdfTextGeometry.rectangles(bytes, page, span.start, span.end)
                require(geometry.isNotEmpty())
                mapped.getOrPut(page) { mutableListOf() }.addAll(geometry.map {
                    PdfHighlightRect(it.left, it.top, it.right, it.bottom)
                })
            }
            mapped
            }
            rectangles = mappedResult
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }
    val mapped = rectangles
    if (openWithoutHighlight) {
        PdfViewerDialog(document, onDismiss, initialPage = locator.spans.first().pageNumber ?: 1,
            expectedFingerprint = canonical.fingerprint, evidenceText = canonical.evidence(locator))
    } else if (mapped != null) {
        PdfViewerDialog(document, onDismiss, initialPage = locator.spans.first().pageNumber ?: 1,
            expectedFingerprint = canonical.fingerprint, highlights = mapped, evidenceText = canonical.evidence(locator))
    } else Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .padding(24.dp).verticalScroll(rememberScrollState())) {
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
            if (failed) Text(stringResource(R.string.source_no_exact_location))
            else CircularProgressIndicator()
            if (failed) androidx.compose.material3.TextButton(onClick = { openWithoutHighlight = true }) {
                Text(stringResource(R.string.source_open))
            }
            Text(canonical.evidence(locator))
        }
    }
}
