package com.commit451.drebin451.ui

import com.commit451.drebin451.model.AppVersion

internal fun releaseTitle(version: AppVersion): String = when {
    version.versionName.isNotBlank() -> "v${version.versionName} (${version.versionCode})"
    version.versionCode > 0 -> "Build ${version.versionCode}"
    else -> version.fileName.ifBlank { "Release" }
}

/** Human-readable byte size, e.g. "12.3 MB". Shared by the app + version lists. */
internal fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = listOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val rounded = (value * 10).toLong() / 10.0
    return "$rounded ${units[unit]}"
}
