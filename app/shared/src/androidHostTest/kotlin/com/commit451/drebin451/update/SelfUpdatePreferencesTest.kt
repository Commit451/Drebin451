package com.commit451.drebin451.update

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelfUpdatePreferencesTest {
    @Test
    fun automatic_checks_default_on_and_survive_reopening_the_store() = withPreferencesFile { file ->
        withStore(file) {
            assertTrue(automatic())
            setAutomatic(false)
        }
        withStore(file) {
            assertFalse(automatic())
            setAutomatic(true)
        }
        withStore(file) { assertTrue(automatic()) }
    }

    @Test
    fun an_immediate_relaunch_waits_for_the_pending_opt_out() = runTest {
        val disk = CompletableDeferred<Unit>()
        val prefs = SelfUpdatePreferences(object : DataStore<Preferences> {
            override val data = MutableStateFlow(preferencesOf())

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                val next = transform(data.value)
                disk.await()
                data.value = next
                return next
            }
        })
        val write = async { prefs.setAutomatic(false) }
        val relaunch = async { prefs.automatic() }
        testScheduler.runCurrent()
        assertFalse(relaunch.isCompleted)
        disk.complete(Unit)
        assertTrue(write.await())
        assertFalse(relaunch.await())
    }

    @Test
    fun an_abandoned_startup_prompt_leaves_the_manual_request_available() = withPreferencesFile { file ->
        withStore(file) {
            // The pending update disappeared before the permission launcher could run.
            assertFalse(requestPermission(manual = { false }) { false })
            setAutomatic(false)
        }
        withStore(file) {
            assertFalse(requestPermission(manual = { false }) { error("Opted out") })
            assertTrue(requestPermission(manual = { true }) { true })
        }
    }

    @Test
    fun permission_and_notification_history_survive_reopen_without_changing_the_switch() = withPreferencesFile { file ->
        withStore(file) {
            setAutomatic(false)
            assertTrue(requestPermission(manual = { true }) { true })
            assertNull(lastNotified())
            assertFalse(postNotification("1.0.4", manual = { true }) { false })
            assertNull(lastNotified())
            assertTrue(postNotification("1.0.4", manual = { true }) { true })
        }
        withStore(file) {
            assertFalse(automatic())
            assertFalse(requestPermission(manual = { true }) { error("Already asked") })
            assertEquals("1.0.4", lastNotified())
            assertFalse(postNotification("1.0.5", manual = { false }) { error("Opted out") })
            setAutomatic(true)
            assertFalse(postNotification("1.0.4", manual = { false }) { error("Duplicate") })
            assertTrue(postNotification("1.0.4", manual = { true }) { true })
            assertTrue(postNotification("1.0.5", manual = { false }) { true })
        }
    }

    private fun withPreferencesFile(test: suspend (File) -> Unit) = runBlocking {
        val dir = createTempDirectory("self-update").toFile()
        try {
            test(File(dir, "self-update.preferences_pb"))
        } finally {
            dir.deleteRecursively()
        }
    }

    private suspend fun withStore(file: File, test: suspend SelfUpdatePreferences.() -> Unit) {
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }
        try {
            SelfUpdatePreferences(store).test()
        } finally {
            job.cancelAndJoin()
        }
    }
}
