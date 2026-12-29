package com.commit451.drebin451.model

import kotlin.test.Test
import kotlin.test.assertEquals

class StorageBreakdownTest {

    @Test
    fun breakdown_groupsVersionsByAppLargestFirst() {
        val small = app(id = "owner:small", label = "Small")
        val large = app(id = "owner:large", label = "Large")
        val breakdown = storageBreakdownFor(
            ownerUserId = "owner",
            plan = PlanIds.FREE,
            usedBytes = 600,
            apps = listOf(small, large),
            versions = listOf(
                version(appId = "owner:small", projectId = "small", bytes = 100),
                version(appId = "owner:large", projectId = "large", bytes = 300),
                version(appId = "owner:large", projectId = "large", bytes = 200),
            ),
        )

        assertEquals("Large", breakdown.apps[0].app.label)
        assertEquals(500, breakdown.apps[0].bytes)
        assertEquals(2, breakdown.apps[0].versionCount)
        assertEquals("Small", breakdown.apps[1].app.label)
        assertEquals(100, breakdown.apps[1].bytes)
        assertEquals(1, breakdown.apps[1].versionCount)
        assertEquals(0, breakdown.unaccountedBytes)
        assertEquals(PlanLimits.FREE_STORAGE_BYTES, breakdown.limitBytes)
    }

    @Test
    fun breakdown_reportsCounterBytesNotBackedByVersions() {
        val breakdown = storageBreakdownFor(
            ownerUserId = "owner",
            plan = PlanIds.FREE,
            usedBytes = 700,
            apps = listOf(app(id = "owner:a", label = "A")),
            versions = listOf(version(appId = "owner:a", projectId = "a", bytes = 250)),
        )

        assertEquals(700, breakdown.usedBytes)
        assertEquals(450, breakdown.unaccountedBytes)
    }

    @Test
    fun breakdown_ignoresOtherUsersVersionsAndFallsBackWhenAppDocIsMissing() {
        val breakdown = storageBreakdownFor(
            ownerUserId = "owner",
            plan = PlanIds.FREE,
            usedBytes = 50,
            apps = emptyList(),
            versions = listOf(
                version(appId = "owner:orphan", projectId = "com.example.orphan", bytes = 50),
                version(appId = "other:else", projectId = "else", bytes = 999, ownerUserId = "other"),
            ),
        )

        assertEquals(1, breakdown.apps.size)
        assertEquals("owner:orphan", breakdown.apps[0].app.id)
        assertEquals("com.example.orphan", breakdown.apps[0].app.label)
        assertEquals(50, breakdown.apps[0].bytes)
        assertEquals(true, breakdown.apps[0].appMissing)
        assertEquals(0, breakdown.unaccountedBytes)
    }

    @Test
    fun breakdown_flagsCounterLowerThanVersionTotal() {
        val breakdown = storageBreakdownFor(
            ownerUserId = "owner",
            plan = PlanIds.FREE,
            usedBytes = 100,
            apps = listOf(
                app(id = "owner:one", label = "One"),
                app(id = "owner:two", label = "Two"),
            ),
            versions = listOf(
                version(appId = "owner:one", projectId = "one", bytes = 80),
                version(appId = "owner:two", projectId = "two", bytes = 80),
            ),
        )

        assertEquals(100, breakdown.usedBytes)
        assertEquals(160, breakdown.accountedBytes())
        assertEquals(0, breakdown.unaccountedBytes)
        assertEquals(true, breakdown.hasCounterMismatch())
    }

    @Test
    fun breakdown_doesNotFlagMismatchWhenCounterMatchesOrExceedsAppTotal() {
        val breakdown = storageBreakdownFor(
            ownerUserId = "owner",
            plan = PlanIds.FREE,
            usedBytes = 200,
            apps = listOf(app(id = "owner:one", label = "One")),
            versions = listOf(version(appId = "owner:one", projectId = "one", bytes = 100)),
        )

        assertEquals(100, breakdown.accountedBytes())
        assertEquals(100, breakdown.unaccountedBytes)
        assertEquals(false, breakdown.hasCounterMismatch())
    }

    @Test
    fun breakdown_usesProQuotaForProUsers() {
        val breakdown = storageBreakdownFor(
            ownerUserId = "owner",
            plan = PlanIds.PRO,
            usedBytes = 0,
            apps = emptyList(),
            versions = emptyList(),
        )

        assertEquals(PlanIds.PRO, breakdown.plan)
        assertEquals(PlanLimits.PRO_STORAGE_BYTES, breakdown.limitBytes)
        assertEquals(emptyList(), breakdown.apps)
    }

    private fun app(id: String, label: String) = App(
        id = id,
        projectId = id.substringAfter(':'),
        ownerUserId = "owner",
        label = label,
        shareId = "share-$id",
    )

    private fun version(
        appId: String,
        projectId: String,
        bytes: Long,
        ownerUserId: String = "owner",
    ) = AppVersion(
        id = "v-$appId-$bytes",
        appId = appId,
        projectId = projectId,
        ownerUserId = ownerUserId,
        files = listOf(ReleaseFile(fileSizeBytes = bytes - 1), ReleaseFile(fileSizeBytes = 1)),
    )
}
