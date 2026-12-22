package com.commit451.drebin451.share

import com.commit451.drebin451.model.App
import com.commit451.drebin451.navigation.HomeRoute
import com.commit451.drebin451.navigation.resolvePendingLink
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InstallHandoffTest {
    private var stored: String? = null
    private val target = ShareTarget.App("test_app-0123456789_____")
    private val callback = "https://drebin451.com/install-complete#${target.path}"
    private var now = 1_000_000_000L
    private fun handoff() = InstallHandoff(read = { stored }, write = { stored = it }, now = { now })

    @AfterTest
    fun clear() = PendingDeepLink.set(null)

    @Test
    fun launcher_checks_once_and_keeps_the_target_until_auth_consumes_it() = runTest {
        val launch = handoff()
        assertTrue(launch.begin(eligible = true))
        assertFalse(handoff().begin(eligible = true))
        launch.receive(callback)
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
    fun an_abandoned_sign_in_does_not_follow_a_future_user() {
        assertTrue(handoff().begin(eligible = true))
        handoff().receive(callback)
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
    fun explicit_link_wins_even_if_a_tab_returns_late() {
        val launch = handoff()
        assertTrue(launch.begin(eligible = true))
        val explicit = ShareTarget.Release("other", "release")
        launch.cancel()
        PendingDeepLink.set(explicit)
        launch.receive(callback)
        assertEquals(explicit, PendingDeepLink.target.value)
        clear()
        launch.receive(callback)
        assertNull(PendingDeepLink.target.value)
    }

    @Test
    fun direct_launch_or_cancelled_browser_does_not_open_another_tab_later() {
        assertFalse(handoff().begin(eligible = false))
        assertFalse(handoff().begin(eligible = true))
        stored = null
        assertTrue(handoff().begin(eligible = true))
        handoff().receive(null)
        assertFalse(handoff().begin(eligible = true))
        handoff().receive(callback)
        assertNull(PendingDeepLink.target.value)
    }
}
