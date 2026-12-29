package com.commit451.drebin451

import com.commit451.drebin451.firebase.UploadPolicy
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.User
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BuildRequestTest {
    private fun encode(text: String) = Base64.getEncoder().encodeToString(text.encodeToByteArray())

    @Test
    fun `DMG EXE IPA ZIP HTML and extensionless files are stored opaquely with stable metadata`() = testApplication {
        val bytes = byteArrayOf(0, 13, -1, 17, 42)
        application {
            routing {
                post("/upload") {
                    val file = Files.createTempFile("drebin-test-", ".build").toFile()
                    try {
                        val request = call.receiveBuild(file, User(uid = "owner"))
                        assertContentEquals(bytes, file.readBytes())
                        assertEquals("My Game 🎮", request.label)
                        assertTrue(request.requireExisting)
                        assertEquals(UploadPolicy.KeepLatest, request.policy)
                        assertFalse(request.version.storagePath.contains(request.version.fileName))
                        call.respondText(Json.encodeToString(request.version))
                    } finally {
                        file.delete()
                    }
                }
            }
        }
        for (fileName in listOf("Game 1.dmg", "Next.EXE", "iOS.ipa", "test.zip", "site.html", "run", "🎮.bin")) {
            val response = client.post("/upload?keepLatest=true") {
                contentType(ContentType.Application.OctetStream)
                header("X-File-Name-Base64", encode(fileName))
                header("X-Project-Id", "game")
                header("X-Project-Name-Base64", encode("My Game 🎮"))
                header("X-Expected-App-Id", "owner:project:game")
                header("X-Upload-Note-Base64", encode(" Pushed from CI "))
                setBody(bytes)
            }
            assertEquals(HttpStatusCode.OK, response.status)
            val version = Json.decodeFromString<AppVersion>(response.bodyAsText())
            assertEquals("owner:project:game", version.appId)
            assertEquals("project:game", version.applicationId)
            assertEquals(fileName, version.fileName)
            assertEquals(fileName, version.versionName)
            assertEquals("Pushed from CI", version.note)
            assertEquals(AppVersion.CONTENT_TYPE_BINARY, version.contentType)
            assertEquals(bytes.size.toLong(), version.fileSizeBytes)
        }
    }

    @Test
    fun `generic requests cannot bypass APK parsing or implicitly destroy history`() = testApplication {
        application {
            routing {
                post("/upload") {
                    val file = Files.createTempFile("drebin-bad-", ".build").toFile()
                    try {
                        val build = call.receiveBuild(file, User(uid = "owner"))
                        call.respondText("${build.version.applicationId}|${build.version.note}")
                    } catch (e: IllegalArgumentException) {
                        call.respondText(e.message.orEmpty(), status = HttpStatusCode.BadRequest)
                    } finally {
                        file.delete()
                    }
                }
            }
        }
        suspend fun send(name: String, query: String = "", vararg headers: Pair<String, String>) = client.post("/upload$query") {
            contentType(ContentType.Application.OctetStream)
            header("X-File-Name-Base64", encode(name))
            headers.forEach { (key, value) -> header(key, value) }
            setBody(byteArrayOf(1, 2))
        }
        assertEquals("project:neon-racer|", send("Neon Racer.exe").bodyAsText())
        assertEquals(HttpStatusCode.BadRequest, send("bad.APK").status)
        assertEquals(HttpStatusCode.BadRequest, send("game.zip", "?keepLatest=true").status)
        assertEquals(HttpStatusCode.BadRequest, send("game.zip", "", "X-Project-Id" to "../other").status)
        assertEquals(HttpStatusCode.BadRequest, send("game.zip", "", "X-Expected-App-Id" to "other:project:game").status)
        assertEquals(HttpStatusCode.BadRequest, send("file", "", "X-Project-Name-Base64" to encode("a\nb")).status)
        assertEquals(HttpStatusCode.BadRequest, send("file", "", "X-Version-Name-Base64" to encode("x".repeat(129))).status)
        assertEquals(HttpStatusCode.BadRequest, send("file", "", "X-Apk-File-Name-Base64" to encode("app.apk")).status)

        suspend fun multipart(vararg names: String) = client.post("/upload") {
            contentType(ContentType.parse("multipart/form-data; boundary=test-boundary"))
            val parts = names.joinToString("") { name ->
                "--test-boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\n\r\nbytes\r\n"
            }
            setBody((parts + "--test-boundary\r\nContent-Disposition: form-data; name=\"note\"\r\n\r\nNote\r\n--test-boundary--\r\n").encodeToByteArray())
        }
        assertEquals("project:stuff|Note", multipart("stuff.zip").bodyAsText())
        assertEquals(HttpStatusCode.BadRequest, multipart("one.exe", "two.exe").status)
    }

    @Test
    fun `reject ambiguous retention modes and unsafe attachment names`() {
        fun params(vararg pairs: Pair<String, String>) = Parameters.build { pairs.forEach { append(it.first, it.second) } }
        assertEquals(UploadPolicy.Append, uploadPolicy(Parameters.Empty))
        assertEquals(UploadPolicy.Append, uploadPolicy(params("keepLatest" to "false")))
        val keep = "keepLatest" to "true"
        val target = "replaceVersionId" to "b3754972-4ba1-4768-9d72-0458a6464fe9"
        assertEquals(UploadPolicy.Replace(target.second), uploadPolicy(params(target)))
        assertFailsWith<IllegalArgumentException> { uploadPolicy(params(keep, target)) }
        assertFailsWith<IllegalArgumentException> { uploadPolicy(params(keep, keep)) }
        assertFailsWith<IllegalArgumentException> { uploadPolicy(params("keepLatest" to "maybe")) }
        assertFailsWith<IllegalArgumentException> { uploadPolicy(params("replaceVersionId" to "../other")) }
        assertFailsWith<IllegalArgumentException> { safeUploadFileName("..") }
        assertFailsWith<IllegalArgumentException> { safeUploadFileName("x".repeat(256)) }
        val safe = safeUploadFileName("C:\\temp\\quote\"\r\n\u202e.exe")
        assertEquals("quote\"___.exe", safe)
        assertTrue(downloadDisposition(safe).startsWith("attachment; filename=\"quote____.exe\";"))
    }

    @Test
    fun `custom icons must decode as sized rasters and are re-encoded as PNG`() {
        fun image(width: Int, height: Int, format: String) = ByteArrayOutputStream().apply {
            ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, this)
        }.toByteArray()
        assertFailsWith<IllegalArgumentException> { normalizedIcon(ByteArray(BuildFiles.MAX_ICON_BYTES.toInt() + 1)) }
        assertFailsWith<IllegalArgumentException> { normalizedIcon("<svg/>".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { normalizedIcon(image(1, 2049, "png")) }
        assertFailsWith<IllegalArgumentException> { normalizedIcon(image(2, 3, "gif")) }
        for (format in listOf("jpg", "png")) {
            val encoded = normalizedIcon(image(1024, 256, format) + "discarded".encodeToByteArray())
            assertContentEquals(byteArrayOf(-119, 80, 78, 71), encoded.take(4).toByteArray())
            assertFalse(encoded.decodeToString().contains("discarded"))
            val decoded = ImageIO.read(encoded.inputStream())
            assertEquals(512, decoded.width)
            assertEquals(128, decoded.height)
        }
    }

    @Test
    fun `all new write routes require authentication`() = testApplication {
        application { module() }
        assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/apps?keepLatest=true").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/apps/owner:project:game/icon").status)
    }
}
