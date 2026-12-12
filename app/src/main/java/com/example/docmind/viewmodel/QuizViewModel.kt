package com.example.docmind.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.docmind.R
import com.example.docmind.model.local.entity.DocumentEntity
import com.example.docmind.model.qa.DocumentQuizService
import com.example.docmind.model.qa.QaFailure
import com.example.docmind.model.quiz.QuizAttempt
import com.example.docmind.model.repository.DocMindRepository
import com.example.docmind.model.repository.QuizRepository
import com.example.docmind.model.session.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class QuizUiState(
    val documentId: Long? = null,
    val documentName: String = "",
    val questionCount: Int = 5,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val attempt: QuizAttempt? = null,
    val history: List<QuizAttempt> = emptyList(),
    val error: String? = null,
    val documentIds: List<Long> = emptyList()
)

class QuizViewModel(
    private val documents: DocMindRepository,
    private val quizzes: QuizRepository,
    private val generator: DocumentQuizService,
    private val session: UserSession,
    private val messages: UiMessages,
    private val savedState: SavedStateHandle = SavedStateHandle()
) : ViewModel() {
    private val mutableState = MutableStateFlow(QuizUiState())
    val state = mutableState.asStateFlow()
    private var operation: Job? = null
    private var operationToken = 0L

    private val resetSubscription = session.onReset {
        operationToken++
        operation?.cancel()
        operation = null
        mutableState.value = QuizUiState()
        if (session.currentUser.value != null) clearSavedSelection()
    }

    init {
        viewModelScope.launch {
            session.identity.collect { identity ->
                if (identity.userId != null && mutableState.value.documentId == null &&
                    savedState.get<Long>("quiz.owner") == identity.userId) {
                    val ids = savedState.get<LongArray>("quiz.documents")?.toList()
                        ?: savedState.get<Long>("quiz.document")?.let { listOf(it) }.orEmpty()
                    if (ids.isNotEmpty()) {
                        val count = savedState.get<Int>("quiz.count")?.takeIf { it in 1..50 } ?: 5
                        mutableState.value = QuizUiState(documentId = ids.first(), documentIds = ids, questionCount = count)
                        load(ids, savedState["quiz.attempt"])
                    }
                }
            }
        }
    }

    fun open(document: DocumentEntity) {
        selectDocuments(listOf(document), 5) ?: return
        load(listOf(document.documentId), null)
    }

    fun startFromChat(document: DocumentEntity, questionCount: Int) =
        startFromChat(listOf(document), questionCount)

    fun startFromChat(selected: List<DocumentEntity>, questionCount: Int) {
        selectDocuments(selected, questionCount) ?: return
        generate()
    }

    private fun selectDocuments(selected: List<DocumentEntity>, count: Int): List<Long>? {
        val userId = session.currentUser.value?.userId ?: return null
        if (mutableState.value.saving || count !in 1..50 || selected.isEmpty() ||
            selected.size > 10 || selected.any { it.userId != userId }) return null
        val canonical = selected.distinctBy { it.documentId }.sortedBy { it.documentId }
        val ids = canonical.map { it.documentId }
        operationToken++
        operation?.cancel()
        savedState["quiz.owner"] = userId
        savedState["quiz.document"] = ids.first()
        savedState["quiz.documents"] = ids.toLongArray()
        savedState["quiz.count"] = count
        savedState.remove<Long>("quiz.attempt")
        mutableState.value = QuizUiState(documentId = ids.first(),
            documentName = canonical.joinToString("\n") { it.fileName }, questionCount = count, documentIds = ids)
        return ids
    }

    private fun sourceIds(state: QuizUiState = mutableState.value): List<Long> =
        state.documentIds.ifEmpty { state.documentId?.let { listOf(it) }.orEmpty() }

    private fun attemptIds(attempt: QuizAttempt): List<Long> =
        attempt.sources.map { it.documentId }.ifEmpty { listOf(attempt.documentId) }.sorted()

    private fun load(ids: List<Long>, attemptId: Long?) {
        runOperation(ids, loading = true) { userId, generation, token ->
            val selected = ids.map { documents.ownedDocument(userId, it) }
            val history = quizzes.list(userId, ids)
            val attempt = attemptId?.let { quizzes.get(userId, it) }
            require(attempt == null || attemptIds(attempt) == ids)
            ensureCurrent(userId, generation, ids, token)
            mutableState.value = mutableState.value.copy(
                documentName = selected.joinToString("\n") { it.fileName },
                history = history, attempt = attempt, loading = false
            )
        }
    }

    fun selectCount(count: Int) {
        if (count in 1..50 && !mutableState.value.loading && !mutableState.value.saving) {
            savedState["quiz.count"] = count
            mutableState.value = mutableState.value.copy(questionCount = count, error = null)
        }
    }

    fun generate() {
        val current = mutableState.value
        val ids = sourceIds(current)
        if (ids.isEmpty() || current.loading || current.saving) return
        runOperation(ids, loading = true) { userId, generation, token ->
            val attempt = generator.generate(userId, ids, current.questionCount, messages.preferredLanguageTag())
            val history = quizzes.list(userId, ids)
            ensureCurrent(userId, generation, ids, token)
            savedState["quiz.attempt"] = attempt.id
            mutableState.value = mutableState.value.copy(loading = false, attempt = attempt, history = history)
        }
    }

    fun openAttempt(attemptId: Long) {
        val current = mutableState.value
        val ids = sourceIds(current)
        if (ids.isEmpty() || current.loading || current.saving) return
        savedState["quiz.attempt"] = attemptId
        load(ids, attemptId)
    }

    fun selectAnswer(questionIndex: Int, optionIndex: Int) {
        val current = mutableState.value
        val ids = sourceIds(current)
        val attempt = current.attempt ?: return
        if (current.loading || current.saving || attempt.submittedAt != null) return
        runOperation(ids, loading = false) { userId, generation, token ->
            val saved = quizzes.answer(userId, attempt.id, questionIndex, optionIndex)
            ensureCurrent(userId, generation, ids, token)
            mutableState.value = mutableState.value.copy(saving = false, attempt = saved)
        }
    }

    fun submit() {
        val current = mutableState.value
        val ids = sourceIds(current)
        val attempt = current.attempt ?: return
        if (current.loading || current.saving || attempt.submittedAt != null || attempt.answers.any { it == null }) return
        runOperation(ids, loading = false) { userId, generation, token ->
            val submitted = quizzes.submit(userId, attempt.id)
            val history = quizzes.list(userId, ids)
            ensureCurrent(userId, generation, ids, token)
            mutableState.value = mutableState.value.copy(saving = false, attempt = submitted, history = history)
        }
    }

    fun showHistory() {
        val current = mutableState.value
        val ids = sourceIds(current)
        if (ids.isEmpty() || current.loading || current.saving) return
        savedState.remove<Long>("quiz.attempt")
        mutableState.value = current.copy(attempt = null, error = null)
        load(ids, null)
    }

    fun dismiss() {
        if (mutableState.value.saving) return
        operationToken++
        operation?.cancel()
        operation = null
        mutableState.value = QuizUiState()
        clearSavedSelection()
    }

    private fun clearSavedSelection() {
        savedState.remove<Long>("quiz.owner")
        savedState.remove<Long>("quiz.document")
        savedState.remove<LongArray>("quiz.documents")
        savedState.remove<Int>("quiz.count")
        savedState.remove<Long>("quiz.attempt")
    }

    private suspend fun ensureCurrent(userId: Long, generation: Long, ids: List<Long>, token: Long) {
        currentCoroutineContext().ensureActive()
        if (!session.isCurrent(userId, generation) || sourceIds() != ids || operationToken != token) {
            throw CancellationException("Quiz selection changed")
        }
    }

    private fun runOperation(ids: List<Long>, loading: Boolean, block: suspend (Long, Long, Long) -> Unit) {
        val userId = session.currentUser.value?.userId ?: return
        val generation = session.generation
        operation?.cancel()
        val token = ++operationToken
        mutableState.value = mutableState.value.copy(
            documentId = ids.first(), documentIds = ids, loading = loading, saving = !loading, error = null)
        operation = viewModelScope.launch {
            try {
                block(userId, generation, token)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (session.isCurrent(userId, generation) && sourceIds() == ids && operationToken == token) {
                    val resource = when ((error as? QaFailure)?.code) {
                        "configuration" -> R.string.qa_configuration
                        "quota" -> R.string.qa_quota
                        "empty" -> R.string.qa_empty_document
                        "large" -> R.string.summary_large_document
                        "unsupported" -> R.string.summary_unsupported
                        "quiz_changed" -> R.string.quiz_source_changed
                        "response" -> R.string.quiz_response_error
                        "quiz_insufficient" -> R.string.quiz_insufficient
                        "quiz_timeout" -> R.string.quiz_timeout
                        "quiz_count_sources" -> R.string.quiz_count_sources
                        "quiz_sources_limit" -> R.string.quiz_sources_limit
                        "quiz_count" -> R.string.chat_quiz_count_error
                        else -> R.string.quiz_request_error
                    }
                    mutableState.value = mutableState.value.copy(loading = false, saving = false, error = messages.text(resource))
                }
            }
        }
    }

    override fun onCleared() {
        resetSubscription.close()
        operation?.cancel()
        super.onCleared()
    }
}
