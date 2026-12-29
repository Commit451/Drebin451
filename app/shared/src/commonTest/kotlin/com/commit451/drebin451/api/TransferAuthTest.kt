package com.commit451.drebin451.api

import com.commit451.drebin451.file.PickedFile
import com.commit451.drebin451.file.PlatformUploadResponse
import com.commit451.drebin451.file.ReleaseUpload
import com.commit451.drebin451.file.UploadBody
import com.commit451.drebin451.file.download
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.ReleaseFile
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

class TransferAuthTest {
    @Test
    fun authenticationRefreshesExactlyOnceEvenIfTheRetryAlsoFails() = runTest {
        for (retry in listOf(200, 401)) {
            val requests = mutableListOf<String>()
            val result = withTransferAuth<Int>(
                status = { it },
                tokenProvider = { if (it) "fresh" else "cached" },
            ) { token ->
                requests += token
                if (requests.size == 1) 401 else retry
            }
            assertEquals(retry, result)
            assertEquals(listOf("cached", "fresh"), requests)
        }
    }

    @Test
    fun neverRetriesStorageFailuresOrSendsWithoutAToken() = runTest {
        val response = withTransferAuth<PlatformUploadResponse>(
            status = { it.statusCode },
            tokenProvider = { refresh -> assertFalse(refresh); "cached" },
        ) { PlatformUploadResponse(402, "storage full") }
        assertEquals(402, response.statusCode)
        for (missing in listOf(null, "", " ")) {
            val failure = assertFailsWith<HttpException> {
                withTransferAuth<Int>(status = { it }, tokenProvider = { missing }) { error("unexpected send") }
            }
            assertEquals(HttpStatusCode.Unauthorized, failure.statusCode)
        }
    }

    @Test
    fun rejectedMetadataAndCancelledUploadsAlwaysReleaseAllHandles() = runTest {
        var released = 0
        fun pick(name: String, size: Long = 4) = PickedFile(name, size, name) { released++ }
        fun draft() = ReleaseUpload(listOf(pick("game.zip"), pick("game.apk")), "game")
        assertFailsWith<IllegalArgumentException> { Api.uploadRelease(draft().copy(projectId = "invalid:project")) }
        assertFailsWith<IllegalArgumentException> { Api.updateIcon("app", pick("icon", 0)) }
        launch {
            cancel()
            Api.uploadRelease(draft())
        }.join()
        assertEquals(5, released)
        assertFailsWith<HttpException> { Api.uploadRelease(draft(), tokenProvider = { null }) }
        assertEquals(7, released)
    }

    @Test
    fun oneMultipartRequestPerAttemptRetainsEveryHandleUntilTheRetryReturns() = runTest {
        val closed = mutableListOf<String>()
        val sent = mutableListOf<String>()
        val files = listOf("Game.apk", "Game.dmg", "Game.ipa").map { name ->
            PickedFile(name, 4, name) { closed += name }
        }
        val project = App(id = "me:game", projectId = "game")
        val previous = AppVersion(id = "release", appId = project.id, projectId = project.projectId)
        val result = Api.uploadRelease(
            ReleaseUpload(files), target = project, addTo = previous,
            tokenProvider = { if (it) "fresh" else "cached" },
        ) { body, url, token ->
            assertEquals(emptyList(), closed)
            assertEquals("${Api.baseUrl}/releases?addToReleaseId=release", url)
            val release = assertIs<UploadBody.Release>(body)
            assertEquals(files, release.files)
            assertEquals(mapOf("projectId" to "game", "expectedAppId" to project.id), release.fields)
            sent += token
            if (sent.size == 1) PlatformUploadResponse(401, "expired") else PlatformUploadResponse(
                200,
                """{"id":"release", "appId":"me:game", "projectId":"game", "files":[
                   {"id":"f1","fileName":"Game.apk","fileSizeBytes":4},
                   {"id":"f2","fileName":"Game.dmg","fileSizeBytes":4},
                   {"id":"f3","fileName":"Game.ipa","fileSizeBytes":4}]}""",
            )
        }
        assertEquals(listOf("cached", "fresh"), sent)
        assertEquals(files.map { it.fileName }, closed)
        assertEquals(12L, result.totalBytes)
    }

    @Test
    fun aCancelledRefreshDoesNotResendOrLeakTheSelection() = runTest {
        var sends = 0
        var released = 0
        val files = List(3) { PickedFile("file-$it", 4, "$it") { released++ } }
        launch {
            Api.uploadRelease(
                ReleaseUpload(files, "game"),
                tokenProvider = { refresh ->
                    if (refresh) cancel()
                    "token"
                },
            ) { _, _, _ ->
                sends++
                PlatformUploadResponse(401, "expired")
            }
        }.join()
        assertEquals(1, sends)
        assertEquals(3, released)
    }

    @Test
    fun aCreateCannotBeRedirectedToADifferentProject() = runTest {
        val draft = ReleaseUpload(listOf(PickedFile("game", 123, "id")), "game")
        assertFailsWith<IllegalStateException> {
            Api.uploadRelease(draft, tokenProvider = { "token" }) { _, url, _ ->
                assertEquals("https://api.drebin451.com/v1/releases", url)
                PlatformUploadResponse(
                    201,
                    """{"id":"r1","appId":"me:different","projectId":"different",
                        "files":[{"id":"f1","fileName":"game","fileSizeBytes":123}]}""",
                )
            }
        }
    }

    @Test
    fun opaqueDownloadsAddressEitherOneFileOrTheArchive() {
        val file = ReleaseFile("file1", "Game.apk", 42)
        val version = AppVersion(id = "r1", appId = "me:game", projectId = "game", files = listOf(file))
        val path = "${Api.baseUrl}/apps/me:game/releases/r1"
        assertEquals("$path/files/file1/download", Api.downloadUrl(version.download(file)))
        assertEquals(42L, version.download(file).expectedBytes)
        assertEquals("Game.apk", version.download(file).fileName)
        assertEquals("$path/download", Api.downloadUrl(version.download()))
        assertEquals("game-r1.zip", version.download().fileName)
        assertNull(version.download().expectedBytes)
    }

    @Test
    fun cannotRemoveTheOnlyFileOrAFileInADifferentRelease() = runTest {
        val file = ReleaseFile("a", "Game", 12)
        val release = AppVersion(files = listOf(file))
        assertFailsWith<IllegalArgumentException> { Api.deleteReleaseFile(release, file) }
        assertFailsWith<IllegalArgumentException> {
            Api.deleteReleaseFile(release.copy(files = listOf(file, file.copy(id = "b"))), file.copy(id = "other"))
        }
    }
}
