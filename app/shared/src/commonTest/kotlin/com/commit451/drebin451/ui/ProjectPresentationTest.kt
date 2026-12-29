package com.commit451.drebin451.ui

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProjectPresentationTest {
    private val project = App(applicationId = "project:arcade", ownerUserId = "me", latestVersionName = "game.exe")
    private val build = AppVersion(
        applicationId = project.applicationId,
        contentType = AppVersion.CONTENT_TYPE_BINARY,
        fileName = "arcade.dmg",
    )

    @Test
    fun noAndroidPrefixesOrVersionCodesOnGenericBuilds() {
        assertEquals("arcade", project.displayName)
        assertEquals("arcade", project.displayId)
        assertEquals("Arcade", project.copy(label = "Arcade").displayName)
        assertEquals("game.exe", project.latestBuildLabel())
        assertEquals("arcade.dmg", releaseTitle(build))
        assertEquals("Preview", releaseTitle(build.copy(versionName = "Preview")))
        assertEquals("v1.0", releaseTitle(build.copy(versionName = "v1.0")))
        assertEquals("v1.0 (12)", releaseTitle(AppVersion(versionName = "1.0", versionCode = 12)))
        assertEquals("Build 12", App(latestVersionCode = 12).latestBuildLabel())
    }

    @Test
    fun onlyTheSignedInOwnerCanManageFilesAndIcons() {
        assertTrue(project.isOwnedBy("me"))
        assertFalse(project.isOwnedBy("other"))
        assertFalse(project.isOwnedBy(null))
        assertFalse(App().isOwnedBy(""))
    }

    @Test
    fun genericCleanupKeepsTheMostRecentlyUploadedFile() {
        val old = build.copy(id = "old", createdAt = 100, versionName = "Z")
        val latest = build.copy(id = "latest", createdAt = 200, versionName = "A")
        val options = BuildDeletionOptions(listOf(old, latest))
        assertEquals(latest, options.latest)
        assertEquals(listOf(old), options.allButLatest)
    }
}
