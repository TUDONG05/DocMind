package com.example.docmind.view.source

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.docmind.R
import com.example.docmind.model.local.entity.MessageCitationEntity
import com.example.docmind.model.source.SourceKind
import com.example.docmind.model.source.SourceLocator

data class CitationMarker(val start: Int, val end: Int, val citationId: Long)

fun citationMarkers(content: String, citations: List<MessageCitationEntity>): List<CitationMarker> {
    val allowed = citations.associateBy { it.ordinal }
    return Regex("\\[([1-9][0-9]*)]").findAll(content).mapNotNull { match ->
        val ordinal = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
        val citation = allowed[ordinal] ?: return@mapNotNull null
        CitationMarker(match.range.first, match.range.last + 1, citation.citationId)
    }.toList()
}

private val chatFormattingTokens = Regex(
    "(`+)[\\s\\S]*?\\1|\\\\[\\\\*]|(?<![\\\\*])\\*\\*(?=\\S)(.+?)(?<![\\\\\\s])\\*\\*(?!\\*)",
    RegexOption.DOT_MATCHES_ALL
)

internal fun boldChatText(content: String): AnnotatedString = buildAnnotatedString {
    var previousEnd = 0
    chatFormattingTokens.findAll(content).forEach { token ->
        append(content.substring(previousEnd, token.range.first))
        val bold = token.groups[2]
        if (bold == null) append(token.value)
        else {
            val start = length
            append(bold.value)
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
        }
        previousEnd = token.range.last + 1
    }
    append(content.substring(previousEnd))
}

@Composable
fun citationBody(content: String, citations: List<MessageCitationEntity>, formatBold: Boolean = true,
    onOpen: (Long) -> Unit): AnnotatedString {
    val formatted = if (formatBold) boldChatText(content) else AnnotatedString(content)
    val markers = citationMarkers(formatted.text, citations)
    val linkColor = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        var previousEnd = 0
        markers.forEach { marker ->
            append(formatted.subSequence(previousEnd, marker.start))
            pushLink(LinkAnnotation.Clickable(
                tag = marker.citationId.toString(),
                styles = TextLinkStyles(style = SpanStyle(
                    color = linkColor, fontWeight = FontWeight.SemiBold,
                    textDecoration = TextDecoration.Underline)),
                linkInteractionListener = { onOpen(marker.citationId) }))
            append(formatted.subSequence(marker.start, marker.end))
            pop()
            previousEnd = marker.end
        }
        append(formatted.subSequence(previousEnd, formatted.length))
    }
}

@Composable
fun CitationCard(citation: MessageCitationEntity, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedCard(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(stringResource(R.string.source_card_title, citation.ordinal, citation.labelSnapshot),
                style = MaterialTheme.typography.labelLarge)
            Text(citationLocation(citation), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
            val preview = citation.evidenceText.take(280).let {
                if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it
            }
            Text(preview + if (citation.evidenceText.length > preview.length) "…" else "",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            Text(stringResource(R.string.source_open), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun citationLocation(citation: MessageCitationEntity): String {
    val locator = citation.locatorPayload?.let { runCatching { SourceLocator.decode(it) }.getOrNull() }
        ?: return stringResource(R.string.source_location_unavailable)
    val span = locator.spans.first()
    return when (locator.kind) {
        SourceKind.PDF -> stringResource(R.string.source_page_label, span.pageNumber ?: 1)
        SourceKind.DOCX -> stringResource(R.string.source_block_label, (span.blockIndex ?: 0) + 1)
        SourceKind.XLSX -> listOfNotNull(span.sheetName, span.cellReference).joinToString(" · ")
        SourceKind.TEXT -> stringResource(R.string.source_text_range, span.start + 1, span.end)
    }
}
