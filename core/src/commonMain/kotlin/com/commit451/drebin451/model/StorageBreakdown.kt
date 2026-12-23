package com.commit451.drebin451.model

import kotlinx.serialization.Serializable

/**
 * Server-computed breakdown of the signed-in user's upload storage, grouped by owned app.
 * Returned from `GET /v1/user/storage/breakdown`.
 */
@Serializable
data class StorageBreakdown(
    val plan: String = PlanIds.FREE,
    val usedBytes: Long = 0,
    val limitBytes: Long = PlanLimits.FREE_STORAGE_BYTES,
    /**
     * Bytes counted in [usedBytes] that aren't attributed to any current app version row, e.g.
     * legacy uploads recorded before version rows existed or a drifted counter.
     */
    val unaccountedBytes: Long = 0,
    /** Owned apps with at least one uploaded version, largest first. */
    val apps: List<AppStorageUsage> = emptyList(),
)

/** One app's share of the user's upload storage. */
@Serializable
data class AppStorageUsage(
    val app: App = App(),
    val versionCount: Int = 0,
    val bytes: Long = 0,
)

/**
 * Builds the per-app storage breakdown from the user's owned apps and version rows. Versions are
 * grouped by [AppVersion.appId]; an app missing its parent document still appears with a fallback
 * [App] so bytes are never orphaned from the breakdown. Apps are ordered largest-first, then by
 * display name, and [StorageBreakdown.unaccountedBytes] captures any counter/row discrepancy.
 */
fun storageBreakdownFor(
    ownerUserId: String,
    plan: String,
    usedBytes: Long,
    apps: List<App>,
    versions: List<AppVersion>,
): StorageBreakdown {
    val normalizedPlan = PlanLimits.normalized(plan)
    val normalizedUsedBytes = usedBytes.coerceAtLeast(0)
    val appsById = apps.associateBy { it.id }
    val usages = versions
        .filter { it.ownerUserId == ownerUserId }
        .groupBy { it.appId }
        .map { (appId, rows) ->
            val first = rows.first()
            val app = appsById[appId] ?: App(
                id = appId,
                applicationId = first.applicationId,
                ownerUserId = ownerUserId,
                label = first.applicationId,
            )
            AppStorageUsage(
                app = app,
                versionCount = rows.size,
                bytes = rows.sumOf { it.fileSizeBytes.coerceAtLeast(0) },
            )
        }
        .sortedWith(
            compareByDescending<AppStorageUsage> { it.bytes }
                .thenBy { usage -> usage.app.label.ifBlank { usage.app.applicationId } },
        )
    val accountedBytes = usages.sumOf { it.bytes }
    return StorageBreakdown(
        plan = normalizedPlan,
        usedBytes = normalizedUsedBytes,
        limitBytes = PlanLimits.storageQuotaBytes(normalizedPlan),
        unaccountedBytes = (normalizedUsedBytes - accountedBytes).coerceAtLeast(0),
        apps = usages,
    )
}
