package com.commit451.drebin451.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val HOME_TAB_KEY = "selected-tab"

// apply() can delay the disk write past a quick exit. Commit off the UI thread, in tap order,
// and keep pending writes alive even when Home leaves the composition.
private val tabWrites = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

@Composable
internal actual fun rememberHomeTabPreference(): HomeTabPreference {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val prefs = context.getSharedPreferences("home", Context.MODE_PRIVATE)
        HomeTabPreference(
            read = { prefs.getString(HOME_TAB_KEY, null) },
            write = { key ->
                tabWrites.launch {
                    prefs.edit(commit = true) { putString(HOME_TAB_KEY, key) }
                }
            },
        )
    }
}