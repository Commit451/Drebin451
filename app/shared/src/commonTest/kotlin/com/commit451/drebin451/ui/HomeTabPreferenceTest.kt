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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeTabPreferenceTest {
    @Test
    fun eachLaunchRestoresTheLastSelectionInBothDirections() = runTest {
        val store = InMemoryStore()
        val first = loadHomeTabPreference(store, this)
        assertEquals(HomeTab.Yours, first.selected)
        first.save(HomeTab.Shared)

        val second = loadHomeTabPreference(store, this)
        assertEquals(HomeTab.Shared, second.selected)
        second.save(HomeTab.Yours)
        assertEquals(HomeTab.Yours, loadHomeTabPreference(store, this).selected)
    }

    @Test
    fun unknownSelectionFallsBackToYoursWithoutWritingOnLaunch() = runTest {
        val store = InMemoryStore(preferencesOf(HOME_TAB_KEY to "unknown"))
        assertEquals(HomeTab.Yours, loadHomeTabPreference(store, this).selected)
        assertEquals("unknown", store.data.value[HOME_TAB_KEY])
    }

    @Test
    fun legacyTabIsImportedOnlyOnceAndClearedAfterCommit() = runTest {
        var legacy: String? = "shared"
        val migration = LegacyHomeTabMigration(read = { legacy }, clear = { legacy = null })
        assertTrue(migration.shouldMigrate(emptyPreferences()))
        val imported = migration.migrate(emptyPreferences())
        assertEquals("shared", imported[HOME_TAB_KEY])
        assertEquals("shared", legacy)
        migration.cleanUp()
        assertNull(legacy)
        assertFalse(migration.shouldMigrate(imported))
    }

    @Test
    fun staleLegacyDataCannotOverwriteAnExistingSelection() = runTest {
        val current = preferencesOf(HOME_TAB_KEY to "yours")
        val migration = LegacyHomeTabMigration(read = { "shared" }, clear = {})
        assertEquals(current, migration.migrate(current))
    }

    @Test
    fun malformedLegacySelectionIsNotImported() = runTest {
        val migration = LegacyHomeTabMigration(read = { "unknown" }, clear = {})
        assertEquals(emptyPreferences(), migration.migrate(emptyPreferences()))
    }

    @Test
    fun storageCancellationIsNotTreatedAsAnUnavailablePreference() = runTest {
        val store = object : DataStore<Preferences> {
            override val data = flow<Preferences> { throw CancellationException() }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                error("Unexpected write")
        }
        assertFailsWith<CancellationException> { loadHomeTabPreference(store, this) }
    }

    @Test
    fun invalidLegacyValueFallsBackToYoursAndCanBeReplaced() = runTest {
        val legacy = preferencesOf(booleanPreferencesKey("selected-tab") to true)
        val store = InMemoryStore(legacy)
        val preference = loadHomeTabPreference(store, this)
        assertEquals(HomeTab.Yours, preference.selected)
        preference.save(HomeTab.Shared)
        assertEquals(HomeTab.Shared, loadHomeTabPreference(store, this).selected)
    }

    @Test
    fun selectionIsPublishedOnlyWhenTheWriteCompletes() = runTest {
        val disk = CompletableDeferred<Unit>()
        val store = InMemoryStore { disk.await() }
        val preference = loadHomeTabPreference(store, this)
        preference.save(HomeTab.Shared)
        assertEquals(HomeTab.Yours, preference.selected)
        disk.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(HomeTab.Shared, preference.selected)
        assertEquals(HomeTab.Shared, loadHomeTabPreference(store, this).selected)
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
        val preference = loadHomeTabPreference(store, this)
        preference.save(HomeTab.Shared)
        preference.save(HomeTab.Yours)
        firstWrite.complete(Unit)
        testScheduler.runCurrent()

        assertEquals(HomeTab.Yours, preference.selected)
        assertEquals(HomeTab.Yours, loadHomeTabPreference(store, this).selected)
    }

    @Test
    fun blockedStorageDoesNotPreventSwitchingTabs() = runTest {
        val store = object : DataStore<Preferences> {
            // Like Kotlin/Wasm's JsException, these are not subclasses of Exception.
            override val data = flow<Preferences> { throw Throwable("Browser storage blocked") }

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                throw Throwable("Browser quota exceeded")
        }
        val preference = loadHomeTabPreference(store, this)
        assertEquals(HomeTab.Yours, preference.selected)
        preference.save(HomeTab.Shared)
        assertEquals(HomeTab.Shared, preference.selected)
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
