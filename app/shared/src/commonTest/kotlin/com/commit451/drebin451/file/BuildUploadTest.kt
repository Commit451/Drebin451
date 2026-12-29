package com.commit451.drebin451.file

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.isApk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BuildUploadTest {
    private val android = App(id = "me:com.runner", applicationId = "com.runner")
    private val project = App(id = "me:project:Runner.v2", applicationId = "project:Runner.v2")
    private fun pick(name: String, size: Long = 123) = PickedFile(name, size, "handle")

    @Test
    fun apkKeepsManifestIdentityAndLegacyHeaders() {
        val upload = BuildUpload(pick("Runner.APK"), projectId = "ignored", versionName = "ignored")
        val expected = mapOf(
            "Content-Type" to "application/vnd.android.package-archive",
            "X-Apk-File-Name-Base64" to "UnVubmVyLkFQSw==",
        )
        assertEquals(expected, upload.headers(null))
        assertEquals(expected + ("X-Expected-App-Id" to android.id), upload.headers(android))
    }

    @Test
    fun genericHeadersUsePlainStableIdAndUtf8Metadata() {
        val upload = BuildUpload(pick("Ångström 🎮.dmg"), "Runner.v2", "我的游戏", " α 1.0 ")
        assertEquals(
            mapOf(
                "Content-Type" to "application/octet-stream",
                "X-File-Name-Base64" to "w4VuZ3N0csO2bSDwn46uLmRtZw==",
                "X-Project-Id" to "Runner.v2",
                "X-Project-Name-Base64" to "5oiR55qE5ri45oiP",
                "X-Version-Name-Base64" to "zrEgMS4w",
            ),
            upload.headers(null),
        )
    }

    @Test
    fun renamedOrDifferentFilesInDetailCannotRetargetOrRenameTheProject() {
        val upload = BuildUpload(pick("Game.zip"), "different", "New name", "  ")
        assertEquals(
            mapOf(
                "Content-Type" to "application/octet-stream",
                "X-File-Name-Base64" to "R2FtZS56aXA=",
                "X-Project-Id" to "Runner.v2",
                "X-Expected-App-Id" to project.id,
            ),
            upload.headers(project),
        )
        for (name in listOf("windows.exe", "iOS.ipa", "installer.DMG", "plain", "an.apk.zip")) {
            val headers = BuildUpload(pick(name), versionName = "α 1.0").headers(project)
            assertEquals("Runner.v2", headers["X-Project-Id"])
            assertEquals("zrEgMS4w", headers["X-Version-Name-Base64"])
            assertNull(headers["X-Project-Name-Base64"])
        }
    }

    @Test
    fun rejectsCrossTypeSelectionAndInvalidTargetBeforeSendingAnything() {
        assertFailsWith<IllegalArgumentException> { BuildUpload(pick("test.aPk")).headers(project) }
        assertFailsWith<IllegalArgumentException> { BuildUpload(pick("test.zip")).headers(android) }
        for (badId in listOf("", "owner:app\nheader: x")) {
            assertFailsWith<IllegalArgumentException> {
                BuildUpload(pick("test.apk")).headers(android.copy(id = badId))
            }
        }
    }

    @Test
    fun enforcesLimitsButSupportsUnknownLengthProviders() {
        val upload = BuildUpload(pick("Game.zip", AppVersion.MAX_FILE_SIZE_BYTES), "g", "", " ")
        val headers = upload.headers(null)
        assertNull(headers["X-Project-Name-Base64"])
        assertNull(headers["X-Version-Name-Base64"])
        assertEquals(headers, upload.copy(file = pick("Game.zip", -1)).headers(null))
        for (size in listOf(0L, AppVersion.MAX_FILE_SIZE_BYTES + 1)) {
            assertFailsWith<IllegalArgumentException> { upload.copy(file = pick("Game.zip", size)).headers(null) }
        }
        for (id in listOf("", "project:game", "-bad", "my game", "a".repeat(101))) {
            assertFailsWith<IllegalArgumentException> { upload.copy(projectId = id).headers(null) }
        }
        val limit = "z".repeat(BuildFiles.MAX_LABEL_LENGTH)
        upload.copy(projectName = limit, versionName = limit).headers(null)
        assertFailsWith<IllegalArgumentException> { upload.copy(projectName = limit + "x").headers(null) }
        assertFailsWith<IllegalArgumentException> { upload.copy(versionName = limit + "x").headers(project) }
    }

    @Test
    fun iconsHaveTheirOwnSizeLimitAndNoBuildHeaders() {
        val expected = mapOf("Content-Type" to "application/octet-stream")
        assertEquals(expected, pick("icon.png", BuildFiles.MAX_ICON_BYTES).iconHeaders())
        assertEquals(expected, pick("icon.jpeg", -1).iconHeaders())
        assertFailsWith<IllegalArgumentException> { pick("icon.png", 0).iconHeaders() }
        assertFailsWith<IllegalArgumentException> { pick("icon.jpg", BuildFiles.MAX_ICON_BYTES + 1).iconHeaders() }
    }

    @Test
    fun downloadsKeepOriginalNameWithoutTrustingPathsOrInferringInstallability() {
        val release = AppVersion(applicationId = project.applicationId, contentType = AppVersion.CONTENT_TYPE_BINARY)
        for (name in listOf("Ångström 🎮.dmg", "Game.ipa", "data.zip", "readme", "app.apk")) {
            assertEquals(name, release.copy(fileName = name).downloadFileName())
        }
        assertEquals("Runner.v2", release.downloadFileName())
        assertEquals("safe.exe", release.copy(fileName = "../a\\safe.exe").downloadFileName())
        assertEquals("Runner.v2", release.copy(fileName = "..").downloadFileName())
        assertFalse(release.copy(fileName = "looks-like.apk").isApk)
        assertFalse(release.copy(contentType = AppVersion.CONTENT_TYPE_APK).isApk)
        val legacy = AppVersion(applicationId = android.applicationId)
        assertTrue(legacy.isApk)
        assertEquals("com.runner.apk", legacy.downloadFileName())
    }
}
