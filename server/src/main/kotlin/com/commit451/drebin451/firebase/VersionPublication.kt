package com.commit451.drebin451.firebase

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.ReleaseFile
import com.commit451.drebin451.model.User
import java.text.Normalizer

internal sealed class UploadPolicy(val acknowledgement: String) {
    data object Append : UploadPolicy("append")
    data object KeepLatest : UploadPolicy("keep-latest")
    data class Replace(val releaseId: String) : UploadPolicy("replace")
    data class Edit(val releaseId: String, val replaceFileId: String? = null) :
        UploadPolicy(if (replaceFileId == null) "add-files" else "replace-file")
}

internal class BuildNotFound : RuntimeException("Release or file not found in this project.")
internal class ProjectNotFound : RuntimeException("Project not found.")
internal class ProjectForbidden(message: String = "Only the project owner may make changes.") : RuntimeException(message)
internal class InvalidRelease(message: String) : IllegalArgumentException(message)

internal data class ProjectIcon(val url: String, val path: String)

internal fun App.withIcon(icon: ProjectIcon?): App = copy(
    imageUrl = icon?.url.orEmpty(),
    iconStoragePath = icon?.path.orEmpty(),
    iconRemoved = icon == null,
)

/** The project may have acquired a manual icon while a release was uploading. */
internal fun App?.acceptsLauncherIcon() = this == null || (imageUrl.isBlank() && !iconRemoved)

internal fun validateFiles(files: List<ReleaseFile>) {
    if (files.size !in 1..BuildFiles.MAX_FILES) {
        throw InvalidRelease("A release needs 1–${BuildFiles.MAX_FILES} files.")
    }
    val names = mutableSetOf<String>()
    for (file in files) {
        if (!BuildFiles.isValidFileName(file.fileName) || file.fileSizeBytes !in 1..BuildFiles.MAX_FILE_SIZE_BYTES) {
            throw InvalidRelease("Use non-empty files up to 1 GiB with portable filenames.")
        }
        val key = Normalizer.normalize(file.fileName, Normalizer.Form.NFC).uppercase().lowercase()
        if (!names.add(key)) throw InvalidRelease("Each file in a release must have a distinct name.")
    }
}

internal data class Publication(
    val app: App,
    val version: AppVersion,
    val retiredReleases: List<AppVersion>,
    val retiredFiles: List<ReleaseFile>,
    val usedBytes: Long,
)

/**
 * Pure transaction plan. [history] contains only the target for a targeted change, all releases
 * for retention, and nothing for a normal publish. An edit never turns an old release into latest.
 */
internal fun planPublication(
    user: User,
    existing: App?,
    history: List<AppVersion>,
    upload: AppVersion,
    label: String?,
    launcherIcon: ProjectIcon?,
    policy: UploadPolicy,
    newShareId: () -> String,
): Publication {
    val appId = Firebasis.appDocId(user.uid, upload.projectId)
    if (upload.ownerUserId != user.uid || upload.appId != appId ||
        (existing != null && (existing.ownerUserId != user.uid || existing.id != appId)) ||
        history.any { it.ownerUserId != user.uid || it.appId != appId }
    ) throw ProjectForbidden()
    validateFiles(upload.files)
    val now = maxOf(upload.createdAt, (existing?.updatedAt ?: 0L) + 1)
    val base = existing ?: App(
        id = appId, projectId = upload.projectId, label = upload.projectId,
        ownerUserId = user.uid, createdAt = now, shareId = newShareId(), instanceId = upload.id,
    )
    fun target(id: String) = history.singleOrNull { existing != null && it.id == id } ?: throw BuildNotFound()
    val retiredReleases = when (policy) {
        UploadPolicy.KeepLatest -> history
        is UploadPolicy.Replace -> listOf(target(policy.releaseId))
        else -> emptyList()
    }
    val retiredFiles = retiredReleases.flatMap { it.files }.toMutableList()
    val release: AppVersion
    val project: App
    if (policy is UploadPolicy.Edit) {
        val prior = target(policy.releaseId)
        val files = prior.files.toMutableList()
        if (policy.replaceFileId == null) {
            files.addAll(upload.files)
        } else {
            if (upload.files.size != 1) throw InvalidRelease("Replace a file with exactly one file.")
            val index = files.indexOfFirst { it.id == policy.replaceFileId }
            if (index < 0) throw BuildNotFound()
            retiredFiles += files.set(index, upload.files.single())
        }
        validateFiles(files)
        release = prior.copy(files = files, updatedAt = now)
        project = base.copy(updatedAt = now)
    } else {
        release = upload.copy(createdAt = now, updatedAt = now)
        project = base.copy(
            ownerName = user.displayName,
            label = label ?: base.label,
            latestVersionName = release.versionName,
            versionCount = if (policy == UploadPolicy.KeepLatest) 1 else base.versionCount + 1 - retiredReleases.size,
            updatedAt = now,
        )
    }
    // Never double-charge unchanged siblings. Only removed bytes may offset the new objects.
    val remaining = storageUsedBytesAfterRelease(user.releaseStorageBytes, retiredFiles.sumOf { it.fileSizeBytes })
    return Publication(
        app = if (launcherIcon != null && project.acceptsLauncherIcon()) project.withIcon(launcherIcon) else project,
        version = release,
        retiredReleases = retiredReleases,
        retiredFiles = retiredFiles,
        usedBytes = storageUsedBytesAfterReserve(user.plan, remaining, upload.totalBytes),
    )
}
