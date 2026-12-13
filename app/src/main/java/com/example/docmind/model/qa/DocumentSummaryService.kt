package com.example.docmind.model.qa

import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.source.CanonicalDocument
import com.example.docmind.model.source.CanonicalDocumentParser
import com.example.docmind.model.source.SourceKind
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

data class DocumentSummaryOutcome(
    val summary: String,
    val keyPoints: List<String>,
    val generatedAt: Long,
    val fromCache: Boolean
)

class DocumentSummaryService(
    private val repository: DocMindRepository,
    private val extractor: DocumentTextExtractor,
    private val api: QaApi
) {
    suspend fun getCachedSummaryIfValid(
        userId: Long,
        documentId: Long,
        language: String
    ): DocumentSummaryOutcome? {
        val document = repository.ownedDocument(userId, documentId)
        val saved = repository.getDocumentSummary(userId, documentId) ?: return null
        if (saved.languageTag != language ||
            saved.sourceVersion != SUMMARY_SOURCE_VERSION) {
            return null
        }
        val currentFingerprint = runCatching { extractor.fingerprint(document) }.getOrNull() ?: return null
        if (currentFingerprint != saved.sourceFingerprint) return null
        val keyPoints = decodeKeyPoints(saved.keyPointsPayload) ?: return null
        return DocumentSummaryOutcome(
            summary = saved.summaryText,
            keyPoints = keyPoints,
            generatedAt = saved.generatedAt,
            fromCache = true
        )
    }

    suspend fun summarize(
        userId: Long,
        documentId: Long,
        language: String = "auto",
        forceRefresh: Boolean = false
    ): DocumentSummaryOutcome {
        val normalizedLanguage = if (language in setOf("vi", "en", "auto")) language else "auto"
        val document = repository.ownedDocument(userId, documentId)
        if (!forceRefresh) {
            getCachedSummaryIfValid(userId, documentId, normalizedLanguage)?.let { return it }
        }
        val canonical = extractor.extractCanonical(document, MAX_SUMMARY_CHARS)
        val content = buildSummaryContent(canonical)
        if (content.isBlank()) throw QaFailure("empty", document.fileName)
        currentCoroutineContext().ensureActive()
        val result = api.summarize(document.fileName, content, normalizedLanguage)
        currentCoroutineContext().ensureActive()
        val now = System.currentTimeMillis()
        val saved = repository.saveDocumentSummary(
            userId = userId,
            documentId = documentId,
            summaryText = result.summary,
            keyPointsPayload = encodeKeyPoints(result.keyPoints),
            sourceFingerprint = canonical.fingerprint,
            sourceVersion = SUMMARY_SOURCE_VERSION,
            languageTag = normalizedLanguage,
            generatedAt = now
        )
        return DocumentSummaryOutcome(
            summary = saved.summaryText,
            keyPoints = result.keyPoints,
            generatedAt = saved.generatedAt,
            fromCache = false
        )
    }

    companion object {
        const val MAX_SUMMARY_CHARS = 2_000_000
        private const val SUMMARY_SOURCE_VERSION = CanonicalDocumentParser.CURRENT_SOURCE_VERSION + "/summary-2"

        fun buildSummaryContent(canonical: CanonicalDocument): String {
            val formatted = when (canonical.kind) {
                SourceKind.XLSX -> canonical.blocks.joinToString("\n") { block ->
                    val location = listOfNotNull(block.span.sheetName, block.span.cellReference).joinToString("!")
                    if (location.isNotBlank()) "[$location] ${block.text}" else block.text
                }
                else -> canonical.text
            }.trim()
            if (formatted.length > MAX_SUMMARY_CHARS) throw QaFailure("large")
            return formatted
        }

        internal fun encodeKeyPoints(keyPoints: List<String>): String {
            val bytes = ByteArrayOutputStream().apply {
                DataOutputStream(this).use { data ->
                    data.writeInt(1)
                    data.writeInt(keyPoints.size)
                    keyPoints.forEach { data.writeUTF(it) }
                }
            }.toByteArray()
            return bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
        }

        internal fun decodeKeyPoints(payload: String): List<String>? = runCatching {
            if (payload.isEmpty() || payload.length % 2 != 0 ||
                !payload.all { it in '0'..'9' || it in 'a'..'f' }) return@runCatching null
            val bytes = ByteArray(payload.length / 2) { index ->
                payload.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
            DataInputStream(ByteArrayInputStream(bytes)).use { data ->
                if (data.readInt() != 1) return@runCatching null
                val count = data.readInt()
                if (count !in 1..50) return@runCatching null
                val result = List(count) { data.readUTF() }.filter { it.isNotBlank() }
                if (data.available() != 0 || result.isEmpty()) null else result
            }
        }.getOrNull()
    }
}
