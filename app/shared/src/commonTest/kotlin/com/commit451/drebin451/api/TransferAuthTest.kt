package com.commit451.drebin451.api

import com.commit451.drebin451.file.BuildUpload
import com.commit451.drebin451.file.PickedFile
import com.commit451.drebin451.file.PlatformUploadResponse
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.isApk
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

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
        val failure = assertFailsWith<HttpException> {
            withTransferAuth<Int>(status = { it }, tokenProvider = { null }) { error("unexpected send") }
        }
        assertEquals(HttpStatusCode.Unauthorized, failure.statusCode)
    }

    @Test
    fun rejectedMetadataAndCancelledUploadsAlwaysReleaseTheirFile() = runTest {
        var released = 0
        val android = App(id = "owner:package", applicationId = "package")
        fun pick(size: Long) = PickedFile("build.zip", size, "handle") { released++ }
        assertFailsWith<IllegalArgumentException> { Api.uploadApp(BuildUpload(pick(4)), android) }
        assertFailsWith<IllegalArgumentException> { Api.updateIcon(android.id, pick(0)) }
        launch {
            cancel()
            Api.uploadApp(BuildUpload(pick(4), projectId = "game"))
        }.join()
        assertEquals(3, released)
    }

    @Test
    fun binaryUploadResponseRemainsADownload() {
        val response = PlatformUploadResponse(
            201,
            """{"id":"v1","appId":"me:project:game","applicationId":"project:game",
                "versionName":"preview","fileName":"test.zip","contentType":"application/octet-stream"}""",
        )
        val version = appVersionFromUploadResponse(response)
        assertFalse(version.isApk)
        assertEquals("preview", version.versionName)
        assertEquals("${Api.baseUrl}/apps/me:project:game/versions/v1/download", Api.versionDownloadUrl(version))
    }
}
