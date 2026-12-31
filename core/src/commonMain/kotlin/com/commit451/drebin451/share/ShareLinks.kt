package com.commit451.drebin451.share

/** Notifications and invitation links use one URL format, but only a share ID grants access. */
object ShareLinks {
    const val HOST_NAME = "drebin451.com"
    const val BASE = "https://$HOST_NAME"

    fun appUrl(shareId: String): String {
        require(shareId.isNotBlank()) { "shareId is required" }
        return "$BASE/app/$shareId"
    }

    fun releaseUrl(shareId: String, versionId: String): String {
        require(shareId.isNotBlank()) { "shareId is required" }
        require(versionId.isNotBlank()) { "versionId is required" }
        return "$BASE/app/$shareId/releases/$versionId"
    }
}
