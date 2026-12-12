package com.example.docmind.model.qa

import com.example.docmind.model.local.entity.DocumentChunkEntity
import com.example.docmind.model.repository.DocMindRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

/** Shared by upload/retry/chat. Percent counts successful chunks; 100 means the Room transaction committed. */
class DocumentIndexer(
    private val repository: DocMindRepository,
    private val extractor: DocumentTextExtractor,
    private val api: QaApi
) {
    private val mutableProgress = MutableStateFlow<Map<Long, DocumentIndexProgress>>(emptyMap())
    val progress: StateFlow<Map<Long, DocumentIndexProgress>> = mutableProgress.asStateFlow()
    private val documentLocks = ConcurrentHashMap<Long, Mutex>()
    private val permits = Semaphore(1)

    suspend fun ensureIndexed(userId: Long, documentId: Long, expectedModel: String? = null,
        expectedDimensions: Int? = null, forceRebuild: Boolean = false): List<DocumentChunkEntity> =
        documentLocks.getOrPut(documentId) { Mutex() }.withLock {
            val document = repository.ownedDocument(userId, documentId)
            val previous = repository.getChunksByDocumentId(documentId).first()
            if (!forceRebuild && document.processingStatus == "INDEX_FAILED:reindex") throw QaFailure("reindex", document.fileName)
            val model = expectedModel?.plus("|chunk-v1") ?: previous.firstOrNull()?.embeddingModel
            val dimensions = expectedDimensions ?: previous.firstOrNull()?.embedding?.let {
                runCatching { RagMath.decode(it).size }.getOrNull()
            }
            val failedAttempt = document.processingStatus.startsWith("INDEX_FAILED:") ||
                document.processingStatus in setOf("INDEX_RUNNING","INDEX_INTERRUPTED")
            val compatible = !forceRebuild && !failedAttempt && model?.endsWith("|chunk-v1") == true && dimensions != null &&
                previous.isNotEmpty() && previous.size <= 200 && previous.all { chunk ->
                    chunk.embeddingModel == model && chunk.content.isNotBlank() && chunk.content.length <= 1200 &&
                        chunk.embedding?.let { runCatching { RagMath.decode(it).size == dimensions }.getOrDefault(false) } == true
                }
            fun report(value: DocumentIndexProgress) { mutableProgress.update { it + (documentId to value) } }
            if (compatible) {
                if (document.sourceVersion == com.example.docmind.model.source.CanonicalDocumentParser.CURRENT_SOURCE_VERSION &&
                    document.sourceFingerprint != null && previous.all {
                        it.sourceFingerprint == document.sourceFingerprint && it.sourceVersion == document.sourceVersion &&
                            it.locatorPayload?.let { payload ->
                                runCatching { com.example.docmind.model.source.SourceLocator.decode(payload) }.isSuccess
                            } == true
                    }) {
                    if (extractor.fingerprint(document) != document.sourceFingerprint) {
                        repository.updateIndexStatus(userId, documentId, "INDEX_FAILED:reindex")
                        report(DocumentIndexProgress(IndexStage.FAILED, errorCode = "reindex"))
                        throw QaFailure("reindex", document.fileName)
                    }
                    report(DocumentIndexProgress(IndexStage.INDEXED, previous.size, previous.size))
                    return@withLock previous
                }
                val extracted = extractor.extract(document)
                val fingerprint = extracted.firstOrNull()?.sourceFingerprint
                val version = extracted.firstOrNull()?.sourceVersion
                val modern = previous.all { it.locatorPayload != null && it.sourceFingerprint != null }
                val exact = extracted.size == previous.size && if (modern) previous.zip(extracted).all { (old, fresh) ->
                    old.content == fresh.text && old.pageNumber == fresh.page && old.locatorPayload == fresh.locatorPayload
                } else previous.all { old -> extracted.count { it.text == old.content && it.page == old.pageNumber } == 1 }
                if (!exact || fingerprint == null || version == null ||
                    (document.sourceFingerprint != null && document.sourceFingerprint != fingerprint) ||
                    (document.sourceVersion != null && document.sourceVersion != version))
                {
                    repository.updateIndexStatus(userId, documentId, "INDEX_FAILED:reindex")
                    report(DocumentIndexProgress(IndexStage.FAILED, errorCode = "reindex"))
                    throw QaFailure("reindex", document.fileName)
                }
                val resolved = if (previous.all { it.locatorPayload != null &&
                        it.sourceFingerprint == fingerprint && it.sourceVersion == version }) previous
                    else repository.backfillQaLocators(userId, documentId, document.indexRevision,
                        previous.map { old ->
                            val source = extracted.single { it.text == old.content && it.page == old.pageNumber }
                            old.copy(locatorPayload = source.locatorPayload,
                                sourceFingerprint = fingerprint, sourceVersion = version)
                        })
                repository.updateIndexStatus(userId, documentId, "INDEXED")
                report(DocumentIndexProgress(IndexStage.INDEXED, resolved.size, resolved.size))
                return@withLock resolved
            }
            try {
                repository.updateIndexStatus(userId, documentId, "INDEX_RUNNING")
                report(DocumentIndexProgress(IndexStage.QUEUED))
                permits.withPermit {
                    currentCoroutineContext().ensureActive()
                    report(DocumentIndexProgress(IndexStage.READING))
                    val extracted = extractor.extract(document)
                    val indexed = mutableListOf<DocumentChunkEntity>()
                    var contractModel = expectedModel
                    var contractDimensions = expectedDimensions
                    for (batch in extracted.chunked(16)) {
                        report(DocumentIndexProgress(IndexStage.EMBEDDING, indexed.size, extracted.size))
                        val embedding = api.embed(batch.map { it.text }, query = false)
                        val size = embedding.vectors.firstOrNull()?.size
                        if (contractModel == null) contractModel = embedding.model
                        if (contractDimensions == null) contractDimensions = size
                        if (embedding.model != contractModel || embedding.vectors.size != batch.size ||
                            embedding.vectors.any { it.size != contractDimensions || !RagMath.valid(it) })
                            throw QaFailure("response",document.fileName)
                        batch.forEachIndexed { index, chunk ->
                            indexed += DocumentChunkEntity(documentId = documentId, chunkIndex = indexed.size,
                                content = chunk.text, pageNumber = chunk.page,
                                embedding = RagMath.encode(embedding.vectors[index]),
                                embeddingModel = contractModel + "|chunk-v1",
                                locatorPayload = chunk.locatorPayload, sourceFingerprint = chunk.sourceFingerprint,
                                sourceVersion = chunk.sourceVersion)
                        }
                        report(DocumentIndexProgress(IndexStage.EMBEDDING, indexed.size, extracted.size))
                    }
                    currentCoroutineContext().ensureActive()
                    report(DocumentIndexProgress(IndexStage.SAVING, indexed.size, indexed.size))
                    repository.replaceQaIndex(userId, documentId, indexed, document.indexRevision)
                    report(DocumentIndexProgress(IndexStage.INDEXED, indexed.size, indexed.size))
                    indexed
                }
            } catch (error: Exception) {
                val interrupted = error is CancellationException
                val code = (error as? QaFailure)?.code ?: "network"
                withContext(NonCancellable) {
                    // Deleted documents must stay deleted; a failed status write never recreates a row.
                    runCatching { repository.updateIndexStatus(userId, documentId,
                        if (interrupted) "INDEX_INTERRUPTED" else "INDEX_FAILED:$code") }
                }
                report(DocumentIndexProgress(if (interrupted) IndexStage.INTERRUPTED else IndexStage.FAILED, errorCode = code))
                if (interrupted) throw error
                throw QaFailure(code, document.fileName)
            }
        }
}
