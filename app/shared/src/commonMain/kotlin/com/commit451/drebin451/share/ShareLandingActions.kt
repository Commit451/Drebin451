package com.commit451.drebin451.share

import io.ktor.http.encodeURLParameter

/** Browser-only actions. Downloading the APK and opening the share are separate user gestures. */
internal class ShareLandingActions(val downloadApk: () -> Unit, val openInApp: (() -> Unit)?)

internal expect fun shareLandingActions(path: String): ShareLandingActions?

/** A same-origin HTTPS link can stay in the browser. Target the app and fall back to this share. */
internal fun androidShareIntent(path: String): String? {
    val target = DeepLink.parsePath(path) ?: return null
    // Only interpolate a canonical project or release path with a server-issued share ID.
    if (target.shareId.length != 24 || target.path != path) return null
    val fallback = (ShareLinks.BASE + path).encodeURLParameter()
    return "intent://${ShareLinks.HOST_NAME}$path#Intent;scheme=https;package=com.commit451.drebin451;" +
        "S.browser_fallback_url=$fallback;end"
}