package com.commit451.drebin451.firebase

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.User
import com.commit451.drebin451.model.isApk

internal sealed class UploadPolicy(val acknowledgement: String) {
    data object Append : UploadPolicy("append")
    data object KeepLatest : UploadPolicy("keep-latest")
    data class Replace(val versionId: String) : UploadPolicy("replace")
}

internal class BuildNotFound : RuntimeException("Build not found in this project.")
internal class ProjectNotFound : RuntimeException("Project not found.")
internal class ProjectForbidden : RuntimeException("Only the project owner may make changes.")

internal data class ProjectIcon(val url: String, val path: String)

internal fun App.withIcon(icon: ProjectIcon?): App = copy(
    imageUrl = icon?.url.orEmpty(),
    iconStoragePath = icon?.path.orEmpty(),
    iconRemoved = icon == null,
)

/** The first APK icon may be staged concurrently with a manual edit. The current row wins. */
internal fun App?.acceptsLauncherIcon() = this == null || (imageUrl.isBlank() && !iconRemoved)

internal data class Publication(
    val app: App,
    val version: AppVersion,
    val retired: List<AppVersion>,
    val usedBytes: Long,
)

/**
 * Pure transaction body. Append doesn't need a history scan. Retention always uses the complete
 * transaction snapshot, not a paginated listing or a stale client view of the previous latest.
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
    val appId = Firebasis.appDocId(user.uid, upload.applicationId)
    if (upload.ownerUserId != user.uid || upload.appId != appId ||
        (existing != null && (existing.ownerUserId != user.uid || existing.id != appId)) ||
        history.any { it.ownerUserId != user.uid || it.appId != appId }
    ) throw ProjectForbidden()

    val retired = when (policy) {
        UploadPolicy.Append -> emptyList()
        UploadPolicy.KeepLatest -> history
        is UploadPolicy.Replace -> listOf(
            history.singleOrNull { it.id == policy.versionId } ?: throw BuildNotFound(),
        )
    }
    // Charge only the net increase, including when the account was exactly at its limit.
    val remainingBytes = storageUsedBytesAfterRelease(user.storageUsedBytes, retired.sumOf { it.fileSizeBytes })
    val usedBytes = storageUsedBytesAfterReserve(user.plan, remainingBytes, upload.fileSizeBytes)

    // A retry or same-millisecond concurrent publish must sort after the build it supersedes.
    val now = maxOf(upload.createdAt, (existing?.updatedAt ?: 0L) + 1)
    val version = upload.copy(createdAt = now, updatedAt = now)
    val base = existing ?: App(
        id = appId,
        applicationId = version.applicationId,
        ownerUserId = user.uid,
        createdAt = now,
    )
    val previous = when (policy) {
        UploadPolicy.Append -> base
        UploadPolicy.KeepLatest -> base.withRecomputedVersionAggregate(emptyList())
        is UploadPolicy.Replace -> base.withRecomputedVersionAggregate(history.filterNot { it.id == policy.versionId })
    }
    val current = !version.isApk || previous.versionCount == 0 || version.versionCode >= previous.latestVersionCode
    val app = previous.copy(
        ownerName = user.displayName,
        label = if (current && label != null) label else previous.label.ifBlank {
            version.fileName.substringBeforeLast('.').ifBlank { version.fileName }
        },
        latestVersionName = if (current) version.versionName else previous.latestVersionName,
        latestVersionCode = if (current) version.versionCode else previous.latestVersionCode,
        versionCount = previous.versionCount + 1,
        shareId = previous.shareId.ifBlank(newShareId),
        updatedAt = now,
    )
    return Publication(
        app = if (launcherIcon != null && app.acceptsLauncherIcon()) app.withIcon(launcherIcon) else app,
        version = version,
        retired = retired,
        usedBytes = usedBytes,
    )
}
