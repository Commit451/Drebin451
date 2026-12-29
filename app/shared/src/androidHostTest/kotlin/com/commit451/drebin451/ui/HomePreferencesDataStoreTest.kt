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
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomePreferencesDataStoreTest {
    @Test
    fun lastTapAndWarningDismissalSurviveReopeningTheStores() = runBlocking {
        val dir = createTempDirectory("home-preferences").toFile()
        suspend fun launchHome(test: (HomePreferences) -> Unit) {
            val job = SupervisorJob()
            fun store(name: String) = PreferenceDataStoreFactory.create(
                storage = FileStorage(PreferencesFileSerializer) { dir.resolve(name) },
                scope = CoroutineScope(job + Dispatchers.IO),
            )
            try {
                // Finish queued edits before closing this instance and reopening the files.
                coroutineScope {
                    test(loadHomePreferences(
                        store("home.preferences_pb"), store("storage_limit_warning.preferences_pb"), this,
                    ))
                }
            } finally {
                job.cancelAndJoin()
            }
        }
        try {
            launchHome {
                assertEquals(HomeTab.Yours, it.selectedTab)
                assertFalse(it.storageWarningDismissed)
                it.selectTab(HomeTab.Shared)
                it.selectTab(HomeTab.Yours)
                it.selectTab(HomeTab.Shared)
                it.dismissStorageWarning()
            }
            launchHome {
                assertEquals(HomeTab.Shared, it.selectedTab)
                assertTrue(it.storageWarningDismissed)
                it.selectTab(HomeTab.Yours)
            }
            launchHome {
                assertEquals(HomeTab.Yours, it.selectedTab)
                assertTrue(it.storageWarningDismissed)
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
