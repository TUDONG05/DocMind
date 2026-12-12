package com.example.docmind.viewmodel

import androidx.lifecycle.ViewModel
import com.example.docmind.model.session.UserSession
import androidx.lifecycle.viewModelScope
import com.example.docmind.R
import com.example.docmind.model.local.entity.*
import com.example.docmind.model.local.relation.*
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.qa.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class DocumentSummaryUiState(
    val document: DocumentEntity? = null,
    val loading: Boolean = false,
    val summary: String? = null,
    val keyPoints: List<String> = emptyList(),
    val generatedAt: Long? = null,
    val fromCache: Boolean = false,
    val error: String? = null
)

class DocumentsViewModel(
    private val repository: DocMindRepository,
    private val documentIndexer: DocumentIndexer,
    private val session: UserSession,
    private val messages: UiMessages,
    private val qaCancellation: QaCancellation,
    private val summaryService: DocumentSummaryService? = null
) : ViewModel() {
    private val _currentUser get() = session.currentUser
    private val work = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
    private fun message(id: Int, vararg args: Any) = messages.text(id, *args)
    val documentIndexProgress = documentIndexer.progress
    private val indexJobs = mutableMapOf<Long, Job>()
    private val uploadJobs = mutableSetOf<Job>()
    private var summaryJob: Job? = null

    private val _summaryState = MutableStateFlow(DocumentSummaryUiState())
    val summaryState: StateFlow<DocumentSummaryUiState> = _summaryState.asStateFlow()
    // Documents belonging to the logged-in user
    private val _userDocuments = MutableStateFlow<List<DocumentEntity>>(emptyList())
    val userDocuments = _userDocuments.asStateFlow()

    // Active document view
    private val _selectedDocumentId = MutableStateFlow<Long?>(null)
    val selectedDocumentId: StateFlow<Long?> = _selectedDocumentId.asStateFlow()

    private val _selectedDocumentWithChunks = MutableStateFlow<DocumentWithChunks?>(null)
    val selectedDocumentWithChunks = _selectedDocumentWithChunks.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeSessionData() {
        viewModelScope.launch {
            session.identity.flatMapLatest { identity ->
                val userId = identity.userId
                if (userId != null) repository.getDocumentsByUserId(userId).map { identity to it }
                else flowOf(identity to emptyList())
            }.collect { (identity, items) ->
                if (identity.generation == session.generation) _userDocuments.value = items
            }
        }
        viewModelScope.launch {
            combine(session.identity, _selectedDocumentId) { identity, id -> identity to id }
                .flatMapLatest { (identity, id) ->
                    if (id != null && identity.userId != null) repository.getDocumentWithChunks(id).map { detail ->
                        Triple(identity, id, detail?.takeIf { it.document.userId == identity.userId })
                    } else flowOf(Triple(identity, id, null))
                }.collect { (identity, id, detail) ->
                    if (identity.generation == session.generation && _selectedDocumentId.value == id)
                        _selectedDocumentWithChunks.value = detail
                }
        }
    }

    fun selectDocument(id: Long?) {
        _selectedDocumentWithChunks.value = null
        _selectedDocumentId.value = id
    }

    // --- Document Actions ---

    fun uploadDocumentUri(context: android.content.Context, uri: android.net.Uri) {
        val user = _currentUser.value ?: return
        val appContext = context.applicationContext
        lateinit var job: Job
        job = work.launch(start = CoroutineStart.LAZY) {
            var copiedPath: String? = null
            var uploadFileName = ""
            var savedDocument: DocumentEntity? = null
            var completed = false
            try {
                val (metadata, localPath) = withContext(Dispatchers.IO) {
                    val metadata = com.example.docmind.util.FileUtils.getFileMetadata(appContext, uri)
                    uploadFileName = metadata.fileName
                    if (metadata.fileSize > com.example.docmind.model.source.CanonicalDocumentParser.MAX_FILE_BYTES) {
                        throw com.example.docmind.util.FileUtils.FileSizeLimitExceededException()
                    }
                    val copyContext = coroutineContext
                    val destinationName = "doc_${java.util.UUID.randomUUID()}_${java.io.File(metadata.fileName).name}"
                    copiedPath = java.io.File(appContext.filesDir, "documents/${destinationName}").absolutePath
                    val path = com.example.docmind.util.FileUtils.copyUriToInternalStorage(
                        context = appContext, uri = uri, targetFolder = "documents",
                        preferredFileName = destinationName,
                        checkCancelled = { copyContext.ensureActive() },
                        maxBytes = com.example.docmind.model.source.CanonicalDocumentParser.MAX_FILE_BYTES.toLong()
                    ) ?: throw java.io.IOException("Cannot copy document")
                    metadata.copy(fileSize = java.io.File(path).length()) to path
                }

                coroutineContext.ensureActive()
                val document = DocumentEntity(userId = user.userId, fileName = metadata.fileName,
                    filePath = localPath, fileType = metadata.fileType, fileSize = metadata.fileSize,
                    processingStatus = "READY", uploadDate = System.currentTimeMillis())
                withContext(NonCancellable) {
                    savedDocument = document.copy(documentId = repository.insertDocument(document))
                }
                coroutineContext.ensureActive()
                messages.show(message(R.string.upload_success, metadata.fileName))
                startDocumentIndexing(user.userId, requireNotNull(savedDocument).documentId)
                completed = true
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is com.example.docmind.util.FileUtils.FileSizeLimitExceededException) {
                    messages.show(message(R.string.upload_file_too_large, uploadFileName))
                } else {
                    messages.show(message(R.string.upload_failed, e.localizedMessage ?: message(R.string.unknown_error)))
                }
            } finally {
                uploadJobs.remove(job)
                if (!completed) withContext(NonCancellable + Dispatchers.IO) {
                    savedDocument?.let { repository.deleteDocument(it) }
                    copiedPath?.let { java.io.File(it).delete() }
                }
            }
        }
        uploadJobs += job
        job.start()
    }

    fun indexDocument(document: DocumentEntity) {
        val user = _currentUser.value ?: return
        if (document.userId == user.userId) startDocumentIndexing(user.userId, document.documentId, forceRebuild = true)
    }

    private fun startDocumentIndexing(userId: Long, documentId: Long, forceRebuild: Boolean = false) {
        if (_currentUser.value?.userId != userId || indexJobs[documentId]?.isActive == true) return
        lateinit var job: Job
        job = work.launch(start = CoroutineStart.LAZY) {
            try {
                documentIndexer.ensureIndexed(userId, documentId, forceRebuild = forceRebuild)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // DocumentIndexer exposes the failure on the document card.
            } finally {
                if (indexJobs[documentId] === job) indexJobs.remove(documentId)
            }
        }
        indexJobs[documentId] = job
        job.start()
    }

    fun openSummary(document: DocumentEntity) {
        summarizeDocument(document, forceRefresh = false)
    }

    fun regenerateSummary() {
        val document = _summaryState.value.document ?: return
        summarizeDocument(document, forceRefresh = true)
    }

    fun dismissSummary() {
        summaryJob?.cancel()
        summaryJob = null
        _summaryState.value = DocumentSummaryUiState()
    }

    private fun summarizeDocument(document: DocumentEntity, forceRefresh: Boolean) {
        val user = _currentUser.value ?: return
        if (document.userId != user.userId) return
        val service = summaryService ?: return
        val generation = session.generation
        val language = messages.preferredLanguageTag()
        summaryJob?.cancel()
        val previous = _summaryState.value.takeIf { it.document?.documentId == document.documentId }
        _summaryState.value = DocumentSummaryUiState(
            document = document,
            loading = true,
            summary = if (forceRefresh) previous?.summary else null,
            keyPoints = if (forceRefresh) previous?.keyPoints.orEmpty() else emptyList(),
            generatedAt = if (forceRefresh) previous?.generatedAt else null,
            fromCache = if (forceRefresh) previous?.fromCache == true else false,
            error = null
        )
        lateinit var job: Job
        job = work.launch(start = CoroutineStart.LAZY) {
            try {
                val outcome = service.summarize(
                    userId = user.userId,
                    documentId = document.documentId,
                    language = language,
                    forceRefresh = forceRefresh
                )
                coroutineContext.ensureActive()
                if (session.generation == generation && _currentUser.value?.userId == user.userId &&
                    _summaryState.value.document?.documentId == document.documentId) {
                    _summaryState.value = DocumentSummaryUiState(
                        document = document,
                        loading = false,
                        summary = outcome.summary,
                        keyPoints = outcome.keyPoints,
                        generatedAt = outcome.generatedAt,
                        fromCache = outcome.fromCache,
                        error = null
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (session.generation == generation && _currentUser.value?.userId == user.userId &&
                    _summaryState.value.document?.documentId == document.documentId) {
                    val existing = _summaryState.value
                    _summaryState.value = existing.copy(
                        loading = false,
                        error = summaryErrorMessage(error)
                    )
                }
            } finally {
                if (summaryJob === job) summaryJob = null
            }
        }
        summaryJob = job
        job.start()
    }

    private fun summaryErrorMessage(error: Throwable): String {
        val failure = error as? QaFailure
        val resource = when (failure?.code) {
            "configuration" -> R.string.qa_configuration
            "quota" -> R.string.qa_quota
            "empty" -> R.string.qa_empty_document
            "large" -> R.string.summary_large_document
            "unsupported" -> R.string.summary_unsupported
            "document" -> R.string.qa_document_error
            else -> R.string.summary_request_error
        }
        return message(resource) + (failure?.document?.let { ": $it" } ?: "")
    }

    fun deleteDocument(document: DocumentEntity) {
        val user = _currentUser.value ?: return
        if (document.userId != user.userId) return
        qaCancellation.cancelAll()
        indexJobs.remove(document.documentId)?.cancel()
        if (_summaryState.value.document?.documentId == document.documentId) {
            dismissSummary()
        }
        work.launch {
            try {
                repository.deleteDocument(document)
                if (_selectedDocumentId.value == document.documentId) {
                    _selectedDocumentId.value = null
                }
                messages.show(message(R.string.document_deleted, document.fileName))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                messages.show(message(R.string.delete_failed, e.localizedMessage ?: message(R.string.unknown_error)))
            }
        }
    }


    private fun resetSession() {
        _userDocuments.value = emptyList()
        _selectedDocumentWithChunks.value = null
        summaryJob?.cancel()
        summaryJob = null
        _summaryState.value = DocumentSummaryUiState()
        work.coroutineContext.cancelChildren()
        uploadJobs.toList().forEach { it.cancel() }
        uploadJobs.clear()
        val jobs = indexJobs.values.toList()
        indexJobs.clear()
        jobs.forEach { it.cancel() }
        _selectedDocumentId.value = null
    }

    private val resetSubscription = session.onReset(::resetSession)
    init { observeSessionData() }

    override fun onCleared() {
        resetSubscription.close()
        super.onCleared()
    }
}
