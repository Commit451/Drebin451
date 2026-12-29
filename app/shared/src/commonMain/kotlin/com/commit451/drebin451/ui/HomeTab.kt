package com.commit451.drebin451.ui

import androidx.compose.runtime.Composable

enum class HomeTab(internal val storageKey: String) {
    Yours("yours"),
    Shared("shared"),
}

/** Null only while the initial preference read is in progress. */
@Composable
internal expect fun rememberHomeTabPreference(): HomeTabPreference?

internal class HomeTabPreference(
    private val read: () -> String?,
    private val write: (String) -> Unit,
) {
    fun load(): HomeTab {
        val key = runCatching(read).getOrNull()
        return HomeTab.entries.firstOrNull { it.storageKey == key } ?: HomeTab.Yours
    }

    fun save(tab: HomeTab) {
        // Tab switching must still work when the browser blocks local storage.
        runCatching { write(tab.storageKey) }.getOrDefault(Unit)
    }
}
