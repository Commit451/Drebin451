package com.commit451.drebin451.model

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** A release groups independently downloadable files behind one link and one release note. */
@Serializable
data class AppVersion(
    val id: String = "",
    val appId: String = "",
    @Required val projectId: String = "",
    val ownerUserId: String = "",
    val versionName: String = "",
    val note: String = "",
    @Required val files: List<ReleaseFile> = emptyList(),
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
) {
    /** Derived, never persisted or sent as another independently mutable counter. */
    val totalBytes: Long get() = files.sumOf { it.fileSizeBytes }
    val archiveFileName: String get() = "$projectId-$id.zip"
}

/** Storage keys are private. Only the authenticated release routes serve the bytes. */
@Serializable
data class ReleaseFile(
    val id: String = "",
    val fileName: String = "",
    val fileSizeBytes: Long = 0,
    @Transient val storagePath: String = "",
)
