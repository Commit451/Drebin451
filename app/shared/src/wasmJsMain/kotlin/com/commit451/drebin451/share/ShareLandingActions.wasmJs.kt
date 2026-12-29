@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.share

import com.commit451.drebin451.download.DREBIN451_LATEST_APK_DOWNLOAD_URL

@JsFun("() => /Android/i.test(window.navigator.userAgent)")
private external fun isAndroidBrowser(): Boolean

// Don't send the invitation URL to the APK host.
@JsFun("""url => {
    const link = document.createElement('a');
    link.referrerPolicy = 'no-referrer';
    link.href = url;
    link.click();
}""")
private external fun downloadApk(url: String)

@JsFun("uri => { window.location.assign(uri); }")
private external fun openShare(uri: String)

internal actual fun shareLandingActions(path: String): ShareLandingActions? {
    val intent = if (isAndroidBrowser()) androidShareIntent(path) else null
    return ShareLandingActions(
        downloadApk = { downloadApk(DREBIN451_LATEST_APK_DOWNLOAD_URL) },
        openInApp = intent?.let { uri -> { openShare(uri) } },
    )
}