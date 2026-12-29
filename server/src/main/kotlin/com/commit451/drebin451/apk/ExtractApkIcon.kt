package com.commit451.drebin451.apk

import net.dongliu.apk.parser.ApkFile
import net.dongliu.apk.parser.bean.IconPath
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

private const val MAX_APK_ENTRY_COUNT = 100_000
private const val MAX_MANIFEST_BYTES = 16L * 1024 * 1024
private const val MAX_RESOURCE_TABLE_BYTES = 64L * 1024 * 1024
private const val MAX_RESOURCE_ENTRY_BYTES = 16L * 1024 * 1024
private const val MAX_RESOURCE_TOTAL_BYTES = 256L * 1024 * 1024

/** Optional convenience only. Unreadable or unsupported APKs are still valid release files. */
internal fun extractApkIcon(file: File): ApkIcon? = try {
    validateApkArchive(file)
    ApkFile(file).use { apk -> extractFileIcon(file, apk.iconPaths.orEmpty()) }
} catch (_: Exception) {
    null
}

/**
 * apk-parser inflates manifest/resource/icon ZIP entries into byte arrays. Bound the entries it can
 * reach before invoking it so a small compressed ZIP cannot exhaust the server heap.
 */
private fun validateApkArchive(file: File) {
    try {
        ZipFile(file).use { zip ->
            var entryCount = 0
            var resourceBytes = 0L
            var hasManifest = false
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                entryCount++
                require(entryCount <= MAX_APK_ENTRY_COUNT) { "APK contains too many ZIP entries" }
                val size = entry.size
                require(size >= 0) { "APK contains an entry with an unknown size" }
                when {
                    entry.name == "AndroidManifest.xml" -> {
                        hasManifest = true
                        require(size <= MAX_MANIFEST_BYTES) { "APK manifest is too large" }
                    }
                    entry.name == "resources.arsc" ->
                        require(size <= MAX_RESOURCE_TABLE_BYTES) { "APK resource table is too large" }
                    entry.name.startsWith("res/") -> {
                        require(size <= MAX_RESOURCE_ENTRY_BYTES) { "APK resource entry is too large" }
                        resourceBytes += size
                        require(resourceBytes <= MAX_RESOURCE_TOTAL_BYTES) { "APK resources are too large" }
                    }
                }
            }
            require(hasManifest) { "APK is missing AndroidManifest.xml" }
        }
    } catch (e: IllegalArgumentException) {
        throw e
    } catch (t: Exception) {
        throw IllegalArgumentException("Not a valid APK", t)
    }
}

/** Image content types we recognise from an icon's path; null for anything we shouldn't serve. */
private fun contentTypeForIcon(path: String?): String? =
    when (path?.substringAfterLast('.', "")?.lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "jpg", "jpeg" -> "image/jpeg"
        else -> null
    }

/**
 * File-backed uploads read only one bounded raster icon selected from manifest icon paths. This
 * avoids apk-parser eagerly inflating every icon candidate from an untrusted ZIP.
 */
private fun extractFileIcon(file: File, iconPaths: List<IconPath>): ApkIcon? = try {
    ZipFile(file).use { zip ->
        val candidate = iconPaths.asSequence()
            .distinctBy { it.path }
            .take(512)
            .mapNotNull { iconPath ->
                val contentType = contentTypeForIcon(iconPath.path) ?: return@mapNotNull null
                val entry = zip.getEntry(iconPath.path) ?: return@mapNotNull null
                if (entry.isDirectory || entry.size !in 1..MAX_RESOURCE_ENTRY_BYTES) return@mapNotNull null
                Triple(iconPath, entry, contentType)
            }
            .maxWithOrNull(compareBy<Triple<IconPath, java.util.zip.ZipEntry, String>> { it.first.density }
                .thenBy { it.second.size })
            ?: return null
        val bytes = zip.getInputStream(candidate.second).use {
            it.readBytesBounded(MAX_RESOURCE_ENTRY_BYTES.toInt())
        }
        ApkIcon(bytes, candidate.third)
    }
} catch (t: Exception) {
    null
}

private fun InputStream.readBytesBounded(maxBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        require(output.size() + read <= maxBytes) { "APK icon expands beyond the safe limit" }
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
