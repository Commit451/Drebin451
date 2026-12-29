@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

private const val HOME_TAB_KEY = "drebin451.home.selectedTab"

@JsFun("(key) => window.localStorage.getItem(key)")
private external fun readHomeTab(key: String): JsString?

@JsFun("(key, value) => { window.localStorage.setItem(key, value); }")
private external fun writeHomeTab(key: String, value: String)

@Composable
internal actual fun rememberHomeTabPreference(): HomeTabPreference = remember {
    HomeTabPreference(
        read = { readHomeTab(HOME_TAB_KEY)?.toString() },
        write = { writeHomeTab(HOME_TAB_KEY, it) },
    )
}