package com.example.docmind.di

import com.example.docmind.viewmodel.ChatViewModel
import com.example.docmind.viewmodel.DocMindViewModel
import com.example.docmind.viewmodel.DocumentsViewModel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import com.example.docmind.di.DocMindContainer

class DocMindViewModelFactory(application: Application) : ViewModelProvider.Factory {
    private val dependencies = DocMindContainer.getInstance(application)

    override fun <T : ViewModel> create(modelClass: Class<T>, extras: androidx.lifecycle.viewmodel.CreationExtras): T {
        if (modelClass == ChatViewModel::class.java || modelClass == com.example.docmind.viewmodel.QuizViewModel::class.java) {
            val handle = if (extras[androidx.lifecycle.SAVED_STATE_REGISTRY_OWNER_KEY] != null &&
                extras[androidx.lifecycle.VIEW_MODEL_STORE_OWNER_KEY] != null) extras.createSavedStateHandle()
                else androidx.lifecycle.SavedStateHandle()
            @Suppress("UNCHECKED_CAST")
            return with(dependencies) {
                if (modelClass == com.example.docmind.viewmodel.QuizViewModel::class.java)
                    com.example.docmind.viewmodel.QuizViewModel(repository, quizRepository, quizService, session, messages, handle) as T
                else ChatViewModel(repository, qaService, session, messages, qaCancellation, handle) as T
            }
        }
        return create(modelClass)
    }

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val instance: ViewModel = with(dependencies) {
            when (modelClass) {
                DocMindViewModel::class.java -> DocMindViewModel(repository, sessionManager, session, messages, avatarStorage)
                ChatViewModel::class.java -> ChatViewModel(repository, qaService, session, messages, qaCancellation)
                com.example.docmind.viewmodel.QuizViewModel::class.java ->
                    com.example.docmind.viewmodel.QuizViewModel(repository, quizRepository, quizService, session, messages)
                DocumentsViewModel::class.java -> DocumentsViewModel(repository, indexer, session, messages, qaCancellation, summaryService)
                com.example.docmind.viewmodel.DocumentGroupsViewModel::class.java ->
                    com.example.docmind.viewmodel.DocumentGroupsViewModel(documentGroupRepository, session, messages)
                com.example.docmind.viewmodel.SourceViewerViewModel::class.java ->
                    com.example.docmind.viewmodel.SourceViewerViewModel(citationResolver::resolve, session)
                else -> throw IllegalArgumentException("Unknown ViewModel: ${modelClass.name}")
            }
        }
        @Suppress("UNCHECKED_CAST")
        return instance as T
    }
}
