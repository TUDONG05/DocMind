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

data class ChatQuizLaunchRequest(
    val conversationId: Long,
    val documents: List<DocumentEntity>,
    val questionCount: Int,
    val userId: Long,
    val generation: Long,
    val scopeRevision: Long,
    val scopeDocumentIds: Set<Long> = documents.map { it.documentId }.toSet()
)

class ChatViewModel(
    private val repository: DocMindRepository,
    private val qaService: DocumentQaService,
    private val session: UserSession,
    private val messages: UiMessages,
    private val qaCancellation: QaCancellation,
    private val savedState: androidx.lifecycle.SavedStateHandle = androidx.lifecycle.SavedStateHandle()
) : ViewModel() {
    private val _currentUser get() = session.currentUser
    private val sessionGeneration get() = session.generation
    private val work = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
    private fun message(id: Int, vararg args: Any) = messages.text(id, *args)
    private var createConversationJob: Job? = null
    private var scopeJob: Job? = null
    private var quizSelectionToken = 0L
    private val mutableQuizRequest = MutableStateFlow<ChatQuizLaunchRequest?>(null)
    val quizRequest = mutableQuizRequest.asStateFlow()
    private val qaCoordinator = QaRequestCoordinator(work,
        run = { conversationId, question, retryId, onQuestion, onProgress ->
            val user = _currentUser.value ?: throw QaFailure("configuration")
            if (ChatQuizRequest.matches(question)) {
                prepareQuizRequest(user.userId, conversationId, question, retryId, onQuestion, onProgress)
            } else qaService.ask(user.userId, conversationId, question, retryId,
                message(R.string.qa_sources), message(R.string.qa_no_evidence), onQuestion, onProgress,
                language = messages.preferredLanguageTag(),
                summaryTitle = message(R.string.summary_overview_title),
                keyPointsTitle = message(R.string.summary_key_points_title),
                chooseSummaryDocument = message(R.string.chat_summary_choose_document))
            Unit
        },
        errorMessage = { error -> qaErrorMessage(error) })
    val qaStates: StateFlow<Map<Long, QaUiState>> = qaCoordinator.states

    private fun cancelQa() {
        dismissQuizRequest()
        qaCoordinator.cancelAll()
    }

    // Conversations belonging to the logged-in user
    private val _userConversations = MutableStateFlow<List<ConversationEntity>>(emptyList())
    val userConversations = _userConversations.asStateFlow()

    // Active conversation view
    private val _selectedConversationId = MutableStateFlow<Long?>(null)
    val selectedConversationId: StateFlow<Long?> = _selectedConversationId.asStateFlow()

    private val _selectedConversationDetails = MutableStateFlow<CompleteConversation?>(null)
    val selectedConversationDetails = _selectedConversationDetails.asStateFlow()

    private val _selectedCitations = MutableStateFlow<List<MessageCitationEntity>>(emptyList())
    val selectedCitations = _selectedCitations.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeSessionData() {
        viewModelScope.launch {
            session.identity.flatMapLatest { identity ->
                val userId = identity.userId
                if (userId != null) repository.getConversationsByUserId(userId).map { identity to it }
                else flowOf(identity to emptyList())
            }.collect { (identity, items) ->
                if (identity.generation == session.generation) _userConversations.value = items
            }
        }
        viewModelScope.launch {
            combine(session.identity, _selectedConversationId) { identity, id -> identity to id }
                .flatMapLatest { (identity, id) ->
                    if (id != null && identity.userId != null) repository.getCompleteConversation(id).map { detail ->
                        Triple(identity, id, detail?.takeIf { it.conversation.userId == identity.userId })
                    } else flowOf(Triple(identity, id, null))
                }.collect { (identity, id, detail) ->
                    if (identity.generation == session.generation && _selectedConversationId.value == id)
                        _selectedConversationDetails.value = detail
                }
        }
    }

    fun selectConversation(id: Long?) {
        dismissQuizRequest()
        savedState["chat.owner"] = session.currentUser.value?.userId
        savedState["chat.conversation"] = id
        _selectedCitations.value = emptyList()
        _selectedConversationDetails.value = null
        _selectedConversationId.value = id
    }

    // --- Conversation & Chat Actions ---

    fun renameConversation(conversationId: Long, title: String) {
        val user = _currentUser.value ?: return
        val generation = sessionGeneration
        work.launch {
            try {
                repository.renameConversation(user.userId, conversationId, title)
                if (generation == sessionGeneration && _currentUser.value?.userId == user.userId)
                    messages.show(message(R.string.conversation_renamed))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (generation == sessionGeneration && _currentUser.value?.userId == user.userId)
                    messages.show(message(R.string.conversation_rename_failed))
            }
        }
    }

    fun createConversation(onCreated: (Long) -> Unit = {}) {
        val user = _currentUser.value ?: return
        if (createConversationJob?.isActive == true) return
        val generation = sessionGeneration
        lateinit var job: Job
        job = work.launch(start = CoroutineStart.LAZY) {
            try {
                val convId = repository.createQaConversation(user.userId, message(R.string.new_conversation))

                // Initial greeting message from assistant
                repository.insertMessage(
                    MessageEntity(
                        conversationId = convId,
                        role = "assistant",
                        content = message(R.string.assistant_greeting),
                        createdAt = System.currentTimeMillis()
                    )
                )

                coroutineContext.ensureActive()
                if (_currentUser.value?.userId == user.userId && generation == sessionGeneration) {
                    selectConversation(convId)
                    messages.show(message(R.string.conversation_created))
                    onCreated(convId)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (generation == sessionGeneration) {
                    messages.show(message(R.string.conversation_failed, e.localizedMessage ?: message(R.string.unknown_error)))
                }
            } finally {
                if (createConversationJob === job) createConversationJob = null
            }
        }
        createConversationJob = job
        job.start()
    }

    private val _scopeSaving = MutableStateFlow(false)
    val scopeSaving = _scopeSaving.asStateFlow()
    private val _scopeError = MutableStateFlow<String?>(null)
    val scopeError = _scopeError.asStateFlow()

    fun clearScopeError() { _scopeError.value = null }

    fun updateConversationScope(conversationId: Long, allDocuments: Boolean, documentIds: List<Long>, onSaved: () -> Unit) {
        val user = _currentUser.value ?: return
        if (_scopeSaving.value || qaStates.value[conversationId]?.busy == true) return
        dismissQuizRequest()
        _scopeSaving.value = true
        _scopeError.value = null
        val generation = sessionGeneration
        lateinit var job: Job
        job = work.launch(start = CoroutineStart.LAZY) {
            try {
                qaCoordinator.cancel(conversationId)
                repository.updateQaScope(user.userId, conversationId, allDocuments, documentIds)
                if (generation == sessionGeneration && _currentUser.value?.userId == user.userId) onSaved()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (generation == sessionGeneration) _scopeError.value = message(R.string.qa_scope_save_failed)
            } finally {
                if (scopeJob === job) {
                    _scopeSaving.value = false
                    scopeJob = null
                }
            }
        }
        scopeJob = job
        job.start()
    }

    fun sendMessage(conversationId: Long, content: String) {
        if (_scopeSaving.value) return
        startQa(conversationId, content.trim(), null)
    }

    fun retryQa(conversationId: Long) {
        val pending = qaStates.value[conversationId]
        if (pending?.pendingQuestion != null) {
            startQa(conversationId, pending.pendingQuestion, pending.questionId)
            return
        }
        val detail = selectedConversationDetails.value
        if (detail?.conversation?.conversationId != conversationId) return
        val last = detail.messages.maxByOrNull { it.messageId } ?: return
        if (last.role == "user") startQa(conversationId, last.content, last.messageId)
    }

    fun dismissQuizRequest() {
        quizSelectionToken++
        mutableQuizRequest.value = null
    }

    private suspend fun prepareQuizRequest(
        userId: Long, conversationId: Long, question: String, retryId: Long?,
        onQuestion: (Long) -> Unit, onProgress: (Boolean) -> Unit
    ) {
        val requestToken = quizSelectionToken
        val generation = sessionGeneration
        val count = ChatQuizRequest.questionCount(question)
        val context = repository.qaContext(userId, conversationId, includeUnindexed = true)
        if (context.documents.isEmpty()) throw QaFailure("summary_documents")
        val preferred = ChatSummaryRequest.select(question, context.documents)
        if (preferred.isEmpty() && Regex("\\S+\\.(pdf|docx|xlsx|txt|md)\\b", RegexOption.IGNORE_CASE).containsMatchIn(question)) {
            throw QaFailure("quiz_document")
        }
        val candidates = preferred.ifEmpty { context.documents }.distinctBy { it.documentId }
        if (candidates.size > 10) throw QaFailure("quiz_sources_limit")
        if (count < candidates.size) throw QaFailure("quiz_count_sources")
        val questionId = repository.beginQaQuestion(userId, conversationId, question, retryId,
            context.conversation.scopeRevision)
        onQuestion(questionId)
        onProgress(false)
        repository.completeQaAnswer(userId, conversationId, questionId, message(R.string.chat_quiz_ready),
            expectedScopeRevision = context.conversation.scopeRevision,
            expectedDocumentIds = candidates.map { it.documentId }.toSet(), includeUnindexed = true)
        currentCoroutineContext().ensureActive()
        if (session.isCurrent(userId, generation) && _selectedConversationId.value == conversationId &&
            requestToken == quizSelectionToken) {
            quizSelectionToken++
            mutableQuizRequest.value = ChatQuizLaunchRequest(conversationId, candidates, count, userId,
                generation, context.conversation.scopeRevision, context.documents.map { it.documentId }.toSet())
        }
    }

    fun chooseQuizDocument(documentId: Long, onChosen: (DocumentEntity, Int) -> Unit) {
        if (mutableQuizRequest.value?.documents?.none { it.documentId == documentId } != false) return
        launchQuiz { documents, count ->
            onChosen(documents.single { it.documentId == documentId }, count)
        }
    }

    fun launchQuiz(onChosen: (List<DocumentEntity>, Int) -> Unit) {
        val request = mutableQuizRequest.value ?: return
        if (_scopeSaving.value) return
        val selectionToken = ++quizSelectionToken
        mutableQuizRequest.value = null
        work.launch {
            try {
                val context = repository.qaContext(request.userId, request.conversationId, includeUnindexed = true)
                if (context.documents.map { it.documentId }.toSet() != request.scopeDocumentIds) return@launch
                val documents = request.documents.map { requested ->
                    context.documents.singleOrNull { it.documentId == requested.documentId } ?: return@launch
                }
                if (documents.isEmpty()) return@launch
                coroutineContext.ensureActive()
                if (session.isCurrent(request.userId, request.generation) &&
                    _selectedConversationId.value == request.conversationId &&
                    selectionToken == quizSelectionToken && !_scopeSaving.value &&
                    context.conversation.scopeRevision == request.scopeRevision) {
                    onChosen(documents, request.questionCount)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (session.isCurrent(request.userId, request.generation))
                    messages.show(message(R.string.quiz_request_error))
            }
        }
    }

    private fun startQa(conversationId: Long, question: String, retryId: Long?) {
        dismissQuizRequest()
        if (_currentUser.value != null) qaCoordinator.start(conversationId, question, retryId)
    }

    private fun qaErrorMessage(error: Throwable): String {
        val failure = error as? QaFailure
        val resource = when (failure?.code) {
            "quiz_document" -> R.string.chat_quiz_document_error
            "quiz_count" -> R.string.chat_quiz_count_error
            "quiz_count_sources" -> R.string.quiz_count_sources
            "quiz_sources_limit" -> R.string.quiz_sources_limit
            "summary_large" -> R.string.summary_large_document
            "summary_unsupported" -> R.string.summary_unsupported
            "summary_documents" -> R.string.chat_summary_no_documents
            "summary_limit" -> R.string.chat_summary_limit
            "reindex" -> R.string.qa_reindex_required
            "configuration" -> R.string.qa_configuration
            "quota" -> R.string.qa_quota
            "empty" -> R.string.qa_empty_document
            "large" -> R.string.qa_large_document
            "unsupported" -> R.string.qa_unsupported
            "documents" -> R.string.qa_scope_no_documents
            "document" -> R.string.qa_document_error
            else -> R.string.qa_request_error
        }
        return message(resource) + (failure?.document?.let { ": $it" } ?: "")
    }

    fun deleteConversation(conversation: ConversationEntity) {
        if (_currentUser.value?.userId != conversation.userId) return
        qaCoordinator.cancel(conversation.conversationId)
        work.launch {
            try {
                repository.deleteConversation(conversation)
                if (_selectedConversationId.value == conversation.conversationId) {
                    selectConversation(null)
                }
                messages.show(message(R.string.conversation_deleted))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                messages.show(message(R.string.delete_failed, e.localizedMessage ?: message(R.string.unknown_error)))
            }
        }
    }
    private fun resetSession() {
        dismissQuizRequest()
        if (session.currentUser.value != null) {
            savedState.remove<Long>("chat.owner")
            savedState.remove<Long>("chat.conversation")
        }
        _selectedCitations.value = emptyList()
        _userConversations.value = emptyList()
        _selectedConversationDetails.value = null
        work.coroutineContext.cancelChildren()
        createConversationJob?.cancel()
        createConversationJob = null
        scopeJob?.cancel()
        scopeJob = null
        _scopeSaving.value = false
        _scopeError.value = null
        cancelQa()
        _selectedConversationId.value = null
    }

    private val resetSubscription = session.onReset(::resetSession)
    init {
        viewModelScope.launch {
            session.identity.collect { identity ->
                val owner = savedState.get<Long>("chat.owner")
                if (_selectedConversationId.value == null && identity.userId != null && owner == identity.userId) {
                    _selectedConversationId.value = savedState["chat.conversation"]
                }
            }
        }
        observeSessionData()
        observeCitations()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeCitations() {
        viewModelScope.launch {
            combine(session.identity, _selectedConversationId, _selectedConversationDetails) { identity, id, detail ->
                Triple(identity, id, detail)
            }.flatMapLatest { (identity, id, detail) ->
                    if (id != null && identity.userId != null &&
                        detail?.conversation?.conversationId == id &&
                        detail.conversation.userId == identity.userId) {
                        repository.getCitationsByConversationId(id).map { Triple(identity, id, it) }
                    } else flowOf(Triple(identity, id, emptyList()))
                }.collect { (identity, id, citations) ->
                    if (identity.generation == session.generation &&
                        _selectedConversationId.value == id &&
                        _selectedConversationDetails.value?.conversation?.userId == identity.userId) {
                        _selectedCitations.value = citations
                    }
                }
        }
    }
    private val qaSubscription = qaCancellation.register(::cancelQa)

    override fun onCleared() {
        resetSubscription.close()
        qaSubscription.close()
        cancelQa()
        super.onCleared()
    }
}
