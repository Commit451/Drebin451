package com.commit451.drebin451.firebase

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.PlanLimits
import com.commit451.drebin451.model.User
import com.commit451.drebin451.model.projectId
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionPublicationTest {
    private val user = User(uid = "owner", storageUsedBytes = 100)
    private val incoming = AppVersion(
        id = "new", appId = "owner:project:game", applicationId = "project:game", ownerUserId = user.uid,
        fileName = "game 2.dmg", versionName = "Preview 2", contentType = AppVersion.CONTENT_TYPE_BINARY,
        fileSizeBytes = 50, createdAt = 100,
    )
    private val old = listOf(
        incoming.copy(id = "a", versionName = "a", fileSizeBytes = 12, createdAt = 10, updatedAt = 10),
        incoming.copy(id = "b", versionName = "b", fileSizeBytes = 20, createdAt = 20, updatedAt = 20),
    )
    private val existing = App(
        id = incoming.appId, ownerUserId = user.uid, applicationId = incoming.applicationId, label = "Game",
        versionCount = 2, shareId = "stable", updatedAt = 100, createdAt = 10,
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
    fun `ordinary uploads append without a destructive default`() {
        val first = publish(UploadPolicy.Append, app = null, history = emptyList())
        assertEquals("game 2", first.app.label)
        assertEquals("game", first.app.projectId)
        assertEquals("fresh", first.app.shareId)
        assertEquals(first.version.createdAt, first.app.createdAt)
        val next = publish(UploadPolicy.Append, history = emptyList())
        assertEquals(3, next.app.versionCount)
        assertEquals(150, next.usedBytes)
        assertEquals("Game", next.app.label)
        assertTrue(next.retired.isEmpty())
        assertTrue(next.version.updatedAt > existing.updatedAt)
    }

    @Test
    fun `keep latest retires more than a page and preserves share and custom icon`() {
        val history = List(125) { incoming.copy(id = it.toString(), fileSizeBytes = 1) }
        val quota = PlanLimits.FREE_STORAGE_BYTES
        val result = publish(
            UploadPolicy.KeepLatest, user.copy(storageUsedBytes = quota), existing.copy(versionCount = 125), history,
            icon = ProjectIcon("automatic", "new-path"),
        )
        assertEquals(history, result.retired)
        assertEquals(1, result.app.versionCount)
        assertEquals("stable", result.app.shareId)
        assertEquals("Preview 2", result.app.latestVersionName)
        assertEquals("private/path", result.app.iconStoragePath)
        assertEquals(quota - 125 + incoming.fileSizeBytes, result.usedBytes)
        assertFalse(Json.encodeToString(result.app).contains("private/path"))
        assertFalse(Json.encodeToString(result.app).contains("iconStoragePath"))
    }

    @Test
    fun `targeted replacement affects only the specified build and charges the delta`() {
        val result = publish(UploadPolicy.Replace("b"))
        assertEquals(listOf(old.last()), result.retired)
        assertEquals(2, result.app.versionCount)
        assertEquals(130, result.usedBytes)
        assertFailsWith<BuildNotFound> { publish(UploadPolicy.Replace("missing")) }
        assertFailsWith<StorageQuotaExceededException> {
            publish(UploadPolicy.Replace("a"), owner = user.copy(storageUsedBytes = PlanLimits.FREE_STORAGE_BYTES))
        }
        assertFailsWith<ProjectForbidden> { publish(UploadPolicy.KeepLatest, app = existing.copy(ownerUserId = "other")) }
        assertFailsWith<ProjectForbidden> { publish(UploadPolicy.KeepLatest, history = listOf(incoming.copy(appId = "other"))) }
    }

    @Test
    fun `deleting the latest generic build rolls back to the most recently published filename`() {
        assertEquals("b", existing.withRecomputedVersionAggregate(old).latestVersionName)
        assertEquals("b", existing.withRecomputedVersionAggregate(old.reversed()).latestVersionName)
    }

    @Test
    fun `APK latest is by manifest code except when older builds are explicitly retired`() {
        val apk = incoming.copy(appId = "owner:com.game", applicationId = "com.game", versionCode = 2,
            contentType = AppVersion.CONTENT_TYPE_APK)
        val app = existing.copy(id = apk.appId, applicationId = apk.applicationId, latestVersionCode = 10)
        val prior = listOf(apk.copy(id = "a", versionCode = 5), apk.copy(id = "b", versionCode = 10))
        fun latest(policy: UploadPolicy) = publish(policy, app = app, history = prior, version = apk).app.latestVersionCode
        assertEquals(10, latest(UploadPolicy.Append))
        assertEquals(5, latest(UploadPolicy.Replace("b")))
        assertEquals(2, latest(UploadPolicy.KeepLatest))
    }

    @Test
    fun `legacy icon fallback, manual override and explicit removal persist`() {
        val legacy = App(ownerUserId = "u", applicationId = "com.game", imageUrl = "url")
        assertEquals("icons/u/com.game/icon", Firebasis.iconPath(legacy))
        val manual = legacy.withIcon(ProjectIcon("changed", "immutable"))
        assertEquals("immutable", Firebasis.iconPath(manual))
        val removed = manual.withIcon(null)
        assertEquals("", Firebasis.iconPath(removed))
        assertFalse(removed.acceptsLauncherIcon())
        assertTrue(App().acceptsLauncherIcon())
    }
}
