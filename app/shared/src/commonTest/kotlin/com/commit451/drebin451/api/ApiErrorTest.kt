package com.commit451.drebin451.api

import com.commit451.drebin451.file.PlatformUploadResponse
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ApiErrorTest {

    @Test
    fun httpErrorMessage_readsJsonErrorMessage() {
        assertEquals(
            "Storage limit exceeded, please update your plan to continue uploading",
            httpErrorMessage(
                status = HttpStatusCode.PaymentRequired,
                body = "{\"errorMessage\":\"Storage limit exceeded, please update your plan to continue uploading\"}",
            ),
        )
    }

    @Test
    fun httpErrorMessage_fallsBackToPlainTextBody() {
        assertEquals(
            "Missing id",
            httpErrorMessage(
                status = HttpStatusCode.BadRequest,
                body = "Missing id",
            ),
        )
    }

    @Test
    fun httpErrorMessage_fallsBackToStatusForBlankBody() {
        assertEquals(
            "HTTP error 404",
            httpErrorMessage(
                status = HttpStatusCode.NotFound,
                body = "",
            ),
        )
    }

    @Test
    fun uploadResponse_decodesCreatedVersion() {
        val version = appVersionFromUploadResponse(
            PlatformUploadResponse(
                statusCode = 201,
                body = """{
                    "id":"release-1", "appId":"me:game", "projectId":"game", "versionName":"Beta 1",
                    "files":[
                        {"id":"a", "fileName":"large.apk", "fileSizeBytes":1073741824},
                        {"id":"b", "fileName":"Desktop.dmg", "fileSizeBytes":1073741824},
                        {"id":"c", "fileName":"iOS.ipa", "fileSizeBytes":42}
                    ]
                }""",
            ),
        )
        assertEquals("release-1", version.id)
        assertEquals("Beta 1", version.versionName)
        assertEquals(listOf("large.apk", "Desktop.dmg", "iOS.ipa"), version.files.map { it.fileName })
        assertEquals((2L shl 30) + 42L, version.totalBytes)
        assertEquals("game-release-1.zip", version.archiveFileName)
    }

    @Test
    fun uploadResponse_preservesStructuredApiErrors() {
        val error = assertFailsWith<HttpException> {
            appVersionFromUploadResponse(
                PlatformUploadResponse(
                    statusCode = 402,
                    body = "{\"errorMessage\":\"Storage limit exceeded\"}",
                ),
            )
        }

        assertEquals(HttpStatusCode.PaymentRequired, error.statusCode)
        assertEquals("Storage limit exceeded", error.message)
    }
}
