package com.commit451.drebin451.update

import com.commit451.drebin451.share.SelfUpdate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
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
            readEnabled = { saved ?: it },
            saveEnabled = { saved = it },
            lastNotified = { null },
            lookup = { requests++; UpdateCheckResult.Available(update) },
        )
        val first = launch()
        assertTrue(first.automatic)
        testScheduler.runCurrent()
        assertEquals(update, first.pendingUpdate)
        first.setAutomaticChecks(false)
        assertNull(first.pendingUpdate)
        val disabled = launch()
        testScheduler.runCurrent()
        assertFalse(disabled.automatic)
        assertEquals(1, requests)
        disabled.setAutomaticChecks(true)
        assertTrue(launch().automatic)
        testScheduler.runCurrent()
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
        settings.notificationFinished(posted = true)
        assertFalse(settings.checking)
        assertNull(settings.pendingUpdate)
        assertNull(settings.message)
        assertFalse(settings.automatic)
    }

    @Test
    fun only_a_successful_manual_check_can_report_the_latest_version() = runTest {
        var result: UpdateCheckResult = UpdateCheckResult.UpToDate
        val settings = SelfUpdateSettings(this, { true }, {}, { null }) { result }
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
        settings.notificationFinished(posted = false)
        assertFalse(settings.checking)
        assertEquals("Drebin451 2.0.0 is available. Enable update notifications in Android settings.", settings.message)
    }

    @Test
    fun startup_deduplication_does_not_suppress_a_manual_check() = runTest {
        var calls = 0
        val settings = SelfUpdateSettings(this, { it }, {}, { update.version }) {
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
        val settings = SelfUpdateSettings(this, { it }, {}, { lastNotified }) {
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
        val settings = SelfUpdateSettings(this, { it }, {}, { update.version }) {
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
}
