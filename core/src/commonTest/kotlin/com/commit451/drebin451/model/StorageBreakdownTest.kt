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
                version(appId = "owner:small", applicationId = "small", bytes = 100),
                version(appId = "owner:large", applicationId = "large", bytes = 300),
                version(appId = "owner:large", applicationId = "large", bytes = 200),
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
            versions = listOf(version(appId = "owner:a", applicationId = "a", bytes = 250)),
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
                version(appId = "owner:orphan", applicationId = "com.example.orphan", bytes = 50),
                version(appId = "other:else", applicationId = "else", bytes = 999, ownerUserId = "other"),
            ),
        )

        assertEquals(1, breakdown.apps.size)
        assertEquals("owner:orphan", breakdown.apps[0].app.id)
        assertEquals("com.example.orphan", breakdown.apps[0].app.label)
        assertEquals(50, breakdown.apps[0].bytes)
        assertEquals(0, breakdown.unaccountedBytes)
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
        applicationId = id.substringAfter(':'),
        ownerUserId = "owner",
        label = label,
        shareId = "share-$id",
    )

    private fun version(
        appId: String,
        applicationId: String,
        bytes: Long,
        ownerUserId: String = "owner",
    ) = AppVersion(
        id = "v-$appId-$bytes",
        appId = appId,
        applicationId = applicationId,
        ownerUserId = ownerUserId,
        fileSizeBytes = bytes,
    )
}
