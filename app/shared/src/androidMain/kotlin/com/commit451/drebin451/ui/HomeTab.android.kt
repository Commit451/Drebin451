package com.commit451.drebin451.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

private val SELECTED_TAB = stringPreferencesKey("selected-tab")
private val homeTabPreference = MutableStateFlow<HomeTabPreference?>(null)

/** Start the read during splash, without blocking startup or showing the wrong tab first. */
fun initHomeTabPreference(context: Context) {
    val app = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    val store = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        migrations = listOf(SharedPreferencesMigration(app, "home", setOf(SELECTED_TAB.name))),
        scope = scope,
        produceFile = { app.noBackupFilesDir.resolve("home.preferences_pb") },
    )
    scope.launch { homeTabPreference.value = loadHomeTabPreference(store, scope) }
}

@Composable
internal actual fun rememberHomeTabPreference(): HomeTabPreference? =
    homeTabPreference.collectAsState().value

internal suspend fun loadHomeTabPreference(
    store: DataStore<Preferences>,
    scope: CoroutineScope,
): HomeTabPreference {
    val initial = try {
        // Migration preserves the original value type. Ignore a malformed non-string entry.
        store.data.first().asMap()[SELECTED_TAB] as? String
    } catch (_: IOException) {
        null
    }
    var selected by mutableStateOf(initial)
    val requested = AtomicReference(initial)
    return HomeTabPreference(
        read = { selected },
        write = save@{ key ->
            if (requested.getAndSet(key) == key) return@save
            // DataStore serializes edits. Skip superseded taps when a previous write was slow.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    val saved = store.edit { prefs ->
                        if (requested.get() == key) prefs[SELECTED_TAB] = key
                    }
                    if (saved.asMap()[SELECTED_TAB] != key) return@launch
                } catch (_: IOException) {
                    // Keep the selection for this session even if the device cannot save it.
                }
                // Don't display a new tab until its write finishes, or replay an older tap.
                if (requested.get() == key) selected = key
            }
        },
    )
}
