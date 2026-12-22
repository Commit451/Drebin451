@file:OptIn(ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState

@JsFun("() => { window.drebinPushBrowserHistoryEntry(); }")
internal external fun jsPushBrowserHistoryEntry()

@JsFun("() => { window.drebinReplaceBrowserHistoryEntry(); }")
internal external fun jsReplaceBrowserHistoryEntry()

@JsFun("() => window.drebinRequestBrowserBack()")
internal external fun jsRequestBrowserBack(): Boolean

@JsFun("(callback) => window.drebinInstallBrowserNavigationHandler(callback)")
private external fun jsInstallBrowserNavigationHandler(callback: (String) -> Unit): JsAny

@JsFun("(dispose) => { dispose(); }")
private external fun jsDisposeBrowserNavigationHandler(dispose: JsAny)

@Composable
internal actual fun BrowserNavigationEffect(
    onBack: () -> Unit,
    onForward: () -> Unit,
) {
    val currentOnBack = rememberUpdatedState(onBack)
    val currentOnForward = rememberUpdatedState(onForward)
    DisposableEffect(Unit) {
        val dispose = jsInstallBrowserNavigationHandler { direction ->
            if (direction == "forward") currentOnForward.value() else currentOnBack.value()
        }
        onDispose { jsDisposeBrowserNavigationHandler(dispose) }
    }
}

internal actual fun platformAppNavigationHistory(): AppNavigationHistory = WasmAppNavigationHistory
