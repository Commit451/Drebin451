package com.commit451.drebin451.ui

import com.commit451.drebin451.file.PickedFile
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.ReleaseFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProjectPresentationTest {
    private val project = App(id = "me:arcade", projectId = "arcade", ownerUserId = "me", versionCount = 1)
    private val build = AppVersion(
        id = "release",
        appId = project.id,
        projectId = project.projectId,
        files = listOf(ReleaseFile("desktop", "arcade.dmg", 512), ReleaseFile("mobile", "arcade.apk", 512)),
    )

    @Test
    fun projectCountsReleasesAndEachReleaseCountsAllItsFiles() {
        assertEquals("arcade", project.displayName)
        assertEquals("Arcade", project.copy(label = "Arcade").displayName)
        assertEquals("1 release", project.releaseSummary())
        assertEquals("No releases", App().releaseSummary())
        assertEquals("3 releases • Latest: 2.0", project.copy(versionCount = 3, latestVersionName = "2.0").releaseSummary())
        assertEquals("2 files • 1.0 KiB", build.fileSummary())
        assertEquals("Release", releaseTitle(build))
        val single = build.copy(files = build.files.takeLast(1))
        assertEquals("1 file • 512 B", single.fileSummary())
        assertEquals("arcade.apk", releaseTitle(single))
        assertEquals("1.0", releaseTitle(build.copy(versionName = "1.0")))
        assertEquals("v1.0", releaseTitle(build.copy(versionName = "v1.0")))
    }

    @Test
    fun projectRenamesAreOwnerOnlyAndNamesMustBeNonBlankDifferentAndSingleLine() {
        val state = AppDetailState(app = project.copy(label = "Arcade"), renameDraft = "Orbit 🎮")
        assertTrue(state.canEditProject("me"))
        assertFalse(state.canEditProject("other"))
        assertFalse(state.canEditProject(null))
        assertFalse(state.copy(uploading = true).canEditProject("me"))
        assertFalse(state.copy(updatingProject = true).canEditProject("me"))
        assertFalse(state.copy(deleted = true).canEditProject("me"))
        assertTrue(state.canSaveName)
        assertFalse(state.copy(updatingProject = true).canSaveName)
        for (invalid in listOf(null, "", "  ", " Arcade ", "two\nlines", "a\u2028b", "x".repeat(129))) {
            assertFalse(state.copy(renameDraft = invalid).canSaveName)
        }
        assertTrue(state.copy(renameDraft = "🎮".repeat(128)).canSaveName)
        assertFalse(state.copy(renameDraft = "🎮".repeat(129)).canSaveName)
    }

    @Test
    fun projectSubtitlesDescribeReleasesNotTechnicalIds() {
        val app = project.copy(projectId = "com.example.unrelated", label = "Arcade", latestVersionName = "Beta")
        assertEquals("Arcade", app.displayName)
        assertEquals("1 release • Latest: Beta", app.releaseSummary())
        assertEquals("1 release", releaseCountLabel(app.versionCount))
    }

    @Test
    fun fileEditsUpdateOnlyOneRowWithoutChangingPaginationOrCount() {
        val other = build.copy(id = "other")
        val before = AppDetailState(project, listOf(build, other), nextPageToken = "p2")
        val after = build.copy(files = build.files.dropLast(1))
        assertEquals(before.copy(versions = listOf(after, other)), before.withUpdatedRelease(after))
        assertEquals(before, before.withUpdatedRelease(after.copy(appId = "other")))
        assertEquals(before, before.withUpdatedRelease(after.copy(id = "not-loaded")))
    }

    @Test
    fun fileEditingRequiresOwnershipDestinationAndAnIdleScreen() {
        val detail = ReleaseDetailState(project, build)
        assertTrue(detail.canManage("me"))
        assertFalse(detail.canManage("other"))
        assertFalse(detail.copy(release = build.copy(appId = "different")).canManage("me"))
        assertFalse(detail.copy(uploading = true).canManage("me"))
        assertFalse(detail.copy(removing = true).canManage("me"))
    }

    @Test
    fun quotaCoversTheSumOfNewFilesNotTheExistingRelease() {
        val pair = listOf(PickedFile("a", 800, "1"), PickedFile("b", 224, "2"))
        assertEquals("1.0 KiB", pair.uploadSizeLabel())
        assertFalse(pair.exceedQuota(1024))
        assertTrue(pair.exceedQuota(1023))
        val mixed = pair + PickedFile("unknown", -1, "3")
        assertEquals("At least 1.0 KiB", mixed.uploadSizeLabel())
        assertTrue(mixed.exceedQuota(1024))
        assertFalse(mixed.exceedQuota(1025))
        assertEquals("Size unknown", mixed.takeLast(1).uploadSizeLabel())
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
