package com.commit451.drebin451

import com.commit451.drebin451.firebase.UploadPolicy
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.User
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
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import io.ktor.client.request.get
import io.ktor.client.request.delete
import io.ktor.server.response.respond
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import com.commit451.drebin451.model.ReleaseFile
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BuildRequestTest {
    @Test
    fun `one publication streams every type without deriving identity or versions from packages`() = testApplication {
        val staged = mutableListOf<Pair<String, ByteArray>>()
        application {
            install(ContentNegotiation) { json() }
            routing {
                post("/upload") {
                    val result = call.receiveRelease(User(uid = "owner")) { info, temp ->
                        staged += info.fileName to temp.readBytes()
                        assertFalse(info.storagePath.contains(info.fileName))
                    }
                    assertEquals("Game 🎮", result.label)
                    assertTrue(result.requireExisting)
                    assertEquals(UploadPolicy.KeepLatest, result.policy)
                    call.respond(result.version)
                }
            }
        }
        val data = listOf("Game 你好.dmg", "Next.EXE", "game.ipa", "site.html", "run", "Game.zip", "Game.APK")
            .mapIndexed { i, name -> name to ByteArray(210000 + i) { it.toByte() } }
        val response = client.post("/upload?keepLatest=true") {
            contentType(multipartType)
            setBody(multipart(data, mapOf(
                "projectId" to "studio", "projectName" to "Game 🎮", "expectedAppId" to "owner:studio",
                "versionName" to "1.0", "note" to "  One release  ",
            )))
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val version = Json.decodeFromString<AppVersion>(response.bodyAsText())
        assertEquals("owner:studio", version.appId)
        assertEquals("studio", version.projectId)
        assertEquals("1.0", version.versionName)
        assertEquals("One release", version.note)
        assertEquals(data.map { it.first }, version.files.map { it.fileName })
        assertEquals(data.size, version.files.map { it.id }.distinct().size)
        assertEquals(data.sumOf { it.second.size.toLong() }, version.totalBytes)
        assertEquals(data.size, staged.size)
        for (i in data.indices) assertContentEquals(data[i].second, staged[i].second)
    }

    @Test
    fun `malformed or truncated multipart cannot trigger publication`() = testApplication {
        application {
            routing {
                post("/upload") {
                    try {
                        call.receiveRelease(User(uid = "owner")) { _, _ -> }
                        call.respond(HttpStatusCode.OK)
                    } catch (e: IllegalArgumentException) {
                        call.respond(HttpStatusCode.BadRequest)
                    }
                }
            }
        }
        val file = "game.exe" to byteArrayOf(0, 1, 2, 3)
        val normal = multipart(listOf(file))
        val invalid = listOf(
            multipart(emptyList()),
            multipart(listOf(file), emptyMap()),
            multipart(listOf(file), mapOf("projectId" to "../other")),
            multipart(listOf(file), mapOf("projectId" to "test", "expectedAppId" to "other:test")),
            multipart(listOf(file), mapOf("projectId" to "test", "note" to "x".repeat(9900))),
            multipart(listOf(file), mapOf("projectId" to "test", "versionName" to "bad\nname")),
            multipart(listOf(file, "GAME.exe" to byteArrayOf(4))),
            multipart(listOf("Café" to byteArrayOf(1), "Cafe\u0301" to byteArrayOf(2))),
            multipart(listOf("../x" to byteArrayOf(1))),
            multipart(listOf(file, "empty" to byteArrayOf())),
            multipart(List(33) { "$it" to file.second }),
            normal.copyOf(normal.size - 4),
            normal.copyOf(normal.size - 24),
            normal + byteArrayOf(1),
        )
        for ((index, bytes) in invalid.withIndex()) {
            val response = client.post("/upload") { contentType(multipartType); setBody(bytes) }
            assertEquals(HttpStatusCode.BadRequest, response.status, "invalid multipart $index")
        }
        assertEquals(HttpStatusCode.BadRequest, client.post("/upload") { setBody(file.second) }.status)
    }

    @Test
    fun `reject ambiguous policies and obsolete parameters`() {
        fun params(vararg pairs: Pair<String, String>) = Parameters.build { pairs.forEach { append(it.first, it.second) } }
        val id = "b3754972-4ba1-4768-9d72-0458a6464fe9"
        val keep = "keepLatest" to "true"
        val replace = "replaceReleaseId" to id
        val edit = "addToReleaseId" to id
        val file = "replaceFileId" to id
        assertEquals(UploadPolicy.Append, uploadPolicy(Parameters.Empty))
        assertEquals(UploadPolicy.Append, uploadPolicy(params("keepLatest" to "false")))
        assertEquals(UploadPolicy.Replace(id), uploadPolicy(params(replace)))
        assertEquals(UploadPolicy.Edit(id), uploadPolicy(params(edit)))
        assertEquals(UploadPolicy.Edit(id, id), uploadPolicy(params(edit, file)))
        for (bad in listOf(params(file), params(keep, replace), params(keep, edit), params(edit, replace),
            params(keep, keep), params("keepLatest" to "maybe"), params("replaceVersionId" to id),
            params("replaceReleaseId" to "../other"))) {
            assertFailsWith<IllegalArgumentException> { uploadPolicy(bad) }
        }
    }

    @Test
    fun `ZIP is generated incrementally with original names and exact bytes`() = runBlocking {
        val files = listOf(ReleaseFile("1", "Game 你好.dmg", 900000, "mac"), ReleaseFile("2", "Game.apk", 900000, "apk"))
        val data = ByteArray(900000) { it.toByte() }
        val bytes = ByteArrayOutputStream()
        streamReleaseZip(files, { path, accept ->
            if (path == "apk") assertTrue(bytes.size() > 800000)
            for (i in data.indices step 60000) accept(data.copyOfRange(i, i + 60000))
        }) { bytes.write(it) }
        ZipInputStream(bytes.toByteArray().inputStream()).use { zip ->
            files.forEach {
                assertEquals(it.fileName, zip.nextEntry.name)
                assertContentEquals(data, zip.readBytes())
            }
            assertEquals(null, zip.nextEntry)
        }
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
    fun `retired routes are not registered`() = testApplication {
        application { module() }
        assertEquals(HttpStatusCode.NotFound, client.post("/v1/user/subscription/refresh").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/billing/refresh").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/v1/apps/owner:game/versions").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/v1/apps/owner:game/versions/abc/download").status)
        assertTrue(client.post("/v1/apps").status in setOf(HttpStatusCode.NotFound, HttpStatusCode.MethodNotAllowed))
    }

    @Test
    fun `release write and download routes require authentication`() = testApplication {
        application { module() }
        for (route in listOf("download", "files/def/download")) {
            assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/apps/owner:game/releases/abc/$route").status)
        }
        assertEquals(HttpStatusCode.Unauthorized, client.delete("/v1/apps/owner:game/releases/abc/files/def").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/releases?keepLatest=true").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/apps/owner:game/icon").status)
    }
}

internal val multipartType = ContentType.parse("multipart/form-data; boundary=drebin-test-boundary")

internal fun multipart(
    files: List<Pair<String, ByteArray>>,
    fields: Map<String, String> = mapOf("projectId" to "game"),
): ByteArray = ByteArrayOutputStream().apply {
    fun text(s: String) = write(s.encodeToByteArray())
    for ((name, value) in fields) {
        text("--drebin-test-boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
    }
    for ((name, data) in files) {
        text("--drebin-test-boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"$name\"\r\n")
        text("Content-Type: application/octet-stream\r\n\r\n")
        write(data)
        text("\r\n")
    }
    text("--drebin-test-boundary--\r\n")
}.toByteArray()
