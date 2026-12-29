package com.commit451.drebin451.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.Storage
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

enum class HomeTab(internal val storageKey: String) {
    Yours("yours"),
    Shared("shared"),
}

internal val HOME_TAB_KEY = stringPreferencesKey("selected-tab")
private val homeTabPreference = MutableStateFlow<HomeTabPreference?>(null)

/** Called once by the host. Reads during splash and keeps writes alive across navigation. */
internal fun startHomeTabPreference(
    storage: Storage<Preferences>,
    migration: DataMigration<Preferences>,
    dispatcher: CoroutineDispatcher,
) {
    val scope = CoroutineScope(SupervisorJob() + dispatcher)
    val store = PreferenceDataStoreFactory.create(
        storage = storage,
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        migrations = listOf(migration),
        scope = scope,
    )
    scope.launch { homeTabPreference.value = loadHomeTabPreference(store, scope) }
}

/** Null only while the initial preference read is in progress. */
@Composable
internal fun rememberHomeTabPreference(): HomeTabPreference? = homeTabPreference.collectAsState().value

internal suspend fun loadHomeTabPreference(
    store: DataStore<Preferences>,
    scope: CoroutineScope,
): HomeTabPreference {
    // An older installation might have a value of a different type under this name.
    val key = storageOrNull { store.data.first().asMap()[HOME_TAB_KEY] as? String }
    val initial = HomeTab.entries.firstOrNull { it.storageKey == key } ?: HomeTab.Yours
    return HomeTabPreference(store, scope, initial)
}

internal class HomeTabPreference(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    initial: HomeTab,
) {
    var selected by mutableStateOf(initial)
        private set
    private val requested = MutableStateFlow(initial)

    fun save(tab: HomeTab) {
        if (requested.getAndUpdate { tab } == tab) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val saved = storageOrNull {
                store.edit { prefs ->
                    if (requested.value == tab) prefs[HOME_TAB_KEY] = tab.storageKey
                }
            }
            // Publish after the write, never replaying a superseded tap. If storage is blocked,
            // switching tabs still works for the current session.
            if (saved != null && saved.asMap()[HOME_TAB_KEY] != tab.storageKey) return@launch
            if (requested.value == tab) selected = tab
        }
    }
}

/** Import the web app's former plain-string preference without replacing a newer selection. */
internal class LegacyHomeTabMigration(
    private val read: () -> String?,
    private val clear: () -> Unit,
) : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean = read() != null

    override suspend fun migrate(currentData: Preferences): Preferences {
        if (HOME_TAB_KEY in currentData) return currentData
        val key = read() ?: return currentData
        if (HomeTab.entries.none { it.storageKey == key }) return currentData
        return currentData.copy { it[HOME_TAB_KEY] = key }
    }

    override suspend fun cleanUp() {
        // DataStore calls this only after the migrated preferences have been committed.
        storageOrNull(clear)
    }
}

// On Wasm a blocked browser store throws JsException, a Throwable but not an Exception.
private inline fun <T> storageOrNull(block: () -> T): T? = try {
    block()
} catch (failure: Throwable) {
    if (failure is CancellationException || failure is Error) throw failure
    null
}
