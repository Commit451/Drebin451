package com.commit451.drebin451.share

/** Project shares and release notifications both use verified HTTPS App Links. */
object DeepLink {
    private val publicSegment = Regex("[A-Za-z0-9_-]{1,128}")

    fun parse(url: String?): ShareTarget? {
        if (url == null || !url.startsWith("${ShareLinks.BASE}/")) return null
        return parsePath(url.removePrefix(ShareLinks.BASE))
    }

    /**
     * Parses just the path of a link (no scheme/host) into a [ShareTarget], or null. Accepts
     * `app/{shareId}` and `app/{shareId}/releases/{versionId}` with an optional leading slash and
     * trailing query/fragment. Host-agnostic:
     * used on web, where the page is served from the hosting domain (not [ShareLinks.HOST_NAME])
     * but the path — e.g. `window.location.pathname` — is still ours.
     */
    fun parsePath(path: String?): ShareTarget? {
        if (path.isNullOrBlank()) return null
        val cleaned = path.substringBefore('?').substringBefore('#')
        val segments = cleaned.removePrefix("/").removeSuffix("/").split('/')
        if (segments.firstOrNull() != "app" || segments.any { !publicSegment.matches(it) }) return null
        return when {
            segments.size == 2 -> ShareTarget.App(segments[1])
            segments.size == 4 && segments[2] == "releases" -> ShareTarget.Release(
                shareId = segments[1],
                versionId = segments[3],
            )

            else -> null
        }
    }
}
