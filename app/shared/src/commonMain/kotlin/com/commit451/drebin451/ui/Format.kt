package com.commit451.drebin451.ui

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.isApk
import com.commit451.drebin451.model.projectId

internal val App.displayId: String get() = projectId ?: applicationId
internal val App.displayName: String get() = label.ifBlank { displayId }

internal fun App.latestBuildLabel(): String = buildLabel(
    name = latestVersionName,
    androidCode = latestVersionCode.takeIf { projectId == null },
    fallback = "No versions",
)

internal fun releaseTitle(version: AppVersion): String = buildLabel(
    name = version.versionName,
    androidCode = version.versionCode.takeIf { version.isApk },
    fallback = version.fileName.ifBlank { "Release" },
)

private fun buildLabel(name: String, androidCode: Long?, fallback: String): String = when {
    androidCode == null -> name.ifBlank { fallback }
    name.isNotBlank() -> "v$name ($androidCode)"
    androidCode > 0 -> "Build $androidCode"
    else -> fallback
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
