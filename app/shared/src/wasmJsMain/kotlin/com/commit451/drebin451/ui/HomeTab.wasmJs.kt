@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable

private const val HOME_TAB_KEY = "drebin451.home.selectedTab"

@JsFun("(key) => window.localStorage.getItem(key)")
private external fun readHomeTab(key: String): JsString?

@JsFun("(key, value) => { window.localStorage.setItem(key, value); }")
private external fun writeHomeTab(key: String, value: String)

@Composable
internal actual fun rememberHomeTabPreference(): HomeTabPreference? {
    val selected = rememberSaveable {
        mutableStateOf(runCatching { readHomeTab(HOME_TAB_KEY)?.toString() }.getOrNull())
    }
    return remember {
        HomeTabPreference(
            read = { selected.value },
            write = {
                selected.value = it
                writeHomeTab(HOME_TAB_KEY, it)
            },
        )
    }
}