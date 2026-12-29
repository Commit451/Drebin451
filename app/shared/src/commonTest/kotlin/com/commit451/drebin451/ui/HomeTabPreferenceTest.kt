package com.commit451.drebin451.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeTabPreferenceTest {
    @Test
    fun eachLaunchRestoresTheLastSelectionInBothDirections() {
        var stored: String? = null
        fun launch() = HomeTabPreference(read = { stored }, write = { stored = it })

        val first = launch()
        assertEquals(HomeTab.Yours, first.load())
        first.save(HomeTab.Shared)

        val second = launch()
        assertEquals(HomeTab.Shared, second.load())
        second.save(HomeTab.Yours)

        assertEquals(HomeTab.Yours, launch().load())
    }

    @Test
    fun unknownSelectionFallsBackToYoursWithoutWritingOnLaunch() {
        var stored = "unknown"
        val preference = HomeTabPreference(read = { stored }, write = { stored = it })

        assertEquals(HomeTab.Yours, preference.load())
        assertEquals("unknown", stored)
    }

    @Test
    fun unavailableStorageDoesNotPreventOpeningOrSwitchingTabs() {
        val preference = HomeTabPreference(
            read = { error("Storage blocked") },
            write = { error("Storage blocked") },
        )

        assertEquals(HomeTab.Yours, preference.load())
        preference.save(HomeTab.Shared)
    }
}