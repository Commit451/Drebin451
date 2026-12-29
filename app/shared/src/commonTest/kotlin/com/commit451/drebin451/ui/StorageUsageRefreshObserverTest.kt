package com.commit451.drebin451.ui

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class StorageUsageRefreshObserverTest {
    private val app = App(
        id = "owner:com.example.app",
        projectId = "com.example.app",
        ownerUserId = "owner",
        createdAt = 100,
    )
    private val deletionState = MutableStateFlow(AppDeletions())
    private var refreshes = 0
    private val observer = StorageUsageRefreshObserver(
        refresh = { refreshes++ },
        appDeletionState = deletionState,
        currentUserId = { "owner" },
    )

    @Test
    fun singleDeletionChangeNotificationRefreshes() = runTest {
        val changes = MutableSharedFlow<AppListEvents.Change>(extraBufferCapacity = 1)
        backgroundScope.launch { observer.observeAppListChanges(changes) }
        runCurrent()

        changes.emit(AppListEvents.Refresh)
        runCurrent()

        assertEquals(1, refreshes)
    }

    @Test
    fun changingFilesInPlaceRefreshesQuotaEvenThoughTheReleaseCountIsUnchanged() = runTest {
        backgroundScope.launch { observer.observeAppListChanges(AppListEvents.changes) }
        runCurrent()
        AppListEvents.notifyReleaseChanged(AppVersion(id = "release", appId = app.id))
        runCurrent()
        assertEquals(1, refreshes)
    }

    @Test
    fun delayedBatchCompletionRefreshesAfterUserReturned() = runTest {
        val completed = MutableSharedFlow<VersionDeletionCompletion>(extraBufferCapacity = 1)
        backgroundScope.launch { observer.observeVersionDeletions(completed) }
        runCurrent()
        assertEquals(0, refreshes)

        completed.emit(
            VersionDeletionCompletion(
                appId = app.id,
                deletedVersionIds = setOf("version-1"),
            ),
        )
        runCurrent()

        assertEquals(1, refreshes)
    }

    @Test
    fun completedAppDeletionRefreshesOnceAndPendingDoesNot() = runTest {
        backgroundScope.launch { observer.observeAppDeletions() }
        runCurrent()

        val pending = AppDeletion(app = app, revision = 1, pending = true)
        deletionState.value = AppDeletions(revision = 1, entries = mapOf(app.id to pending))
        runCurrent()
        assertEquals(0, refreshes)

        val succeeded = pending.copy(pending = false)
        deletionState.value = AppDeletions(revision = 1, entries = mapOf(app.id to succeeded))
        runCurrent()
        assertEquals(1, refreshes)

        // Re-emitting the same completed state must not trigger another refresh.
        deletionState.value = AppDeletions(revision = 1, entries = mapOf(app.id to succeeded))
        runCurrent()
        assertEquals(1, refreshes)
    }

    @Test
    fun failedAppDeletionDoesNotRefresh() = runTest {
        backgroundScope.launch { observer.observeAppDeletions() }
        runCurrent()

        val failed = AppDeletion(
            app = app,
            revision = 1,
            pending = false,
            failureMessage = "Couldn't delete",
        )
        deletionState.value = AppDeletions(revision = 1, entries = mapOf(app.id to failed))
        runCurrent()

        assertEquals(0, refreshes)
    }

    @Test
    fun appDeletionForAnotherAccountDoesNotRefresh() = runTest {
        backgroundScope.launch { observer.observeAppDeletions() }
        runCurrent()

        val other = AppDeletion(
            app = app.copy(ownerUserId = "someone-else"),
            revision = 1,
            pending = false,
        )
        deletionState.value = AppDeletions(revision = 1, entries = mapOf(app.id to other))
        runCurrent()

        assertEquals(0, refreshes)
    }
}
