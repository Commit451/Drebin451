package com.commit451.drebin451.firebase

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.PlanLimits
import com.commit451.drebin451.model.ReleaseFile
import com.commit451.drebin451.model.User
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionPublicationTest {
    private val user = User(uid = "owner", releaseStorageBytes = 100)
    private val incoming = AppVersion(
        id = "new", appId = "owner:game", projectId = "game", ownerUserId = user.uid,
        files = listOf(ReleaseFile("mac", "Game.dmg", 30), ReleaseFile("android", "Game.apk", 20)),
        versionName = "Preview 2", createdAt = 100,
    )
    private val archive = ReleaseFile("source", "Source.zip", 12)
    private val old = listOf(
        incoming.copy(id = "a", versionName = "a", files = listOf(archive), createdAt = 10, updatedAt = 10),
        incoming.copy(id = "b", versionName = "b", files = listOf(ReleaseFile("exe", "Game.exe", 20)),
            createdAt = 20, updatedAt = 20),
    )
    private val existing = App(
        id = incoming.appId, ownerUserId = user.uid, projectId = incoming.projectId, label = "Game",
        latestVersionName = "b", versionCount = 2, shareId = "stable", updatedAt = 100, createdAt = 10,
        imageUrl = "public?v=1", iconStoragePath = "private/path",
    )

    private fun publish(
        policy: UploadPolicy,
        owner: User = user,
        app: App? = existing,
        history: List<AppVersion> = old,
        version: AppVersion = incoming,
        icon: ProjectIcon? = null,
    ) = planPublication(owner, app, history, version, null, icon, policy) { "fresh" }

    @Test
    fun `a set of files increments release count only once`() {
        val first = publish(UploadPolicy.Append, app = null, history = emptyList())
        assertEquals("game", first.app.projectId)
        assertEquals("fresh", first.app.shareId)
        assertEquals(1, first.app.versionCount)
        assertEquals(first.version.createdAt, first.app.createdAt)
        val next = publish(UploadPolicy.Append, history = emptyList())
        assertEquals(3, next.app.versionCount)
        assertEquals(150, next.usedBytes)
        assertEquals("Game", next.app.label)
        assertTrue(next.retiredFiles.isEmpty())
        assertTrue(next.version.updatedAt > existing.updatedAt)
    }

    @Test
    fun `keep latest retires complete releases beyond the first page and preserves sharing and icon`() {
        val history = List(125) { incoming.copy(id = it.toString()) }
        val quota = PlanLimits.FREE_STORAGE_BYTES
        val result = publish(
            UploadPolicy.KeepLatest, user.copy(releaseStorageBytes = quota), existing.copy(versionCount = 125), history,
            icon = ProjectIcon("automatic", "new-path"),
        )
        assertEquals(history, result.retiredReleases)
        assertEquals(history.flatMap { it.files }, result.retiredFiles)
        assertEquals(1, result.app.versionCount)
        assertEquals("stable", result.app.shareId)
        assertEquals("Preview 2", result.app.latestVersionName)
        assertEquals("private/path", result.app.iconStoragePath)
        assertEquals(quota - 124 * incoming.totalBytes, result.usedBytes)
        assertFalse(Json.encodeToString(result.app).contains("private/path"))
    }

    @Test
    fun `targeted replacement affects only the specified release and charges the delta`() {
        val result = publish(UploadPolicy.Replace("b"))
        assertEquals(listOf(old.last()), result.retiredReleases)
        assertEquals(2, result.app.versionCount)
        assertEquals(130, result.usedBytes)
        assertFailsWith<BuildNotFound> { publish(UploadPolicy.Replace("missing")) }
        assertFailsWith<StorageQuotaExceededException> {
            publish(UploadPolicy.Replace("a"), owner = user.copy(releaseStorageBytes = PlanLimits.FREE_STORAGE_BYTES))
        }
        assertFailsWith<ProjectForbidden> { publish(UploadPolicy.KeepLatest, app = existing.copy(ownerUserId = "other")) }
        assertFailsWith<ProjectForbidden> { publish(UploadPolicy.KeepLatest, history = listOf(incoming.copy(appId = "other"))) }
    }

    @Test
    fun `editing a prior release preserves its link name order and siblings`() {
        val edit = publish(UploadPolicy.Edit("a"))
        assertEquals("a", edit.version.id)
        assertEquals("a", edit.version.versionName)
        assertEquals(listOf(archive) + incoming.files, edit.version.files)
        assertEquals(150, edit.usedBytes)
        assertEquals(10L, edit.version.createdAt)
        assertEquals(2, edit.app.versionCount)
        assertEquals("b", edit.app.latestVersionName)
        assertEquals("b", edit.app.withRecomputedVersionAggregate(listOf(edit.version, old.last())).latestVersionName)
        val replacement = ReleaseFile("newfile", "Packed.zip", 5)
        val changed = publish(UploadPolicy.Edit("a", "source"), history = listOf(edit.version),
            version = incoming.copy(files = listOf(replacement)))
        assertEquals(listOf(archive), changed.retiredFiles)
        assertEquals(listOf(replacement) + incoming.files, changed.version.files)
        assertEquals(93, changed.usedBytes)
        assertTrue(changed.retiredReleases.isEmpty())
    }

    @Test
    fun `a second publisher cannot add duplicate names or exceed the combined limit`() {
        assertFailsWith<InvalidRelease> {
            publish(UploadPolicy.Edit("a"), version = incoming.copy(files = listOf(archive.copy(fileName = "SOURCE.ZIP"))))
        }
        val many = List(31) { ReleaseFile("$it", "$it.zip", 5) }
        assertFailsWith<InvalidRelease> { publish(UploadPolicy.Edit("a"), history = listOf(old[0].copy(files = many))) }
        assertFailsWith<InvalidRelease> { publish(UploadPolicy.Edit("a", "source")) }
        assertFailsWith<BuildNotFound> {
            publish(UploadPolicy.Edit("a", "missing"), version = incoming.copy(files = listOf(archive)))
        }
    }

    @Test
    fun `icons can be suggested once or explicitly removed`() {
        val automatic = ProjectIcon("url", "key")
        assertEquals("key", publish(UploadPolicy.Append, app = null, icon = automatic).app.iconStoragePath)
        val cleared = existing.withIcon(null)
        assertFalse(cleared.acceptsLauncherIcon())
        assertEquals("", publish(UploadPolicy.Append, app = cleared, icon = automatic).app.imageUrl)
    }
}
