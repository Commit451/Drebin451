package com.commit451.drebin451.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState

internal external fun drebinPushBrowserHistoryEntry()
internal external fun drebinReplaceBrowserHistoryEntry()
internal external fun drebinRequestBrowserBack(): Boolean
private external fun drebinInstallBrowserNavigationHandler(callback: (String) -> Unit): () -> Unit

@Composable
internal actual fun BrowserNavigationEffect(
    onBack: () -> Unit,
    onForward: () -> Unit,
) {
    val currentOnBack = rememberUpdatedState(onBack)
    val currentOnForward = rememberUpdatedState(onForward)
    DisposableEffect(Unit) {
        val dispose = drebinInstallBrowserNavigationHandler { direction ->
            if (direction == "forward") currentOnForward.value() else currentOnBack.value()
        }
        onDispose { dispose() }
    }
}

internal actual fun platformAppNavigationHistory(): AppNavigationHistory = JsAppNavigationHistory
