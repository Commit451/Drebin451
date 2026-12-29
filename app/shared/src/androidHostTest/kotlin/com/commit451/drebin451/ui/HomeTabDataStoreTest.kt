package com.commit451.drebin451.ui

import androidx.datastore.core.FileStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesFileSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeTabDataStoreTest {
    @Test
    fun lastTapSurvivesReopeningTheDataStore() = withPreferencesFile { file ->
        launchHome(file) {
            assertEquals(HomeTab.Yours, it.selected)
            it.save(HomeTab.Shared)
            it.save(HomeTab.Yours)
            it.save(HomeTab.Shared)
        }
        launchHome(file) {
            assertEquals(HomeTab.Shared, it.selected)
            it.save(HomeTab.Yours)
        }
        launchHome(file) { assertEquals(HomeTab.Yours, it.selected) }
    }

    @Test
    fun legacyImportSurvivesReopenAndDoesNotReplaceANewerChoice() = withPreferencesFile { file ->
        var legacy: String? = "shared"
        val migration = LegacyHomeTabMigration(read = { legacy }, clear = { legacy = null })
        launchHome(file, migration) { assertEquals(HomeTab.Shared, it.selected) }
        assertNull(legacy)
        launchHome(file) {
            assertEquals(HomeTab.Shared, it.selected)
            it.save(HomeTab.Yours)
        }
        legacy = "shared"
        launchHome(file, migration) { assertEquals(HomeTab.Yours, it.selected) }
        assertNull(legacy)
    }

    private fun withPreferencesFile(test: suspend (File) -> Unit) = runBlocking {
        val dir = createTempDirectory("home-tab").toFile()
        try {
            test(dir.resolve("home.preferences_pb"))
        } finally {
            dir.deleteRecursively()
        }
    }

    private suspend fun launchHome(
        file: File,
        migration: LegacyHomeTabMigration? = null,
        test: (HomeTabPreference) -> Unit,
    ) {
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(
            storage = FileStorage(PreferencesFileSerializer) { file },
            migrations = listOfNotNull(migration),
            scope = CoroutineScope(job + Dispatchers.IO),
        )
        try {
            // Finish queued edits before closing this instance and reopening the file.
            coroutineScope { test(loadHomeTabPreference(store, this)) }
        } finally {
            job.cancelAndJoin()
        }
    }
}
