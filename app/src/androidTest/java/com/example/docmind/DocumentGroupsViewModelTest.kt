package com.example.docmind

import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.docmind.model.local.DocMindDatabase
import com.example.docmind.model.local.entity.UserEntity
import com.example.docmind.model.repository.DocumentGroupRepository
import com.example.docmind.model.session.UserSession
import com.example.docmind.viewmodel.DocumentGroupsViewModel
import com.example.docmind.viewmodel.UiMessages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DocumentGroupsViewModelTest {
    @Test fun logoutAndAccountSwitchClearGroupsSynchronouslyAndObserveOnlyTheNewAccount() = runBlocking {
        fixture { _, repository, session, viewModel, owner, other ->
            val ownerGroup = repository.createGroup(owner.userId, "Owner group", emptyList())
            val otherGroup = repository.createGroup(other.userId, "Other group", emptyList())
            main { session.signIn(owner) }
            withTimeout(5_000) { viewModel.groups.first { it.map { entry -> entry.group.groupId } == listOf(ownerGroup) } }
            main {
                session.logout()
                assertTrue(viewModel.groups.value.isEmpty())
                assertFalse(viewModel.saving.value)
                assertNull(viewModel.error.value)
                session.signIn(other)
                assertTrue(viewModel.groups.value.isEmpty())
            }
            withTimeout(5_000) { viewModel.groups.first { it.map { entry -> entry.group.groupId } == listOf(otherGroup) } }
            assertTrue(viewModel.groups.value.all { it.group.userId == other.userId })
            main {
                session.signIn(owner)
                assertTrue(viewModel.groups.value.isEmpty())
            }
            withTimeout(5_000) { viewModel.groups.first { it.map { entry -> entry.group.groupId } == listOf(ownerGroup) } }
            assertTrue(viewModel.groups.value.all { it.group.userId == owner.userId })
        }
    }

    @Test fun accountSwitchCancelsQueuedMutationAndSuppressesItsCallbackAndOldAccountInsert() = runBlocking {
        fixture { database, repository, session, viewModel, owner, other ->
            val ownerGroup = repository.createGroup(owner.userId, "Owner group", emptyList())
            val otherGroup = repository.createGroup(other.userId, "Other group", emptyList())
            main { session.signIn(owner) }
            withTimeout(5_000) { viewModel.groups.first { it.any { entry -> entry.group.groupId == ownerGroup } } }
            coroutineScope {
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val holdingTransaction = launch(Dispatchers.IO) {
                    database.withTransaction {
                        entered.complete(Unit)
                        release.await()
                    }
                }
                var oldCallbacks = 0
                try {
                    withTimeout(5_000) { entered.await() }
                    main {
                        viewModel.createGroup("Must not be saved", emptyList()) { oldCallbacks++ }
                        assertTrue(viewModel.saving.value)
                        session.signIn(other)
                        assertFalse(viewModel.saving.value)
                        assertNull(viewModel.error.value)
                        assertTrue(viewModel.groups.value.isEmpty())
                    }
                } finally {
                    release.complete(Unit)
                }
                withTimeout(5_000) {
                    holdingTransaction.join()
                    viewModel.groups.first { it.map { entry -> entry.group.groupId } == listOf(otherGroup) }
                }
                assertEquals(0, oldCallbacks)
                assertEquals(listOf(ownerGroup), repository.observeGroups(owner.userId).first().map { it.group.groupId })
                val newSaved = CompletableDeferred<Unit>()
                main { viewModel.createGroup("New account group", emptyList()) { newSaved.complete(Unit) } }
                withTimeout(5_000) {
                    newSaved.await()
                    viewModel.saving.first { !it }
                    viewModel.groups.first { it.size == 2 }
                }
                assertEquals(0, oldCallbacks)
                assertTrue(viewModel.groups.value.all { it.group.userId == other.userId })
                assertEquals(listOf(ownerGroup), repository.observeGroups(owner.userId).first().map { it.group.groupId })
            }
        }
    }

    @Test fun invalidNamesDoNotWriteOrCallBackAndErrorsClearExplicitlyAndOnLogout() = runBlocking {
        fixture { _, repository, session, viewModel, owner, _ ->
            val existing = repository.createGroup(owner.userId, "Existing", emptyList())
            main { session.signIn(owner) }
            withTimeout(5_000) { viewModel.groups.first { it.any { entry -> entry.group.groupId == existing } } }
            var callbacks = 0
            main { viewModel.createGroup(" \u00a0\n ", emptyList()) { callbacks++ } }
            withTimeout(5_000) {
                viewModel.error.first { it != null }
                viewModel.saving.first { !it }
            }
            assertEquals(0, callbacks)
            assertEquals(listOf(existing), repository.observeGroups(owner.userId).first().map { it.group.groupId })
            main {
                viewModel.clearError()
                assertNull(viewModel.error.value)
                viewModel.renameGroup(existing, "a".repeat(81)) { callbacks++ }
            }
            withTimeout(5_000) {
                viewModel.error.first { it != null }
                viewModel.saving.first { !it }
            }
            assertEquals("Existing", repository.observeGroups(owner.userId).first().single().group.name)
            main {
                session.logout()
                assertNull(viewModel.error.value)
                assertFalse(viewModel.saving.value)
                assertTrue(viewModel.groups.value.isEmpty())
                viewModel.createGroup("Logged out", emptyList()) { callbacks++ }
                assertFalse(viewModel.saving.value)
            }
            assertEquals(0, callbacks)
            assertEquals(listOf(existing), repository.observeGroups(owner.userId).first().map { it.group.groupId })
        }
    }

    private suspend fun fixture(
        block: suspend (DocMindDatabase, DocumentGroupRepository, UserSession, DocumentGroupsViewModel, UserEntity, UserEntity) -> Unit
    ) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, DocMindDatabase::class.java)
            .addCallback(DocMindDatabase.QUIZ_SOURCE_CALLBACK).build()
        val store = ViewModelStore()
        try {
            suspend fun user(name: String): UserEntity {
                val entity = UserEntity(fullName = name, email = "$name@groups-vm.test", passwordHash = "x", createdAt = "now")
                return entity.copy(userId = database.userDao().insertUser(entity))
            }
            val owner = user("owner")
            val other = user("other")
            val repository = DocumentGroupRepository(database)
            val session = main { UserSession({}, {}) }
            val viewModel = main {
                DocumentGroupsViewModel(repository, session, UiMessages(context)).also { store.put("groups", it) }
            }
            block(database, repository, session, viewModel, owner, other)
        } finally {
            main { store.clear() }
            database.close()
        }
    }

    private suspend fun <T> main(block: () -> T): T = withContext(Dispatchers.Main) { block() }
}
