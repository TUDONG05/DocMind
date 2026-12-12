package com.example.docmind.model.source

import com.example.docmind.model.qa.QaFailure
import com.example.docmind.model.qa.TextChunk

data class CanonicalBlock(val text: String, val span: SourceSpan, val isHeading: Boolean = false) {
    init {
        require(text.isNotEmpty() && span.start == 0 && span.end == text.length)
    }
}

fun SourceSpan.sameLocation(other: SourceSpan): Boolean =
    pageNumber == other.pageNumber && blockIndex == other.blockIndex &&
        tableIndex == other.tableIndex && row == other.row && column == other.column &&
        sheetId == other.sheetId && sheetName == other.sheetName && cellReference == other.cellReference

data class CanonicalDocument(
    val fingerprint: String,
    val sourceVersion: String,
    val kind: SourceKind,
    val blocks: List<CanonicalBlock>
) {
    val text: String get() = blocks.joinToString("\n") { it.text }

    fun evidence(locator: SourceLocator): String {
        require(locator.kind == kind)
        return locator.spans.joinToString("\n") { span ->
            val block = blocks.single { it.span.sameLocation(span) }
            require(span.start >= 0 && span.end <= block.text.length)
            block.text.substring(span.start, span.end)
        }
    }

    fun chunks(): List<TextChunk> {
        val result = mutableListOf<TextChunk>()
        val groups = if (kind == SourceKind.PDF) blocks.map { listOf(it) } else listOf(blocks)
        groups.forEach { group ->
            val positions = mutableListOf<Pair<Int, CanonicalBlock>>()
            var total = 0
            group.forEach { block ->
                positions += total to block
                total += block.text.length + 1
            }
            if (positions.isEmpty()) return@forEach
            total--
            val joined = group.joinToString("\n") { it.text }
            var start = 0
            while (start < total) {
                var end = minOf(start + 1200, total)
                if (end < total && joined[end - 1].isHighSurrogate() && joined[end].isLowSurrogate()) end--
                var spans = positions.mapNotNull { (offset, block) ->
                    val left = maxOf(start, offset)
                    val right = minOf(end, offset + block.text.length)
                    if (left >= right) null else block.span.copy(start = left - offset, end = right - offset)
                }
                if (spans.isEmpty()) break
                var locator: SourceLocator
                while (true) {
                    if (spans.size > SourceLocator.MAX_SPANS) spans = spans.take(SourceLocator.MAX_SPANS)
                    locator = SourceLocator(kind, spans)
                    if (runCatching { locator.encode() }.isSuccess) break
                    require(spans.size > 1)
                    spans = spans.dropLast(1)
                }
                val last = spans.last()
                val lastPosition = positions.single { it.second.span.sameLocation(last) }.first
                end = lastPosition + last.end
                val evidence = evidence(locator)
                if (evidence.isNotBlank()) {
                    result += TextChunk(evidence, spans.first().pageNumber, locator.encode(), fingerprint, sourceVersion)
                    if (result.size > 200 || result.sumOf { it.text.length } > 200_000) throw QaFailure("large")
                }
                if (end >= total) break
                var next = maxOf(start + 1, end - 180)
                if (next > 0 && joined[next].isLowSurrogate() && joined[next - 1].isHighSurrogate()) next--
                start = if (next <= start || end - start <= 180) end else next
                while (start < total && positions.none { (offset, block) -> start in offset until offset + block.text.length }) start++
            }
        }
        if (result.isEmpty()) throw QaFailure("empty")
        return result
    }
}
