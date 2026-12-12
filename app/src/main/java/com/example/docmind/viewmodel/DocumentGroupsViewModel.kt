package com.example.docmind.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.docmind.R
import com.example.docmind.model.local.relation.DocumentGroupWithDocuments
import com.example.docmind.model.repository.DocumentGroupRepository
import com.example.docmind.model.session.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class DocumentGroupsViewModel(
    private val repository: DocumentGroupRepository,
    private val session: UserSession,
    private val messages: UiMessages
) : ViewModel() {
    private val work = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
    private val mutableGroups = MutableStateFlow<List<DocumentGroupWithDocuments>>(emptyList())
    val groups = mutableGroups.asStateFlow()
    private val mutableSaving = MutableStateFlow(false)
    val saving = mutableSaving.asStateFlow()
    private val mutableError = MutableStateFlow<String?>(null)
    val error = mutableError.asStateFlow()
    private var operationToken = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeGroups() {
        viewModelScope.launch {
            session.identity.flatMapLatest { identity ->
                identity.userId?.let { userId ->
                    repository.observeGroups(userId).map { identity to it }
                } ?: flowOf(identity to emptyList())
            }.collect { (identity, groups) ->
                if (identity.generation == session.generation) mutableGroups.value = groups
            }
        }
    }

    fun clearError() {
        mutableError.value = null
    }

    fun createGroup(name: String, documentIds: List<Long>, onSaved: () -> Unit) {
        mutate(onSaved) { userId -> repository.createGroup(userId, name, documentIds) }
    }

    fun renameGroup(groupId: Long, name: String, onSaved: () -> Unit) {
        mutate(onSaved) { userId -> repository.renameGroup(userId, groupId, name) }
    }

    fun addDocuments(groupId: Long, documentIds: List<Long>, onSaved: () -> Unit) {
        mutate(onSaved) { userId -> repository.addDocuments(userId, groupId, documentIds) }
    }

    fun removeDocuments(groupId: Long, documentIds: List<Long>, onSaved: () -> Unit) {
        mutate(onSaved) { userId -> repository.removeDocuments(userId, groupId, documentIds) }
    }

    fun deleteGroup(groupId: Long, onSaved: () -> Unit) {
        mutate(onSaved) { userId -> repository.deleteGroup(userId, groupId) }
    }

    private fun mutate(onSaved: () -> Unit, action: suspend (Long) -> Unit) {
        val userId = session.currentUser.value?.userId ?: return
        if (mutableSaving.value) return
        val generation = session.generation
        val token = ++operationToken
        mutableSaving.value = true
        mutableError.value = null
        work.launch {
            try {
                if (!session.isCurrent(userId, generation)) return@launch
                action(userId)
                coroutineContext.ensureActive()
                if (session.isCurrent(userId, generation) && operationToken == token) onSaved()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (session.isCurrent(userId, generation) && operationToken == token) {
                    mutableError.value = messages.text(R.string.group_action_failed)
                }
            } finally {
                if (operationToken == token) mutableSaving.value = false
            }
        }
    }

    private fun resetSession() {
        operationToken++
        work.coroutineContext.cancelChildren()
        mutableGroups.value = emptyList()
        mutableSaving.value = false
        mutableError.value = null
    }

    private val resetSubscription = session.onReset(::resetSession)

    init {
        observeGroups()
    }

    override fun onCleared() {
        resetSubscription.close()
        super.onCleared()
    }
}
