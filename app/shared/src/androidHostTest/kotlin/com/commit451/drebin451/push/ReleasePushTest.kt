package com.commit451.drebin451.push

import com.commit451.drebin451.api.HttpException
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.ReleaseFile
import com.commit451.drebin451.share.ShareLinks
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.fail

class ReleasePushTest {
    private val app = App(id = "owner:orbit", projectId = "orbit", label = "Orbit", latestVersionName = "3.0")
    private val version = AppVersion(
        id = "release-2", appId = app.id, projectId = app.projectId, versionName = "2.0 beta",
        files = listOf(
            ReleaseFile(fileName = "Orbit.apk", fileSizeBytes = 512),
            ReleaseFile(fileName = "Orbit.dmg", fileSizeBytes = 512),
        ),
        note = "  Added controller support.\nFixed login.  ",
    )
    private val target = "follow_5b810976-f35c-4197-9cd6-56567100f909"
    private val link = ShareLinks.releaseUrl(target, version.id)
    private val push = requireNotNull(ReleasePush.parse(app.id, link))

    @Test
    fun acceptsOnlyReleaseLinksThatCannotGrantAccess() {
        assertEquals(link, push.link)
        assertNull(ReleasePush.parse(" ", link))
        assertNull(ReleasePush.parse(app.id, null))
        assertNull(ReleasePush.parse(app.id, ShareLinks.appUrl(target)))
        assertNull(ReleasePush.parse(app.id, link.replace("drebin451.com", "example.com")))
        assertNull(ReleasePush.parse(app.id, ShareLinks.releaseUrl("test_app-0123456789_____", version.id)))
        assertNull(ReleasePush.parse(app.id, ShareLinks.releaseUrl("follow_" + "a".repeat(17), version.id)))
    }

    @Test
    fun usesTheNotifiedReleaseNotTheLatestEvenForOrganizationOnlyAccess() = runTest {
        val result = push.notification("me", { "me" }, { id ->
            assertEquals(app.id, id)
            app.copy(shareId = "", sharedVia = listOf("Studio"))
        }) { appId, versionId ->
            assertEquals(app.id, appId)
            assertEquals(version.id, versionId)
            version
        }
        assertEquals(
            ReleaseNotification("Orbit", "2.0 beta • 2 files • 1.0 KiB", "Added controller support.\nFixed login."),
            result,
        )
    }

    @Test
    fun blankLabelsUseTheSameProjectAndFilenameFallbacksAsTheApp() = runTest {
        val result = push.notification("me", { "me" }, { app.copy(label = " ") }) { _, _ ->
            version.copy(versionName = "", files = version.files.take(1), note = "  ")
        }
        assertEquals(ReleaseNotification("orbit", "Orbit.apk • 1 file • 512 B"), result)
    }

    @Test
    fun aSignedOutUnfollowedOrDifferentViewerGetsNoLookupOrNotification() = runTest {
        for (viewer in listOf(null, "other")) {
            assertNull(push.notification("me", { viewer }, { fail("Unexpected project lookup") }) { _, _ ->
                fail("Unexpected release lookup")
            })
            var current: String? = "me"
            assertNull(push.notification("me", { current }, { app }) { _, _ -> current = viewer; version })
        }
    }

    @Test
    fun deniedOrDeletedResourcesNeverShowEvenPartialDetails() = runTest {
        for (status in listOf(HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden, HttpStatusCode.NotFound)) {
            assertNull(push.notification("me", { "me" }, { throw HttpException(status) }) { _, _ -> version })
            assertNull(push.notification("me", { "me" }, { app }) { _, _ -> throw HttpException(status) })
        }
        assertNull(push.notification("me", { "me" }, { app.copy(id = "wrong") }) { _, _ -> version })
        assertNull(push.notification("me", { "me" }, { app }) { _, _ -> version.copy(appId = "wrong") })
        assertNull(push.notification("me", { "me" }, { app }) { _, _ -> version.copy(id = "wrong") })
    }

    @Test
    fun artworkOnlyLoadsForAnAuthorizedReleaseAndCannotOutliveItsViewer() = runTest {
        val denied = push.notification("me", { "me" }, { app }, { fail("No icon for a revoked release") }) { _, _ ->
            throw HttpException(HttpStatusCode.Forbidden)
        }
        assertNull(denied)
        var viewer: String? = "me"
        val signedOut = push.notification("me", { viewer }, { app }, { verified ->
            assertEquals(app, verified)
            viewer = null
            null
        }) { _, _ -> version }
        assertNull(signedOut)
        val unavailable = push.notification("me", { "me" }, { app }, { throw IOException() }) { _, _ -> version }
        assertEquals("Orbit", unavailable?.title)
        assertNull(unavailable?.icon)
        assertFailsWith<CancellationException> {
            push.notification("me", { "me" }, { app }, { throw CancellationException() }) { _, _ -> version }
        }
    }

    @Test
    fun timeoutAndNetworkFailuresStayGenericButReplacementCancelsThePost() = runTest {
        val generic = ReleaseNotification("Drebin451", "A new release is available")
        assertEquals(generic, push.notification("me", { "me" }, { app }) { _, _ -> awaitCancellation() })
        assertEquals(generic, push.notification("me", { "me" }, { throw IOException() }) { _, _ -> version })
        assertEquals(generic, push.notification("me", { "me" }, { app }) { _, _ ->
            throw HttpException(HttpStatusCode.BadGateway)
        })
        assertFailsWith<CancellationException> {
            push.notification("me", { "me" }, { app }) { _, _ -> throw CancellationException() }
        }
    }
}
