package com.commit451.drebin451.update

import com.commit451.drebin451.share.SelfUpdate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelfUpdateSettingsTest {
    private val update = SelfUpdate("2.0.0", "a".repeat(64))

    @Test
    fun default_is_on_and_the_device_choice_is_honored_before_fetching() = runTest {
        var saved: Boolean? = null
        var requests = 0
        fun launch() = SelfUpdateSettings(
            scope = this,
            readEnabled = { saved ?: true },
            saveEnabled = { enabled ->
                saved = enabled
                true
            },
            lastNotified = { null },
            lookup = { requests++; UpdateCheckResult.Available(update) },
        )
        val first = launch()
        testScheduler.runCurrent()
        assertTrue(first.automatic)
        assertEquals(update, first.pendingUpdate)
        first.setAutomaticChecks(false)
        assertNull(first.pendingUpdate)
        testScheduler.runCurrent()
        val disabled = launch()
        testScheduler.runCurrent()
        assertFalse(disabled.automatic)
        assertEquals(1, requests)
        disabled.setAutomaticChecks(true)
        testScheduler.runCurrent()
        val enabled = launch()
        testScheduler.runCurrent()
        assertTrue(enabled.automatic)
        assertEquals(2, requests)
    }

    @Test
    fun manual_checks_work_when_disabled_and_can_repost_a_dismissed_release() = runTest {
        val result = CompletableDeferred<UpdateCheckResult>()
        var requests = 0
        val settings = SelfUpdateSettings(this, { false }, { error("Must not opt in") }, { update.version }) {
            requests++
            result.await()
        }
        settings.checkNow()
        settings.checkNow()
        testScheduler.runCurrent()
        assertTrue(settings.checking)
        assertEquals(1, requests)
        result.complete(UpdateCheckResult.Available(update))
        testScheduler.runCurrent()
        assertEquals(update, settings.pendingUpdate)
        settings.deliver(update) { true }
        testScheduler.runCurrent()
        assertFalse(settings.checking)
        assertNull(settings.pendingUpdate)
        assertNull(settings.message)
        assertFalse(settings.automatic)
    }

    @Test
    fun only_a_successful_manual_check_can_report_the_latest_version() = runTest {
        var result: UpdateCheckResult = UpdateCheckResult.UpToDate
        val settings = SelfUpdateSettings(this, { true }, { true }, { null }) { result }
        testScheduler.runCurrent()
        assertNull(settings.message)
        settings.checkNow()
        testScheduler.runCurrent()
        assertFalse(settings.checking)
        assertEquals("You’re on the latest version of Drebin451.", settings.message)
        settings.messageShown()
        assertNull(settings.message)
        result = UpdateCheckResult.Failed
        settings.checkNow()
        testScheduler.runCurrent()
        assertFalse(settings.checking)
        assertEquals("Couldn't check for updates. Try again later.", settings.message)
        result = UpdateCheckResult.Available(update)
        settings.checkNow()
        testScheduler.runCurrent()
        settings.deliver(update) { false }
        testScheduler.runCurrent()
        assertFalse(settings.checking)
        assertEquals("Drebin451 2.0.0 is available. Enable update notifications in Android settings.", settings.message)
    }

    @Test
    fun a_new_manual_result_is_delivered_once_while_startup_history_is_still_saving() = runTest {
        val history = CompletableDeferred<Unit>()
        var available = update
        val settings = SelfUpdateSettings(this, { true }, { true }, { null }) {
            UpdateCheckResult.Available(available)
        }
        testScheduler.runCurrent()
        settings.deliver(update) {
            withContext(NonCancellable) { history.await() }
            true
        }
        testScheduler.runCurrent()

        settings.setAutomaticChecks(false)
        available = update.copy(version = "2.0.1")
        settings.checkNow()
        testScheduler.runCurrent()
        assertEquals(available, settings.pendingUpdate)
        var posts = 0
        // Both the original and the recreated Activity see the manual result.
        repeat(2) { settings.deliver(available) { posts++; true } }
        history.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(1, posts)
        assertFalse(settings.checking)
        assertNull(settings.pendingUpdate)
    }

    @Test
    fun startup_deduplication_does_not_suppress_a_manual_check() = runTest {
        var calls = 0
        val settings = SelfUpdateSettings(this, { true }, { true }, { update.version }) {
            calls++
            UpdateCheckResult.Available(update)
        }
        testScheduler.runCurrent()
        assertNull(settings.pendingUpdate)
        settings.checkNow()
        testScheduler.runCurrent()
        assertEquals(2, calls)
        assertEquals(update, settings.pendingUpdate)
    }

    @Test
    fun delivery_rechecks_the_last_notified_version_unless_the_check_is_manual() = runTest {
        var lastNotified: String? = null
        val settings = SelfUpdateSettings(this, { true }, { true }, { lastNotified }) {
            UpdateCheckResult.Available(update)
        }
        testScheduler.runCurrent()
        assertEquals(update, settings.pendingUpdate)
        assertTrue(settings.shouldNotify(update))

        lastNotified = update.version // Another activity posted while this one was paused.
        assertFalse(settings.shouldNotify(update))
        settings.checkNow()
        assertTrue(settings.shouldNotify(update))
    }

    @Test
    fun turning_off_automatic_checks_does_not_cancel_a_manual_check() = runTest {
        val result = CompletableDeferred<UpdateCheckResult>()
        var requests = 0
        val settings = SelfUpdateSettings(this, { true }, { true }, { update.version }) {
            requests++
            result.await()
        }
        testScheduler.runCurrent()
        settings.checkNow()
        settings.setAutomaticChecks(false)
        result.complete(UpdateCheckResult.Available(update))
        testScheduler.runCurrent()
        assertEquals(1, requests)
        assertEquals(update, settings.pendingUpdate)
    }

    @Test
    fun startup_waits_for_the_persisted_choice_and_never_fetches_for_an_opt_out() = runTest {
        val stored = CompletableDeferred<Boolean>()
        var calls = 0
        val settings = SelfUpdateSettings(this, { stored.await() }, { true }, { null }) {
            calls++
            UpdateCheckResult.UpToDate
        }
        testScheduler.runCurrent()
        assertFalse(settings.canToggle)
        assertEquals(0, calls)
        stored.complete(false)
        testScheduler.runCurrent()
        assertTrue(settings.canToggle)
        assertFalse(settings.automatic)
        assertEquals(0, calls)
    }

    @Test
    fun failed_save_restores_the_previous_choice_and_shows_feedback() = runTest {
        val settings = SelfUpdateSettings(this, { false }, { false }, { null }) {
            error("No startup check allowed")
        }
        testScheduler.runCurrent()
        settings.setAutomaticChecks(true)
        testScheduler.runCurrent()
        assertFalse(settings.automatic)
        assertTrue(settings.canToggle)
        assertEquals("Couldn't save update settings. Try again.", settings.message)
    }

    @Test
    fun leaving_the_activity_does_not_drop_an_in_progress_opt_out() = runTest {
        val activity = Job()
        val disk = CompletableDeferred<Unit>()
        var saved = true
        val settings = SelfUpdateSettings(
            scope = CoroutineScope(coroutineContext + activity),
            readEnabled = { true },
            saveEnabled = { enabled ->
                disk.await()
                saved = enabled
                true
            },
            lastNotified = { null },
            lookup = { UpdateCheckResult.UpToDate },
        )
        testScheduler.runCurrent()
        settings.setAutomaticChecks(false)
        assertFalse(settings.canToggle)
        // The Activity may close before the dispatcher gets another turn.
        activity.cancel()
        disk.complete(Unit)
        testScheduler.runCurrent()
        assertFalse(saved)
    }
}
