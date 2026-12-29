package com.commit451.drebin451

import com.commit451.drebin451.apikey.ApiKeys
import com.commit451.drebin451.firebase.Firebasis
import com.commit451.drebin451.model.ApiKey
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.PaginatedResponse
import com.commit451.drebin451.model.PlanLimits
import com.commit451.drebin451.model.StorageStatus
import com.commit451.drebin451.storage.B2ObjectStorage
import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.cloud.FirestoreClient
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.time.Duration
import java.util.Base64
import java.util.Date
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Opt-in end-to-end check. Only in-memory emulators on loopback; no FCM calls or real credentials. */
class LocalBuildIntegrationTest {
    private val uid = "test-${UUID.randomUUID()}"
    private val http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
    private lateinit var base: String
    private lateinit var key: String

    private suspend fun createKey(owner: String): String {
        Firebasis.getOrCreateUser(owner, "test@example.invalid", "Test")
        val generated = ApiKeys.generate()
        Firebasis.createApiKey(ApiKey(id = owner, ownerUserId = owner, tokenHash = generated.tokenHash))
        return generated.token
    }

    private fun api(
        path: String,
        method: String = "GET",
        body: ByteArray? = null,
        token: String? = key,
        expected: Int = 200,
        headers: Map<String, String> = emptyMap(),
    ): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(URI("$base/$path")).timeout(Duration.ofSeconds(30))
        if (token != null) request.header("X-API-Key", token)
        if (body != null) request.header("Content-Type", "application/octet-stream")
        headers.forEach { (name, value) -> request.header(name, value) }
        request.method(method, body?.let(HttpRequest.BodyPublishers::ofByteArray) ?: HttpRequest.BodyPublishers.noBody())
        val result = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray())
        assertEquals(expected, result.statusCode(), "$method $path: ${result.body().decodeToString(0, minOf(500, result.body().size))}")
        return result
    }

    private inline fun <reified T> HttpResponse<ByteArray>.json() = Json.decodeFromString<T>(body().decodeToString())

    private fun upload(name: String, data: ByteArray, query: String = "", expected: Int = 200) = api(
        "apps$query", "POST", data, expected = expected,
        headers = mapOf("X-Project-Id" to "game-mac", "X-File-Name-Base64" to Base64.getEncoder().encodeToString(name.encodeToByteArray())),
    )

    @Test
    fun `publish share edit replace delete and download with real local stores`() = runBlocking {
        assumeTrue(System.getenv("RUN_LOCAL_BUILD_TESTS") == "true")
        check(System.getenv("FIRESTORE_EMULATOR_HOST").matches(Regex("127\\.0\\.0\\.1:[0-9]+")))
        check(System.getenv("B2_ENDPOINT").matches(Regex("http://127\\.0\\.0\\.1:[0-9]+")))
        check(System.getenv("B2_BUCKET") == "demo-drebin-builds")
        check(System.getenv("B2_KEY_ID") == "testing" && System.getenv("B2_APPLICATION_KEY") == "testing")
        val firebase = FirebaseApp.initializeApp(FirebaseOptions.builder()
            .setProjectId("demo-drebin451")
            .setCredentials(GoogleCredentials.create(AccessToken("owner", Date(System.currentTimeMillis() + 3600000))))
            .build())
        val server = embeddedServer(Netty, configure = {
            configureCloudRunEngine(0, bindHost = "127.0.0.1")
        }) { configureApi { /* Never send notifications from local tests. */ } }.start(wait = false)
        try {
            base = "http://127.0.0.1:${server.engine.resolvedConnectors().single().port}/v1"
            key = createKey(uid)
            val recipient = createKey("viewer-$uid")
            val first = upload("Game 你好.dmg", byteArrayOf(0, 42, -1)).json<AppVersion>()
            val path = "apps/${first.appId}"
            fun builds() = api("$path/versions").json<PaginatedResponse<AppVersion>>().items
            fun app() = api(path).json<App>()
            fun usage() = api("user/storage").json<StorageStatus>().usedBytes
            fun download(build: AppVersion) = "$path/versions/${build.id}/download"
            val share = app().shareId
            assertEquals("$uid:project:game-mac", first.appId)
            assertEquals(3L, usage())
            api(download(first), token = recipient, expected = 403)
            api(download(first), token = null, expected = 401)
            api("app-shares/$share", "POST", token = recipient)
            val response = api(download(first), token = recipient)
            assertContentEquals(byteArrayOf(0, 42, -1), response.body())
            assertEquals("nosniff", response.headers().firstValue("X-Content-Type-Options").get())
            assertTrue(response.headers().firstValue("Content-Disposition").get().contains("Game%20%E4%BD%A0%E5%A5%BD.dmg"))
            val png = ByteArrayOutputStream().apply {
                ImageIO.write(BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB), "png", this)
            }.toByteArray()
            api("$path/icon", "POST", png, token = recipient, expected = 403)
            val edited = api("$path/icon", "POST", png).json<App>()
            assertTrue(edited.imageUrl.isNotEmpty())
            val editedAgain = api("$path/icon", "POST", png).json<App>()
            assertNotEquals(edited.imageUrl, editedAgain.imageUrl)
            assertEquals(editedAgain.imageUrl, app().imageUrl)
            assertEquals(3, ImageIO.read(api("app-shares/$share/icon", token = null).body().inputStream()).width)
            api("$path/icon", "POST", byteArrayOf(42), expected = 400)
            api("$path/icon", "DELETE", token = recipient, expected = 403)
            assertEquals(editedAgain.imageUrl, app().imageUrl)
            val second = upload("game.exe", byteArrayOf(1, 2)).json<AppVersion>()
            api("$path/versions/${second.id}", "DELETE", token = recipient, expected = 403)
            upload("bad.apk", byteArrayOf(1), "?keepLatest=true", expected = 400)
            upload("wrong.dmg", byteArrayOf(1), "?replaceVersionId=${UUID.randomUUID()}", expected = 404)
            assertEquals(listOf(second.id, first.id), builds().map { it.id })
            assertEquals(5L, usage())
            // Simulate other projects using the rest of the quota. An oversized replacement
            // must roll back, while one that fits the reclaimed space must succeed at full quota.
            val userDoc = FirestoreClient.getFirestore().collection("users").document(uid)
            userDoc.update("storageUsedBytes", PlanLimits.FREE_STORAGE_BYTES).get()
            upload("large.dmg", ByteArray(6), "?keepLatest=true", expected = 402)
            assertEquals(PlanLimits.FREE_STORAGE_BYTES, usage())
            assertEquals(listOf(second.id, first.id), builds().map { it.id })
            assertContentEquals(byteArrayOf(0, 42, -1), api(download(first)).body())
            val replacement = upload("New.ipa", byteArrayOf(4), "?replaceVersionId=${first.id}")
            assertEquals(PlanLimits.FREE_STORAGE_BYTES - 2, usage())
            userDoc.update("storageUsedBytes", 3L).get()
            assertEquals("replace", replacement.headers().firstValue(UPLOAD_POLICY).get())
            assertEquals(listOf(replacement.json<AppVersion>().id, second.id), builds().map { it.id })
            api(download(first), expected = 404)
            assertEquals(3L, usage())
            val candidates = listOf("game.zip", "game.dmg").map { name -> async(Dispatchers.IO) {
                val result = upload(name, name.encodeToByteArray(), "?keepLatest=true")
                assertEquals("keep-latest", result.headers().firstValue(UPLOAD_POLICY).get())
                result.json<AppVersion>()
            } }.awaitAll()
            val latest = builds().single()
            assertTrue(candidates.any { it.id == latest.id })
            assertContentEquals(latest.fileName.encodeToByteArray(), api(download(latest)).body())
            assertEquals(share, app().shareId)
            assertEquals(editedAgain.imageUrl, app().imageUrl)
            assertEquals(1, app().versionCount)
            assertEquals(latest.fileSizeBytes, usage())
            val store = B2ObjectStorage()
            assertEquals(1, store.list("builds/$uid/").size)
            assertEquals(1, store.list("icons/$uid/").size)
            api("$path/icon", "DELETE")
            api("app-shares/$share/icon", token = null, expected = 404)
            assertTrue(store.list("icons/$uid/").isEmpty())
            System.getenv("DREBIN_ACTION_ENTRY")?.let { entry ->
                runAction(entry, png)
                val actionBuild = builds().single()
                assertEquals("Rolling.dmg", actionBuild.fileName)
                assertEquals("CI build", actionBuild.versionName)
                assertEquals("Game for Mac", app().label)
                assertEquals(share, app().shareId)
                assertFalse(app().imageUrl.isEmpty())
                assertEquals(1, store.list("builds/$uid/").size)
                assertContentEquals(byteArrayOf(0, 1, -1, 2), api(download(actionBuild), token = recipient).body())
            }
            val last = builds().single()
            api("$path/versions/${last.id}", "DELETE", expected = 204)
            assertTrue(builds().isEmpty())
            assertEquals(0L, usage())
            assertEquals(share, app().shareId)
            api(path, "DELETE", expected = 204)
            System.getenv("DREBIN_TEST_APK")?.let { apkPath ->
                val data = File(apkPath).readBytes()
                val headers = mapOf("X-Apk-File-Name-Base64" to Base64.getEncoder().encodeToString("debug.apk".encodeToByteArray()))
                val apk = api("apps", "POST", data, headers = headers).json<AppVersion>()
                assertEquals("com.commit451.drebin451", apk.applicationId)
                assertEquals(AppVersion.CONTENT_TYPE_APK, apk.contentType)
                val android = "apps/${apk.appId}"
                val custom = api("$android/icon", "POST", png).json<App>()
                val next = api("apps?keepLatest=true", "POST", data, headers = headers).json<AppVersion>()
                val androidApp = api(android).json<App>()
                assertEquals(custom.imageUrl, androidApp.imageUrl)
                assertEquals(custom.shareId, androidApp.shareId)
                assertEquals(1, androidApp.versionCount)
                assertEquals(data.size.toLong(), usage())
                assertContentEquals(data, api("$android/versions/${next.id}/download").body())
                api(android, "DELETE", expected = 204)
                assertEquals(0, usage())
            }
            assertTrue(store.list("builds/$uid/").isEmpty())
            assertTrue(store.list("icons/$uid/").isEmpty())
        } finally {
            server.stop(0, 2000)
            firebase.delete()
            http.close()
        }
    }

    private fun runAction(entry: String, png: ByteArray) {
        val dir = Files.createTempDirectory("drebin-action-").toFile()
        try {
            File(dir, "Rolling.dmg").writeBytes(byteArrayOf(0, 1, -1, 2))
            File(dir, "icon.png").writeBytes(png)
            val builder = ProcessBuilder("node", File(entry).absolutePath).directory(dir).redirectErrorStream(true)
            builder.environment().apply {
                clear()
                put("INPUT_UPLOAD-URL", "$base/apps")
                put("INPUT_API-KEY", key)
                put("INPUT_PROJECT-ID", "game-mac")
                put("INPUT_PROJECT-NAME", "Game for Mac")
                put("INPUT_VERSION-NAME", "CI build")
                put("INPUT_FILE-PATH", "Rolling.dmg")
                put("INPUT_KEEP-LATEST", "true")
                put("INPUT_ICON-PATH", "icon.png")
                put("INPUT_TIMEOUT-SECONDS", "20")
            }
            val process = builder.start()
            if (!process.waitFor(30, TimeUnit.SECONDS)) process.destroyForcibly()
            assertEquals(0, process.exitValue(), process.inputStream.bufferedReader().readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}
