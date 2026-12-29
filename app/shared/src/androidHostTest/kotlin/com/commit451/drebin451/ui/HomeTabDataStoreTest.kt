package com.commit451.drebin451.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeTabDataStoreTest {
    @Test
    fun lastTapSurvivesReopeningTheDataStore() = runBlocking {
        val dir = createTempDirectory("home-tab").toFile()
        suspend fun launchHome(test: (HomeTabPreference) -> Unit) {
            val job = SupervisorJob()
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
                dir.resolve("home.preferences_pb")
            }
            try {
                // Let pending edits finish, then close the store before starting a fresh instance.
                coroutineScope { test(loadHomeTabPreference(store, this)) }
            } finally {
                job.cancelAndJoin()
            }
        }
        try {
            launchHome {
                assertEquals(HomeTab.Yours, it.load())
                it.save(HomeTab.Shared)
                it.save(HomeTab.Yours)
                it.save(HomeTab.Shared)
            }
            launchHome {
                assertEquals(HomeTab.Shared, it.load())
                it.save(HomeTab.Yours)
            }
            launchHome { assertEquals(HomeTab.Yours, it.load()) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun invalidLegacyValueFallsBackToYoursAndCanBeReplaced() = runTest {
        val legacy = preferencesOf(booleanPreferencesKey("selected-tab") to true)
        val store = InMemoryStore(legacy)
        val preference = loadHomeTabPreference(store, this)
        assertEquals(HomeTab.Yours, preference.load())
        preference.save(HomeTab.Shared)
        assertEquals(HomeTab.Shared, loadHomeTabPreference(store, this).load())
    }

    @Test
    fun selectionIsPublishedOnlyWhenTheWriteCompletes() = runTest {
        val disk = CompletableDeferred<Unit>()
        val store = InMemoryStore { disk.await() }
        val preference = loadHomeTabPreference(store, this)
        preference.save(HomeTab.Shared)
        assertEquals(HomeTab.Yours, preference.load())
        disk.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(HomeTab.Shared, preference.load())
        assertEquals(HomeTab.Shared, loadHomeTabPreference(store, this).load())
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

        assertEquals(HomeTab.Yours, preference.load())
        assertEquals(HomeTab.Yours, loadHomeTabPreference(store, this).load())
    }

    @Test
    fun storageErrorsDoNotPreventSwitchingTabs() = runTest {
        val store = object : DataStore<Preferences> {
            override val data = flow<Preferences> { throw IOException("Read failed") }

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                throw IOException("Write failed")
        }
        val preference = loadHomeTabPreference(store, this)
        assertEquals(HomeTab.Yours, preference.load())
        preference.save(HomeTab.Shared)
        assertEquals(HomeTab.Shared, preference.load())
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
