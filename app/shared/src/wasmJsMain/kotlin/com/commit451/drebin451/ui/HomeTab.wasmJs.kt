package com.commit451.drebin451.ui

import androidx.datastore.core.okio.WebLocalStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.browser.localStorage
import kotlinx.coroutines.Dispatchers

private const val LEGACY_HOME_TAB_KEY = "drebin451.home.selectedTab"

fun initHomeTabPreference() {
    startHomeTabPreference(
        storage = WebLocalStorage(
            serializer = PreferencesSerializer,
            name = "drebin451.home.preferences_pb",
        ),
        // Only migration touches the old plain string. DataStore owns all subsequent writes.
        migration = LegacyHomeTabMigration(
            read = { localStorage.getItem(LEGACY_HOME_TAB_KEY) },
            clear = { localStorage.removeItem(LEGACY_HOME_TAB_KEY) },
        ),
        dispatcher = Dispatchers.Main.immediate,
    )
}
