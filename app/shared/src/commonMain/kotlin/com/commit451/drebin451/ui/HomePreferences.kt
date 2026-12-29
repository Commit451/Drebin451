package com.commit451.drebin451.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.datastore.core.DataStore
import androidx.datastore.core.Storage
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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

internal const val HOME_PREFERENCES_FILE = "home.preferences_pb"
internal val HOME_TAB_KEY = stringPreferencesKey("selected-tab")
private val WARNING_DISMISSED = booleanPreferencesKey("storage_limit_warning_dismissed")
private val homePreferences = MutableStateFlow<HomePreferences?>(null)

/** Load home preferences during splash and let writes outlive the screen that initiated them. */
internal fun startHomePreferences(
    dispatcher: CoroutineDispatcher,
    storage: (String) -> Storage<Preferences>,
) {
    val scope = CoroutineScope(SupervisorJob() + dispatcher)
    val store = PreferenceDataStoreFactory.create(
        storage = storage(HOME_PREFERENCES_FILE),
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        scope = scope,
    )
    scope.launch { homePreferences.value = loadHomePreferences(store, scope) }
}

@Composable
internal fun rememberHomePreferences(): HomePreferences? = homePreferences.collectAsState().value

internal suspend fun loadHomePreferences(
    store: DataStore<Preferences>,
    scope: CoroutineScope,
): HomePreferences {
    val values = storageOrNull { store.data.first().asMap() }.orEmpty()
    val selected = HomeTab.entries.firstOrNull { it.storageKey == values[HOME_TAB_KEY] } ?: HomeTab.Yours
    return HomePreferences(store, scope, selected, dismissed = values[WARNING_DISMISSED] == true)
}

internal class HomePreferences(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
    initialTab: HomeTab,
    dismissed: Boolean,
) {
    var selectedTab by mutableStateOf(initialTab)
        private set
    var storageWarningDismissed by mutableStateOf(dismissed)
        private set
    private val requested = MutableStateFlow(initialTab)

    fun selectTab(tab: HomeTab) {
        if (requested.getAndUpdate { tab } == tab) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val saved = storageOrNull {
                store.edit { prefs ->
                    if (requested.value == tab) prefs[HOME_TAB_KEY] = tab.storageKey
                }
            }
            // Only publish the latest tap after its write. If storage is blocked, keep it in memory.
            if (saved != null && saved.asMap()[HOME_TAB_KEY] != tab.storageKey) return@launch
            if (requested.value == tab) selectedTab = tab
        }
    }

    fun dismissStorageWarning() {
        if (storageWarningDismissed) return
        storageWarningDismissed = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            storageOrNull { store.edit { it[WARNING_DISMISSED] = true } }
        }
    }
}

// On Wasm a blocked browser store throws JsException, a Throwable but not an Exception.
private inline fun <T> storageOrNull(block: () -> T): T? = try {
    block()
} catch (failure: Throwable) {
    if (failure is CancellationException || failure is Error) throw failure
    null
}
