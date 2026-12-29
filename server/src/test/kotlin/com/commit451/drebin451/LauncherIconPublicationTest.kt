package com.commit451.drebin451

import com.commit451.drebin451.firebase.ProjectIcon
import com.commit451.drebin451.firebase.UploadPolicy
import com.commit451.drebin451.firebase.planPublication
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.ReleaseFile
import com.commit451.drebin451.model.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LauncherIconPublicationTest {
    private val icon = ProjectIcon("https://example.invalid/icon", "icons/candidate")

    @Test
    fun `a failed icon PUT discards only the icon and leaves the APK publishable`() = runBlocking {
        val deleted = mutableListOf<String>()
        val staged = stageLauncherIcon(
            prepare = { icon },
            store = { throw IOException("icon write failed") },
            discard = { deleted.add(it) },
        )
        assertNull(staged)
        assertEquals(listOf(icon.path), deleted)
        val apk = ReleaseFile("file", "Example.apk", 42, "files/apk")
        val release = AppVersion(
            id = "release", appId = "owner:example", projectId = "example", ownerUserId = "owner",
            files = listOf(apk), versionName = "1.0", createdAt = 100,
        )
        val result = planPublication(User(uid = "owner"), null, emptyList(), release, null, staged, UploadPolicy.Append) { "share" }
        assertEquals(listOf(apk), result.version.files)
        assertEquals(42L, result.usedBytes)
        assertTrue(result.app.iconStoragePath.isEmpty())
    }

    @Test
    fun `even an unavailable cleanup service cannot block an otherwise valid upload`() = runBlocking {
        assertNull(stageLauncherIcon({ icon }, { throw IOException("PUT failed") }, { throw IOException("storage offline") }))
    }

    @Test
    fun `skipped or unavailable project icon never starts a PUT`() = runBlocking {
        val calls = mutableListOf<String>()
        assertNull(stageLauncherIcon({ null }, { calls.add(it) }, calls::add))
        assertNull(stageLauncherIcon({ throw IOException("lookup") }, { calls.add(it) }, calls::add))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `a stored icon is returned without discarding it`() = runBlocking {
        val calls = mutableListOf<String>()
        assertEquals(icon, stageLauncherIcon({ icon }, { calls.add(it) }, calls::add))
        assertEquals(listOf(icon.path), calls)
    }

    @Test
    fun `a cancelled request cannot publish a release`() = runBlocking {
        val deleted = mutableListOf<String>()
        assertFailsWith<CancellationException> {
            stageLauncherIcon({ icon }, { throw CancellationException("cancelled") }, deleted::add)
        }
        assertEquals(listOf(icon.path), deleted)
    }
}
