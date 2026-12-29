package com.commit451.drebin451.file

import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.isApk

/** Only ever suggest a leaf name to the system picker or browser, never a server-supplied path. */
internal fun AppVersion.downloadFileName(): String {
    fileName.leafName()?.let { return it }
    val base = applicationId.removePrefix(BuildFiles.PROJECT_PREFIX).leafName() ?: id.leafName()
    if (!isApk) return base ?: "download"
    val apk = base ?: "app"
    return if (BuildFiles.isApk(apk)) apk else "$apk.apk"
}

private fun String.leafName(): String? = substringAfterLast('/').substringAfterLast('\\')
    .filterNot { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
    .takeUnless { it.isBlank() || it == "." || it == ".." }
