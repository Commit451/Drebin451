package com.commit451.drebin451.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomePreferencesTest {
    @Test
    fun eachLaunchRestoresTheLastSelectionInBothDirections() = runTest {
        val store = InMemoryStore()
        val first = loadHomePreferences(store, InMemoryStore(), this)
        assertEquals(HomeTab.Yours, first.selectedTab)
        first.selectTab(HomeTab.Shared)

        val second = loadHomePreferences(store, InMemoryStore(), this)
        assertEquals(HomeTab.Shared, second.selectedTab)
        second.selectTab(HomeTab.Yours)
        assertEquals(HomeTab.Yours, loadHomePreferences(store, InMemoryStore(), this).selectedTab)
    }

    @Test
    fun unknownSelectionFallsBackToYoursWithoutWritingOnLaunch() = runTest {
        val store = InMemoryStore(preferencesOf(HOME_TAB_KEY to "unknown"))
        assertEquals(HomeTab.Yours, loadHomePreferences(store, InMemoryStore(), this).selectedTab)
        assertEquals("unknown", store.data.value[HOME_TAB_KEY])
    }

    @Test
    fun dismissalPersistsIndependentlyOfTheLastTab() = runTest {
        val tabs = InMemoryStore()
        val warnings = InMemoryStore()
        val first = loadHomePreferences(tabs, warnings, this)
        assertFalse(first.storageWarningDismissed)
        first.selectTab(HomeTab.Shared)
        first.dismissStorageWarning()
        assertTrue(first.storageWarningDismissed)

        val second = loadHomePreferences(tabs, warnings, this)
        assertTrue(second.storageWarningDismissed)
        assertEquals(HomeTab.Shared, second.selectedTab)
        second.selectTab(HomeTab.Yours)
        assertTrue(loadHomePreferences(tabs, warnings, this).storageWarningDismissed)
    }

    @Test
    fun storageCancellationIsNotTreatedAsAnUnavailablePreference() = runTest {
        val store = object : DataStore<Preferences> {
            override val data = flow<Preferences> { throw CancellationException() }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                error("Unexpected write")
        }
        assertFailsWith<CancellationException> { loadHomePreferences(store, InMemoryStore(), this) }
    }

    @Test
    fun wrongKeyTypeFallsBackToYoursAndCanBeReplaced() = runTest {
        val invalid = preferencesOf(booleanPreferencesKey("selected-tab") to true)
        val store = InMemoryStore(invalid)
        val preference = loadHomePreferences(store, InMemoryStore(), this)
        assertEquals(HomeTab.Yours, preference.selectedTab)
        preference.selectTab(HomeTab.Shared)
        assertEquals(HomeTab.Shared, loadHomePreferences(store, InMemoryStore(), this).selectedTab)
    }

    @Test
    fun selectionIsPublishedOnlyWhenTheWriteCompletes() = runTest {
        val disk = CompletableDeferred<Unit>()
        val store = InMemoryStore { disk.await() }
        val preference = loadHomePreferences(store, InMemoryStore(), this)
        preference.selectTab(HomeTab.Shared)
        assertEquals(HomeTab.Yours, preference.selectedTab)
        disk.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(HomeTab.Shared, preference.selectedTab)
        assertEquals(HomeTab.Shared, loadHomePreferences(store, InMemoryStore(), this).selectedTab)
    }

    @Test
    fun delayedEarlierTapCannotOverwriteANewerChoice() = runTest {
        val firstWrite = CompletableDeferred<Unit>()
        var first = true
        val store = InMemoryStore {
            if (first) {
                first = false
                firstWrite.await()
            }
        }
        val preference = loadHomePreferences(store, InMemoryStore(), this)
        preference.selectTab(HomeTab.Shared)
        preference.selectTab(HomeTab.Yours)
        firstWrite.complete(Unit)
        testScheduler.runCurrent()

        assertEquals(HomeTab.Yours, preference.selectedTab)
        assertEquals(HomeTab.Yours, loadHomePreferences(store, InMemoryStore(), this).selectedTab)
    }

    @Test
    fun blockedStorageDoesNotPreventSwitchingTabs() = runTest {
        val store = object : DataStore<Preferences> {
            // Like Kotlin/Wasm's JsException, these are not subclasses of Exception.
            override val data = flow<Preferences> { throw Throwable("Browser storage blocked") }

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                throw Throwable("Browser quota exceeded")
        }
        val preference = loadHomePreferences(store, store, this)
        assertEquals(HomeTab.Yours, preference.selectedTab)
        preference.selectTab(HomeTab.Shared)
        assertEquals(HomeTab.Shared, preference.selectedTab)
        preference.dismissStorageWarning()
        assertTrue(preference.storageWarningDismissed)
    }

    private class InMemoryStore(
        initial: Preferences = emptyPreferences(),
        private val beforeWrite: suspend () -> Unit = {},
    ) : DataStore<Preferences> {
        override val data = MutableStateFlow(initial)

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            beforeWrite()
            data.value = transform(data.value)
            return data.value
        }
    }
}
