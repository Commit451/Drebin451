package com.commit451.drebin451.ui

import com.commit451.drebin451.model.PlanIds
import com.commit451.drebin451.model.PlanLimits
import com.commit451.drebin451.model.User
import kotlin.test.Test
import kotlin.test.assertEquals

class StorageUsageStateTest {

    @Test
    fun storageFraction_clampsToValidRange() {
        assertEquals(0.5f, storageFraction(bytes = 50, total = 100))
        assertEquals(1f, storageFraction(bytes = 150, total = 100))
        assertEquals(0f, storageFraction(bytes = 0, total = 100))
        assertEquals(0f, storageFraction(bytes = 50, total = 0))
    }

    @Test
    fun storagePercent_roundsAndClamps() {
        assertEquals(33, storagePercent(bytes = 1, total = 3))
        assertEquals(100, storagePercent(bytes = 300, total = 100))
        assertEquals(0, storagePercent(bytes = 0, total = 100))
        assertEquals(0, storagePercent(bytes = 100, total = 0))
    }

    @Test
    fun releaseCountLabel_pluralizes() {
        assertEquals("1 release", releaseCountLabel(1))
        assertEquals("3 releases", releaseCountLabel(3))
    }

    @Test
    fun storageUsageSummary_usesPlanQuota() {
        val free = User(plan = PlanIds.FREE, releaseStorageBytes = 0)
        val pro = User(plan = PlanIds.PRO, releaseStorageBytes = PlanLimits.FREE_STORAGE_BYTES)

        assertEquals(
            "0 B of ${formatSize(PlanLimits.FREE_STORAGE_BYTES)} used",
            free.storageUsageSummary(),
        )
        assertEquals(
            "1.0 GiB of ${formatSize(PlanLimits.PRO_STORAGE_BYTES)} used",
            pro.storageUsageSummary(),
        )
    }
}
