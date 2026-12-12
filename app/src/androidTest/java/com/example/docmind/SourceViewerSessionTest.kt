package com.example.docmind

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.entity.UserEntity
import com.example.docmind.model.local.entity.MessageCitationEntity
import com.example.docmind.model.session.UserSession
import com.example.docmind.model.source.CitationResolution
import com.example.docmind.viewmodel.SourceViewerState
import com.example.docmind.viewmodel.SourceViewerViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SourceViewerSessionTest {
    @Test fun latestTapWinsAndLogoutClearsEvenUncooperativeResolver() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val session = UserSession({}, {})
        instrumentation.runOnMainSync { session.signIn(UserEntity(userId = 1, fullName = "User",
            email = "session@test", passwordHash = "x", createdAt = "now")) }
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        lateinit var model: SourceViewerViewModel
        instrumentation.runOnMainSync {
            model = SourceViewerViewModel({ id ->
                if (id == 1L) withContext(NonCancellable) {
                    entered.complete(Unit)
                    release.await()
                    finished.complete(Unit)
                }
                CitationResolution.DeletedDocument(MessageCitationEntity(citationId = id, messageId = id,
                    ordinal = 1, documentId = null, labelSnapshot = "Source", evidenceText = "Evidence",
                    sourceFingerprint = null, sourceVersion = null, locatorVersion = null, locatorPayload = null))
            }, session)
            model.open(1, 1)
        }
        withTimeout(5000) { entered.await() }
        instrumentation.runOnMainSync { model.open(2, 2) }
        withTimeout(5000) {
            model.state.first { it is SourceViewerState.Resolved && it.route.citationId == 2L }
        }
        release.complete(Unit)
        withTimeout(5000) { finished.await() }
        instrumentation.runOnMainSync { assertEquals(2L, (model.state.value as SourceViewerState.Resolved).route.citationId) }
        instrumentation.runOnMainSync { model.open(99, 2) }
        val denied = withTimeout(5000) { model.state.first { it is SourceViewerState.Resolved && it.route.messageId == 99L } }
        assertEquals(CitationResolution.AccessDenied, (denied as SourceViewerState.Resolved).resolution)
        instrumentation.runOnMainSync { session.logout() }
        assertEquals(SourceViewerState.Hidden, model.state.value)
    }
}
