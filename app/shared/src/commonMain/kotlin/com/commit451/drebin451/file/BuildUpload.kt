package com.commit451.drebin451.file

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.projectId
import kotlin.io.encoding.Base64

/** The extension chooses the server parser. A ZIP, including an IPA, stays a single opaque file. */
internal fun PickedFile.buildProblem(target: App?): String? = when {
    fileName.isBlank() -> "Choose a file with a name."
    sizeBytes == 0L -> "The selected file is empty."
    sizeBytes > AppVersion.MAX_FILE_SIZE_BYTES -> "Choose a file no larger than 1 GiB."
    target == null -> null
    target.projectId == null && !BuildFiles.isApk(fileName) ->
        "This Android project only accepts APKs. Upload other files from Yours."
    target.projectId != null && BuildFiles.isApk(fileName) ->
        "APKs have their own Android projects. Upload this APK from Yours."
    else -> null
}

internal data class BuildUpload(
    val file: PickedFile,
    val projectId: String = "",
    val projectName: String = "",
    val versionName: String = "",
) {
    /** Construct the same raw-body headers on both platforms, including the legacy APK contract. */
    fun headers(target: App?): Map<String, String> = buildMap {
        file.buildProblem(target)?.let { throw IllegalArgumentException(it) }
        if (target != null) {
            require(target.id.isNotBlank() && target.id.all { it in '!'..'~' }) { "Invalid project." }
            put("X-Expected-App-Id", target.id)
        }
        if (BuildFiles.isApk(file.fileName)) {
            put("Content-Type", AppVersion.CONTENT_TYPE_APK)
            put("X-Apk-File-Name-Base64", file.fileName.base64())
        } else {
            // A detail upload always uses the existing identity and never renames the project.
            val id = target?.projectId ?: projectId
            require(BuildFiles.isValidProjectId(id)) { "Enter a valid project ID." }
            put("Content-Type", AppVersion.CONTENT_TYPE_BINARY)
            put("X-File-Name-Base64", file.fileName.base64())
            put("X-Project-Id", id)
            if (target == null) putLabel("X-Project-Name-Base64", projectName)
            putLabel("X-Version-Name-Base64", versionName)
        }
    }
}

internal fun String.isValidBuildLabel() = length <= BuildFiles.MAX_LABEL_LENGTH && none { it.isISOControl() }

private fun MutableMap<String, String>.putLabel(name: String, value: String) {
    val label = value.trim()
    if (label.isEmpty()) return
    require(label.isValidBuildLabel()) {
        "Use up to ${BuildFiles.MAX_LABEL_LENGTH} characters on one line."
    }
    put(name, label.base64())
}

private fun String.base64() = Base64.Default.encode(encodeToByteArray())

internal fun PickedFile.iconHeaders(): Map<String, String> {
    // A provider can report -1 until the stream is opened. Enforce the byte limit there too;
    // the backend validates actual image bytes and dimensions, never just a file extension.
    require(sizeBytes != 0L && sizeBytes <= BuildFiles.MAX_ICON_BYTES) {
        "Choose a non-empty PNG or JPEG no larger than 2 MiB."
    }
    return mapOf("Content-Type" to AppVersion.CONTENT_TYPE_BINARY)
}
