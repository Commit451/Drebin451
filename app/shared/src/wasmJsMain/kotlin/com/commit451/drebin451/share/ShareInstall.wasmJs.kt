@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.share

import com.commit451.drebin451.download.SHARE_INSTALL_APK_URL

@JsFun("() => window.drebinShareInstall.isAndroid()")
private external fun isAndroidBrowser(): Boolean

@JsFun("(path, apk) => window.drebinShareInstall.download(path, apk)")
private external fun downloadShare(path: String, apk: String): Boolean

@JsFun("path => { window.drebinShareInstall.open(path); }")
private external fun openShare(path: String)

internal actual fun shareInstallActions(path: String): ShareInstallActions? = ShareInstallActions(
    download = { downloadShare(path, SHARE_INSTALL_APK_URL) },
    open = if (isAndroidBrowser()) ({ openShare(path) }) else null,
)
