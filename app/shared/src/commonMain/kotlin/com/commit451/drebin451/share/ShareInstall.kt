package com.commit451.drebin451.share

/** A direct APK install has no store referrer. The browser returns only the original public path. */
object ShareInstall {
    const val START_URL = "${ShareLinks.BASE}/install.html"
    const val RETURN_PATH = "/install-complete"
    private const val PREFIX = "${ShareLinks.BASE}$RETURN_PATH#"

    fun parseCallback(url: String?): ShareTarget? {
        if (url == null || !url.startsWith(PREFIX)) return null
        val path = url.removePrefix(PREFIX)
        return DeepLink.parsePath(path)?.takeIf { it.path == path }
    }
}

/** Only present in a browser; both actions run synchronously in the user's click handler. */
internal class ShareInstallActions(val download: () -> Boolean, val open: (() -> Unit)?)

internal expect fun shareInstallActions(path: String): ShareInstallActions?
