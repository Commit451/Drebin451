package com.commit451.drebin451.ui

import com.commit451.drebin451.model.App
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals

class AppListEventsTest {
    private val owned = App(id = "owner:app", shareId = "old", versionCount = 3)
    private val shared = App(id = "other:app")
    private val original = HomeState(
        apps = listOf(owned),
        sharedApps = listOf(shared, App(id = "other:keep")),
        nextPageToken = "more-owned",
        sharedNextPageToken = "more-shared",
        loading = false,
    )
    private val home = MutableStateFlow(original)
    private val refreshes = mutableListOf<HomeState>()

    private fun TestScope.observeHome() {
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // No server response: confirmed local changes should survive a failed refresh.
            observeAppListChanges(home) { refreshes += home.value }
        }
    }

    @Test
    fun removingSharedAppInDetail_removesOnlyThatRowBeforeRefresh() = runTest {
        observeHome()
        AppListEvents.notifySharedAppRemoved(shared.id)
        yield()

        val expected = original.copy(sharedApps = original.sharedApps.drop(1))
        assertEquals(listOf(expected), refreshes)
        assertEquals(expected, home.value)
    }

    @Test
    fun reopeningShare_usesRotatedLinkWithoutWaitingForRefresh() = runTest {
        observeHome()
        AppListEvents.notifyShareLinkChanged(owned.copy(shareId = "new"))
        yield()

        assertEquals("new", refreshes.single().apps.single().shareId)
        assertEquals(original.copy(apps = listOf(owned.copy(shareId = "new"))), home.value)
    }

    @Test
    fun iconChangeAndRemovalUpdateTheCachedRowBeforeRefresh() = runTest {
        observeHome()
        val changed = owned.copy(imageUrl = "icon?rev=2")
        AppListEvents.notifyProjectChanged(changed)
        yield()
        AppListEvents.notifyProjectChanged(owned)
        yield()

        assertEquals(listOf(original.copy(apps = listOf(changed)), original), refreshes)
        assertEquals(original, home.value)
    }

    @Test
    fun renameUpdatesOnlyTheOwnedRowAndKeepsTheShareAndHistory() = runTest {
        observeHome()
        val renamed = owned.copy(label = "My new name")
        AppListEvents.notifyProjectChanged(renamed)
        yield()

        val expected = original.copy(apps = listOf(renamed))
        assertEquals(expected, refreshes.single())
        assertEquals(expected, home.value)
    }

    @Test
    fun versionChanges_refreshWithoutReplacingTheCachedPages() = runTest {
        observeHome()
        AppListEvents.notifyChanged()
        yield()

        assertEquals(listOf(original), refreshes)
        assertEquals(original, home.value)
    }
}
