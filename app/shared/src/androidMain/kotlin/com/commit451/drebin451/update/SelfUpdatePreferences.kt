package com.commit451.drebin451.update

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

private val CHECK_ON_STARTUP = booleanPreferencesKey("check-on-startup")
private val LAST_NOTIFIED = stringPreferencesKey("last-notified")
private val ASKED_PERMISSION = booleanPreferencesKey("asked-permission")

/** Owned by the Application, not an Activity. Never restore device policy or history from backup. */
class SelfUpdatePreferences internal constructor(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(
        PreferenceDataStoreFactory.create {
            context.applicationContext.noBackupFilesDir.resolve("self-update.preferences_pb")
        },
    )

    // A new Activity must wait for an opt-out still being saved by its predecessor.
    private val mutex = Mutex()

    private suspend fun read(): Preferences? = try {
        dataStore.data.first()
    } catch (_: IOException) {
        null
    }

    suspend fun automatic(): Boolean = mutex.withLock {
        // Missing keys default on, but never assume consent if we can't read an existing opt-out.
        val prefs = read() ?: return@withLock false
        prefs[CHECK_ON_STARTUP] ?: true
    }

    suspend fun setAutomatic(enabled: Boolean): Boolean = try {
        mutex.withLock { dataStore.edit { it[CHECK_ON_STARTUP] = enabled } }
        true
    } catch (_: IOException) {
        false
    }

    suspend fun lastNotified(): String? = mutex.withLock { read()?.get(LAST_NOTIFIED) }

    /** The update can disappear while reading history. Only a real launch consumes the prompt. */
    suspend fun requestPermission(manual: () -> Boolean, launch: () -> Boolean): Boolean = mutex.withLock {
        val prefs = read() ?: return@withLock false
        if (prefs[ASKED_PERMISSION] == true || (!manual() && prefs[CHECK_ON_STARTUP] == false)) return@withLock false
        if (!launch()) return@withLock false
        record(ASKED_PERMISSION, true)
        true
    }

    /** Recheck at delivery time: another Activity can post while this one is paused. */
    suspend fun postNotification(
        version: String,
        manual: () -> Boolean,
        post: () -> Boolean,
    ): Boolean = mutex.withLock {
        val prefs = read()
        if (!manual() && (prefs == null || prefs[CHECK_ON_STARTUP] == false || prefs[LAST_NOTIFIED] == version)) {
            return@withLock false
        }
        if (!post()) return@withLock false
        record(LAST_NOTIFIED, version)
        true
    }

    private suspend fun <T> record(key: Preferences.Key<T>, value: T) {
        try {
            // The prompt or notification is already visible. Finish recording it even on rotation.
            withContext(NonCancellable) { dataStore.edit { it[key] = value } }
        } catch (_: IOException) {
            // The action succeeded even if history couldn't be persisted.
        }
    }
}
