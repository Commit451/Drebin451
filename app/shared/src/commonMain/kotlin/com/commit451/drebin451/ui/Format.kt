package com.commit451.drebin451.ui

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion

internal val App.displayName: String get() = label.ifBlank { projectId }

internal fun App.sharingLabel(): String = if (sharedVia.isEmpty()) {
    "Shared by ${ownerName.ifBlank { "another user" }}"
} else {
    val source = ownerName.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
    "Via ${sharedVia.joinToString()}$source" + if (shareId.isNotBlank()) " • Also shared directly" else ""
}

internal fun App.removeShareMessage(): String = if (sharedVia.isEmpty()) {
    "\"$displayName\" will be removed from your Shared tab. The owner's files won't change."
} else {
    "Remove your direct link to \"$displayName\"? You'll still have access through ${sharedVia.joinToString()}."
}

/** Organization access is independent of a saved share link. */
internal fun List<App>.withoutDirectShare(id: String): List<App> = mapNotNull {
    when {
        it.id != id -> it
        it.sharedVia.isNotEmpty() -> it.copy(shareId = "")
        else -> null
    }
}

internal fun App.releaseSummary(): String = when {
    versionCount == 0 -> "No releases"
    latestVersionName.isBlank() -> releaseCountLabel(versionCount)
    else -> "${releaseCountLabel(versionCount)} • Latest: $latestVersionName"
}

internal fun releaseCountLabel(count: Int) = if (count == 1) "1 release" else "$count releases"

internal fun fileCountLabel(count: Int) = if (count == 1) "1 file" else "$count files"

internal fun releaseTitle(version: AppVersion): String = version.versionName.ifBlank {
    version.files.singleOrNull()?.fileName?.takeIf { it.isNotBlank() } ?: "Release"
}

internal fun AppVersion.fileSummary() = "${fileCountLabel(files.size)} • ${formatSize(totalBytes)}"

/** Human-readable byte size, e.g. "12.3 MiB". Shared by the app + version lists. */
internal fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "${bytes.coerceAtLeast(0)} B"
    val units = listOf("B", "KiB", "MiB", "GiB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val rounded = (value * 10).toLong() / 10.0
    return "$rounded ${units[unit]}"
}
