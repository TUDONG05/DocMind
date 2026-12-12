package com.example.docmind.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.docmind.model.session.UserSession
import com.example.docmind.model.source.CitationResolution
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CitationRoute(val messageId: Long, val citationId: Long)

sealed interface SourceViewerState {
    data object Hidden : SourceViewerState
    data class Loading(val route: CitationRoute) : SourceViewerState
    data class Resolved(val route: CitationRoute, val resolution: CitationResolution) : SourceViewerState
    data class Failed(val route: CitationRoute) : SourceViewerState
}

class SourceViewerViewModel(
    private val resolveCitation: suspend (Long) -> CitationResolution,
    private val session: UserSession
) : ViewModel() {
    private val mutableState = MutableStateFlow<SourceViewerState>(SourceViewerState.Hidden)
    val state = mutableState.asStateFlow()
    private var resolveJob: Job? = null
    private var requestGeneration = 0L
    private val resetSubscription = session.onReset(::dismiss)

    fun open(messageId: Long, citationId: Long) {
        resolveJob?.cancel()
        val request = ++requestGeneration
        val userId = session.currentUser.value?.userId ?: run {
            mutableState.value = SourceViewerState.Hidden
            return
        }
        val generation = session.generation
        val route = CitationRoute(messageId, citationId)
        mutableState.value = SourceViewerState.Loading(route)
        resolveJob = viewModelScope.launch {
            try {
                val result = resolveCitation(citationId)
                coroutineContext.ensureActive()
                if (request != requestGeneration || !session.isCurrent(userId, generation)) return@launch
                val resolvedMessageId = when (result) {
                    is CitationResolution.Ready -> result.citation.messageId
                    is CitationResolution.DeletedDocument -> result.citation.messageId
                    is CitationResolution.MissingFile -> result.citation.messageId
                    is CitationResolution.StaleSource -> result.citation.messageId
                    is CitationResolution.UnsupportedLocator -> result.citation.messageId
                    is CitationResolution.NoExactLocation -> result.citation.messageId
                    CitationResolution.AccessDenied -> null
                }
                mutableState.value = SourceViewerState.Resolved(route,
                    if (resolvedMessageId == messageId) result else CitationResolution.AccessDenied)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (request == requestGeneration && session.isCurrent(userId, generation)) {
                    mutableState.value = SourceViewerState.Failed(route)
                }
            }
        }
    }

    fun retry() {
        val route = when (val current = state.value) {
            is SourceViewerState.Failed -> current.route
            is SourceViewerState.Resolved -> current.route
            else -> return
        }
        open(route.messageId, route.citationId)
    }

    fun dismiss() {
        requestGeneration++
        resolveJob?.cancel()
        resolveJob = null
        mutableState.value = SourceViewerState.Hidden
    }

    override fun onCleared() {
        resetSubscription.close()
        dismiss()
        super.onCleared()
    }
}
