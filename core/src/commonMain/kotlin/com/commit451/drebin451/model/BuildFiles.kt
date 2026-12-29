package com.commit451.drebin451.model

/** Generic projects cannot collide with Android package names, even for the same owner. */
object BuildFiles {
    const val PROJECT_PREFIX = "project:"
    const val MAX_ICON_BYTES = 2L * 1024 * 1024
    const val MAX_LABEL_LENGTH = 128
    private val projectIdPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
    private val separator = Regex("[^a-z0-9._-]+")

    fun isApk(fileName: String): Boolean = fileName.endsWith(".apk", ignoreCase = true)

    fun isValidProjectId(id: String): Boolean = projectIdPattern.matches(id)

    /** Only a suggestion. Versioned filenames can be grouped with a stable ID of the owner's choice. */
    fun suggestedProjectId(fileName: String): String = fileName.substringBeforeLast('.')
        .ifBlank { fileName }.lowercase().replace(separator, "-")
        .trim('.', '-', '_').take(100)
}

/** Null denotes an Android project, whose identity comes from its manifest. */
val App.projectId: String?
    get() = applicationId.takeIf { it.startsWith(BuildFiles.PROJECT_PREFIX) }
        ?.removePrefix(BuildFiles.PROJECT_PREFIX)

/** Installation is enabled only for files that went through the server's APK parser. */
val AppVersion.isApk: Boolean
    get() = contentType == AppVersion.CONTENT_TYPE_APK && !applicationId.startsWith(BuildFiles.PROJECT_PREFIX)
