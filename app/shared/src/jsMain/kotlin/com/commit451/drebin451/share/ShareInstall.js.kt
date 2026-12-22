package com.commit451.drebin451.share

import com.commit451.drebin451.download.SHARE_INSTALL_APK_URL

@JsName("drebinShareInstall")
private external object BrowserShare {
    fun isAndroid(): Boolean
    fun download(path: String, apk: String): Boolean
    fun open(path: String)
}

internal actual fun shareInstallActions(path: String): ShareInstallActions? = ShareInstallActions(
    download = { BrowserShare.download(path, SHARE_INSTALL_APK_URL) },
    open = if (BrowserShare.isAndroid()) ({ BrowserShare.open(path) }) else null,
)
