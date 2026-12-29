package com.commit451.drebin451.share

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.commit451.drebin451.model.App
import com.commit451.drebin451.navigation.HomeRoute
import com.commit451.drebin451.navigation.resolvePendingLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InstallHandoffTest {
    private val state = stringPreferencesKey("state")
    private val store = TestStore()
    private var stored: String?
        get() = store.data.value[state]
        set(value) {
            store.data.value = if (value == null) emptyPreferences() else preferencesOf(state to value)
        }

    private val target = ShareTarget.App("test_app-0123456789_____")
    private val callback = "https://drebin451.com/install-complete#${target.path}"
    private var now = 1_000_000_000L
    private fun CoroutineScope.handoff() = InstallHandoff(store, this, now = { now })

    @AfterTest
    fun clear() = PendingDeepLink.set(null)

    @Test
    fun launcher_checks_once_and_keeps_the_target_until_auth_consumes_it() = runTest {
        val launch = handoff()
        assertTrue(launch.begin(eligible = true))
        assertFalse(handoff().begin(eligible = true))
        launch.receive(callback)
        testScheduler.runCurrent()
        assertEquals(target, PendingDeepLink.target.value)
        // A process restart before sign-in restores from the private record, not from a new tab.
        val disk = stored
        clear()
        stored = disk
        assertFalse(handoff().begin(eligible = true))
        assertEquals(target, PendingDeepLink.target.value)
        now += 24L * 60 * 60 * 1000
        assertOpensAfterSignIn(expected = 1)
        assertFalse(handoff().begin(eligible = true))
        assertNull(PendingDeepLink.target.value)
    }

    @Test
    fun an_abandoned_sign_in_does_not_follow_a_future_user() = runTest {
        assertTrue(handoff().begin(eligible = true))
        handoff().receive(callback)
        testScheduler.runCurrent()
        val disk = stored
        clear()
        stored = disk
        now += 25L * 60 * 60 * 1000
        assertFalse(handoff().begin(eligible = true))
        assertNull(PendingDeepLink.target.value)
    }

    @Test
    fun handoff_expires_during_sign_in_without_a_process_restart() = runTest {
        val launch = handoff()
        assertTrue(launch.begin(eligible = true))
        launch.receive(callback)
        testScheduler.runCurrent()
        assertEquals(target, PendingDeepLink.target.value)
        now += 25L * 60 * 60 * 1000
        assertOpensAfterSignIn(expected = 0)
    }

    @Test
    fun restored_handoff_expires_from_the_original_capture_time() = runTest {
        stored = "$now:${target.path}"
        now += 23L * 60 * 60 * 1000
        assertFalse(handoff().begin(eligible = true))
        assertEquals(target, PendingDeepLink.target.value)
        now += 2L * 60 * 60 * 1000
        assertOpensAfterSignIn(expected = 0)
    }

    @Test
    fun explicit_link_to_the_same_app_does_not_inherit_handoff_expiry() = runTest {
        val launch = handoff()
        assertTrue(launch.begin(eligible = true))
        launch.receive(callback)
        testScheduler.runCurrent()
        PendingDeepLink.set(target)
        now += 25L * 60 * 60 * 1000
        assertOpensAfterSignIn(expected = 1)
    }

    private suspend fun assertOpensAfterSignIn(expected: Int) {
        var adds = 0
        var opens = 0
        val failure = resolvePendingLink(
            HomeRoute, signedIn = true, navigate = { opens++ },
            addSharedApp = { adds++; App(shareId = it) },
        )
        assertEquals(expected, adds, "addSharedApp calls")
        assertEquals(expected, opens, "navigations")
        assertNull(failure)
        assertNull(PendingDeepLink.target.value)
        assertEquals("done", stored)
    }

    @Test
    fun explicit_link_wins_even_if_a_tab_returns_late() = runTest {
        val launch = handoff()
        assertTrue(launch.begin(eligible = true))
        val explicit = ShareTarget.Release("other", "release")
        launch.cancel()
        PendingDeepLink.set(explicit)
        launch.receive(callback)
        testScheduler.runCurrent()
        assertEquals(explicit, PendingDeepLink.target.value)
        clear()
        launch.receive(callback)
        testScheduler.runCurrent()
        assertNull(PendingDeepLink.target.value)
    }

    @Test
    fun direct_launch_or_cancelled_browser_does_not_open_another_tab_later() = runTest {
        assertFalse(handoff().begin(eligible = false))
        assertFalse(handoff().begin(eligible = true))
        stored = null
        assertTrue(handoff().begin(eligible = true))
        handoff().receive(null)
        testScheduler.runCurrent()
        assertFalse(handoff().begin(eligible = true))
        handoff().receive(callback)
        testScheduler.runCurrent()
        assertNull(PendingDeepLink.target.value)
    }

    @Test
    fun handoffSurvivesReopeningDataStoreAndCannotBeReplayed() = runBlocking {
        val dir = createTempDirectory("share-install").toFile()
        suspend fun reopen(test: suspend (InstallHandoff, DataStore<Preferences>) -> Unit) {
            val job = SupervisorJob()
            val disk = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) {
                dir.resolve("share-install.preferences_pb")
            }
            try {
                coroutineScope { test(InstallHandoff(disk, this) { now }, disk) }
            } finally {
                job.cancelAndJoin()
            }
        }
        try {
            reopen { handoff, disk ->
                assertTrue(handoff.begin(true))
                assertEquals("waiting", disk.data.first()[state])
            }
            reopen { handoff, disk ->
                assertFalse(handoff.begin(true))
                handoff.receive(callback)
                handoff.receive("https://drebin451.com/install-complete#/app/other")
                val received = withTimeout(5_000) { PendingDeepLink.target.first { it != null } }
                assertEquals(target, received)
                assertEquals("$now:${target.path}", disk.data.first()[state])
                clear()
            }
            reopen { handoff, disk ->
                assertEquals("done", disk.data.first()[state])
                assertFalse(handoff.begin(true))
                assertNull(PendingDeepLink.target.value)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rotationDuringFirstWriteAllowsExactlyOneResumedCallerToLaunch() = runTest {
        val disk = CompletableDeferred<Unit>()
        val handoff = InstallHandoff(TestStore { disk.await() }, this)
        val original = async { handoff.begin(true) }
        testScheduler.runCurrent()
        assertFalse(original.isCompleted)
        original.cancelAndJoin()
        val replacement = async { handoff.begin(true) }
        disk.complete(Unit)
        assertTrue(replacement.await())
        assertFalse(handoff.begin(true))
    }

    @Test
    fun explicitLinkDuringFirstWritePreventsLateBrowserLaunch() = runTest {
        val disk = CompletableDeferred<Unit>()
        val delayed = TestStore { disk.await() }
        val handoff = InstallHandoff(delayed, this)
        val launch = async { handoff.begin(true) }
        testScheduler.runCurrent()
        handoff.cancel()
        PendingDeepLink.set(target)
        disk.complete(Unit)
        assertFalse(launch.await())
        testScheduler.runCurrent()
        assertEquals("done", delayed.data.value[state])
        assertEquals(target, PendingDeepLink.target.value)
    }

    @Test
    fun unreadableOrUnwritableHistoryDoesNotOpenABrowser() = runTest {
        val unreadable = object : DataStore<Preferences> {
            override val data = flow<Preferences> { throw IOException("Unavailable") }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                error("Don't replace unreadable history")
        }
        assertFalse(InstallHandoff(unreadable, this).begin(true))
        val unwritable = TestStore { throw IOException("Full") }
        assertFalse(InstallHandoff(unwritable, this).begin(true))
        assertNull(PendingDeepLink.target.value)
    }

    private class TestStore(private val beforeWrite: suspend () -> Unit = {}) : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            beforeWrite()
            data.value = transform(data.value)
            return data.value
        }
    }
}
