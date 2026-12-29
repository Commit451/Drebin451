package com.commit451.drebin451.file

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles

internal const val MAX_NOTE_LENGTH = 2_000

internal fun String.isValidReleaseLabel() = length <= BuildFiles.MAX_LABEL_LENGTH && none { it.isISOControl() }

/** Validate the final set, not just this selection: a ZIP must have distinct, safe leaf names. */
internal fun List<PickedFile>.selectionProblem(addTo: AppVersion? = null): String? {
    val existing = addTo?.files.orEmpty()
    if (isEmpty()) return "Choose at least one file."
    if (size + existing.size > BuildFiles.MAX_FILES) {
        return "A release can have up to ${BuildFiles.MAX_FILES} files."
    }
    val names = existing.mapTo(mutableSetOf()) { it.fileName.lowercase() }
    for (file in this) {
        if (!BuildFiles.isValidFileName(file.fileName)) {
            return "Choose files with plain filenames up to 255 bytes, without path separators or special characters."
        }
        if (!names.add(file.fileName.lowercase())) return "Duplicate filename: ${file.fileName}. Rename one file."
        if (file.sizeBytes == 0L) return "${file.fileName} is empty."
        if (file.sizeBytes > BuildFiles.MAX_FILE_SIZE_BYTES) return "${file.fileName} exceeds the 1 GiB limit per file."
    }
    return null
}

internal data class ReleaseUpload(
    val files: List<PickedFile>,
    val projectId: String = "",
    val projectName: String = "",
    val versionName: String = "",
    val note: String = "",
) : AutoCloseable {
    override fun close() = files.forEach { it.close() }

    /** The detail screens bind the destination; form input can never retarget those requests. */
    fun fields(target: App? = null, addTo: AppVersion? = null): Map<String, String> = buildMap {
        files.selectionProblem(addTo)?.let { throw IllegalArgumentException(it) }
        val id = target?.projectId ?: projectId
        require(BuildFiles.isValidProjectId(id)) { "Enter a valid project ID." }
        put("projectId", id)
        if (target != null) {
            require(target.id.isNotBlank() && target.id.none { it.isISOControl() }) { "Invalid project." }
            put("expectedAppId", target.id)
        }
        if (addTo != null) {
            require(target != null && addTo.appId == target.id && addTo.projectId == id && addTo.id.isNotBlank()) {
                "Choose a release in this project."
            }
            // Adding distributions must never rename the project or replace release metadata.
            return@buildMap
        }
        if (target == null) putLabel("projectName", projectName)
        putLabel("versionName", versionName)
        require(note.length <= MAX_NOTE_LENGTH) { "Use up to $MAX_NOTE_LENGTH characters for the note." }
        if (note.isNotBlank()) put("note", note.trim())
    }
}

private fun MutableMap<String, String>.putLabel(name: String, value: String) {
    if (value.isBlank()) return
    require(value.isValidReleaseLabel()) { "Use up to ${BuildFiles.MAX_LABEL_LENGTH} characters on one line." }
    put(name, value.trim())
}
