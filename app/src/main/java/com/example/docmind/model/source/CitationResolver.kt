package com.example.docmind.model.source

import android.content.Context
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.local.entity.MessageCitationEntity
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.session.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

fun interface CitationSourceResolver {
    suspend fun resolve(citationId: Long): CitationResolution
}

sealed interface CitationResolution {
    data class Ready(val citation: MessageCitationEntity, val document: DocumentEntity,
        val locator: SourceLocator, val canonical: CanonicalDocument) : CitationResolution
    data class DeletedDocument(val citation: MessageCitationEntity) : CitationResolution
    data class MissingFile(val citation: MessageCitationEntity) : CitationResolution
    data class StaleSource(val citation: MessageCitationEntity) : CitationResolution
    data class UnsupportedLocator(val citation: MessageCitationEntity) : CitationResolution
    data class NoExactLocation(val citation: MessageCitationEntity) : CitationResolution
    data object AccessDenied : CitationResolution
}

class CitationResolver(
    private val repository: DocMindRepository,
    private val session: UserSession,
    context: Context
) : CitationSourceResolver {
    private val applicationContext = context.applicationContext

    override suspend fun resolve(citationId: Long): CitationResolution {
        val identity = session.identity.value
        val userId = identity.userId ?: return CitationResolution.AccessDenied
        fun current() = session.isCurrent(userId, identity.generation)
        val citation = repository.findOwnedCitation(userId, citationId)
        if (!current() || citation == null) return CitationResolution.AccessDenied
        val documentId = citation.documentId
        if (documentId == null) return CitationResolution.DeletedDocument(citation)
        val document = repository.findOwnedDocument(userId, documentId)
        if (!current()) return CitationResolution.AccessDenied
        if (document == null) return CitationResolution.DeletedDocument(citation)
        val payload = citation.locatorPayload ?: return CitationResolution.NoExactLocation(citation)
        val locator = runCatching { SourceLocator.decode(payload) }.getOrNull()
            ?: return CitationResolution.UnsupportedLocator(citation)
        if (citation.locatorVersion != locator.version) return CitationResolution.UnsupportedLocator(citation)
        val result = withContext(Dispatchers.IO) {
            val bytes = try {
                CanonicalDocumentParser.read(applicationContext, document.filePath)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                return@withContext CitationResolution.MissingFile(citation)
            }
            coroutineContext.ensureActive()
            if (CanonicalDocumentParser.fingerprint(bytes) != citation.sourceFingerprint ||
                document.sourceFingerprint != citation.sourceFingerprint ||
                document.sourceVersion != citation.sourceVersion)
                return@withContext CitationResolution.StaleSource(citation)
            val canonical = try {
                CanonicalDocumentParser.parse(bytes, document.fileName.substringAfterLast('.', ""), document.fileType)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                return@withContext CitationResolution.NoExactLocation(citation)
            }
            if (canonical.sourceVersion != citation.sourceVersion)
                return@withContext CitationResolution.StaleSource(citation)
            if (runCatching { canonical.evidence(locator) }.getOrNull() != citation.evidenceText)
                return@withContext CitationResolution.NoExactLocation(citation)
            CitationResolution.Ready(citation, document, locator, canonical)
        }
        if (!current()) return CitationResolution.AccessDenied
        val latestCitation = repository.findOwnedCitation(userId, citationId)
        val latestDocument = repository.findOwnedDocument(userId, documentId)
        if (!current() || latestCitation == null) return CitationResolution.AccessDenied
        if (latestCitation.documentId == null || latestDocument == null)
            return CitationResolution.DeletedDocument(latestCitation)
        if (latestDocument.sourceFingerprint != document.sourceFingerprint ||
            latestDocument.sourceVersion != document.sourceVersion ||
            latestDocument.filePath != document.filePath)
            return CitationResolution.StaleSource(latestCitation)
        return result
    }
}
