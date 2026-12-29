package com.commit451.drebin451.share

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * One private record per installation. null = never launched; waiting = browser in flight;
 * done = consumed or skipped. A captured share survives a process restart during sign-in.
 * Only store a validated public path, never an arbitrary URL or an account credential.
 */
class InstallHandoff internal constructor(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context) : this(
        PreferenceDataStoreFactory.create(
            // Unreadable history isn't evidence of a new install. Don't launch a browser for it.
            corruptionHandler = ReplaceFileCorruptionHandler { preferencesOf(STATE to DONE) },
            produceFile = { context.applicationContext.noBackupFilesDir.resolve("share-install.preferences_pb") },
        ),
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    )

    private companion object {
        val STATE = stringPreferencesKey("state")
        const val WAITING = "waiting"
        const val DONE = "done"
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
    }

    // Main-thread only. The Application owns the check, not the Activity awaiting its result.
    private var launchCheck: Deferred<Boolean>? = null
    private var launched = false
    private var callbackClaimed = false
    private var retired = false

    /** Only a resumed Activity can claim the launch, even if it rotated during the write. */
    suspend fun begin(eligible: Boolean): Boolean {
        if (retired || launched) return false
        val request = launchCheck ?: scope.async { prepare(eligible) }.also { launchCheck = it }
        if (!request.await() || retired || launched || PendingDeepLink.target.value != null) return false
        launched = true
        return true
    }

    private suspend fun prepare(eligible: Boolean): Boolean {
        val record = read()
        if (retired) return false
        if (record == null) {
            val launch = eligible && PendingDeepLink.target.value == null
            // A restart while the browser is open must not start a second Auth Tab.
            return write(if (launch) WAITING else DONE) && launch
        }
        if (record == DONE || record == WAITING || PendingDeepLink.target.value != null) return false
        val capturedAt = record.substringBefore(':').toLongOrNull()
        val target = DeepLink.parsePath(record.substringAfter(':', ""))
        if (capturedAt != null && isFresh(capturedAt) && target != null) {
            enqueue(target, capturedAt)
        } else {
            cancel()
        }
        return false
    }

    fun receive(callback: String?) {
        if (retired || callbackClaimed) return
        callbackClaimed = true
        scope.launch {
            if (read() != WAITING || retired) return@launch
            val target = ShareInstall.parseCallback(callback)
            if (target == null || PendingDeepLink.target.value != null) {
                cancel()
                return@launch
            }
            val capturedAt = now()
            write("$capturedAt:${target.path}")
            if (!retired && PendingDeepLink.target.value == null) enqueue(target, capturedAt)
        }
    }

    private fun isFresh(capturedAt: Long) = now() - capturedAt in 0L..MAX_AGE_MS

    private fun enqueue(target: ShareTarget, capturedAt: Long) {
        PendingDeepLink.set(target, isValid = { isFresh(capturedAt) }, onConsumed = ::cancel)
    }

    fun cancel() {
        if (retired) return
        retired = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) { write(DONE) }
    }

    private suspend fun read(): String? = try {
        val prefs = store.data.first()
        if (STATE !in prefs) null else prefs.asMap()[STATE] as? String ?: DONE
    } catch (_: IOException) {
        DONE
    }

    private suspend fun write(record: String): Boolean = try {
        store.edit { it[STATE] = record }
        true
    } catch (_: IOException) {
        false
    }
}
