package com.commit451.drebin451

import com.commit451.drebin451.apikey.ApiKeys
import com.commit451.drebin451.firebase.Firebasis
import com.commit451.drebin451.firebase.forViewer
import com.commit451.drebin451.firebase.readSnapshot
import com.commit451.drebin451.model.ApiKey
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.AppSharePreview
import com.commit451.drebin451.model.RenameProjectRequest
import com.commit451.drebin451.model.Organization
import com.commit451.drebin451.model.OrganizationRole.Member
import com.commit451.drebin451.model.OrganizationRole.Owner
import com.commit451.drebin451.model.PaginatedResponse
import com.commit451.drebin451.model.PlanLimits
import com.commit451.drebin451.model.StorageStatus
import com.commit451.drebin451.model.StorageBreakdown
import com.commit451.drebin451.storage.B2ObjectStorage
import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserRecord
import com.google.firebase.cloud.FirestoreClient
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import java.util.zip.ZipInputStream
import java.util.Date
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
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
        contentType: String = "application/octet-stream",
    ): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(URI("$base/$path")).timeout(Duration.ofSeconds(30))
        if (token != null) request.header("X-API-Key", token)
        if (body != null) request.header("Content-Type", contentType)
        request.method(method, body?.let(HttpRequest.BodyPublishers::ofByteArray) ?: HttpRequest.BodyPublishers.noBody())
        val result = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray())
        assertEquals(expected, result.statusCode(), "$method $path: ${result.body().decodeToString(0, minOf(500, result.body().size))}")
        return result
    }

    private inline fun <reified T> HttpResponse<ByteArray>.json() = Json.decodeFromString<T>(body().decodeToString())

    private fun upload(
        vararg files: Pair<String, ByteArray>,
        query: String = "",
        expected: Int = 200,
        token: String = key,
        fields: Map<String, String> = mapOf("projectId" to "game"),
    ) = api("releases$query", "POST", multipart(files.toList(), fields), token, expected, multipartType.toString())

    private fun checkArchive(response: HttpResponse<ByteArray>, expected: List<Pair<String, ByteArray>>) {
        assertEquals("application/zip", response.headers().firstValue("Content-Type").get())
        assertTrue(response.headers().firstValue("Content-Disposition").get().contains(".zip"))
        ZipInputStream(response.body().inputStream()).use { zip ->
            for ((name, data) in expected) {
                assertEquals(name, zip.nextEntry.name)
                assertContentEquals(data, zip.readBytes())
            }
            assertEquals(null, zip.nextEntry)
        }
    }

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
            val mac = "Game 你好.dmg" to byteArrayOf(0, 42, -1)
            val android = "Game.apk" to byteArrayOf(2, 4)
            val ios = "Game.ipa" to byteArrayOf(5, 6)
            val win = "Game.exe" to byteArrayOf(8, 10)
            val linux = "Game-linux" to byteArrayOf(99)
            val first = upload(mac, android, ios, fields = mapOf("projectId" to "game", "projectName" to "My game",
                "versionName" to "Preview", "note" to "Release 🎮")).json<AppVersion>()
            val path = "apps/${first.appId}"
            val store = B2ObjectStorage()
            val filePrefix = "releases/files/$uid/"
            val iconPrefix = "releases/icons/$uid/"
            fun releases() = api("$path/releases").json<PaginatedResponse<AppVersion>>().items
            fun app() = api(path).json<App>()
            fun usage() = api("user/storage").json<StorageStatus>().usedBytes
            fun root(v: AppVersion) = "$path/releases/${v.id}"
            fun member(v: AppVersion, index: Int) = "${root(v)}/files/${v.files[index].id}"
            val share = app().shareId
            assertEquals("$uid:game", first.appId)
            assertEquals("Preview", app().latestVersionName)
            assertEquals("My game", app().label)
            assertEquals(7L, usage())
            assertEquals(3, first.files.size)
            assertTrue(app().imageUrl.isEmpty())
            assertEquals(7L, api("user/storage/breakdown").json<StorageBreakdown>().apps.single().bytes)
            val archive = "${root(first)}/download"
            val single = "${member(first, 0)}/download"
            for (url in listOf(archive, single)) {
                api(url, token = recipient, expected = 403)
                api(url, token = null, expected = 401)
            }
            checkOrganizations(first, recipient, share)
            api("app-shares/$share", "POST", token = recipient)
            val response = api(single, token = recipient)
            assertContentEquals(mac.second, response.body())
            assertEquals("nosniff", response.headers().firstValue("X-Content-Type-Options").get())
            assertTrue(response.headers().firstValue("Content-Disposition").get().contains("Game%20%E4%BD%A0%E5%A5%BD.dmg"))
            checkArchive(api(archive, token = recipient), listOf(mac, android, ios))
            api(member(first, 1), "DELETE", token = recipient, expected = 403)
            api(root(first), "DELETE", token = recipient, expected = 403)
            val png = ByteArrayOutputStream().apply {
                ImageIO.write(BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB), "png", this)
            }.toByteArray()
            api("$path/icon", "POST", png, token = recipient, expected = 403)
            val edited = api("$path/icon", "POST", png).json<App>()
            val editedAgain = api("$path/icon", "POST", png).json<App>()
            assertNotEquals(edited.imageUrl, editedAgain.imageUrl)
            assertEquals(editedAgain.imageUrl, app().imageUrl)
            assertEquals(3, ImageIO.read(api("app-shares/$share/icon", token = null).body().inputStream()).width)
            api("$path/icon", "POST", byteArrayOf(42), expected = 400)
            api("$path/icon", "DELETE", token = recipient, expected = 403)
            // A rename is a project-only operation. Public previews, owner and recipient views
            // all pick up the change without republishing or granting the recipient write access.
            fun rename(name: String, token: String? = key, expected: Int = 200) = api(
                path, "PATCH", Json.encodeToString(RenameProjectRequest(name)).encodeToByteArray(),
                token, expected, "application/json",
            )
            rename("No login", token = null, expected = 401)
            rename("Not the owner", token = recipient, expected = 403)
            rename("    ", expected = 400)
            rename("two\nlines", expected = 400)
            rename("x".repeat(129), expected = 400)
            api(path, "PATCH", """{"projectName":"Other","projectId":"new"}""".encodeToByteArray(),
                expected = 400, contentType = "application/json")
            assertEquals(editedAgain, app())
            val renamed = rename("  Orbit 🎮  ").json<App>()
            assertEquals(editedAgain.copy(label = "Orbit 🎮"), renamed)
            assertEquals(renamed, app())
            assertEquals(renamed, api(path, token = recipient).json<App>())
            assertEquals(renamed, api("shared-apps", token = recipient).json<PaginatedResponse<App>>().items.single())
            assertEquals(renamed, api("apps").json<PaginatedResponse<App>>().items.single())
            assertEquals(AppSharePreview("Orbit 🎮", true), api("app-shares/$share", token = null).json<AppSharePreview>())
            assertEquals(first, releases().single())
            assertEquals(7L, usage())
            checkArchive(api(archive, token = recipient), listOf(mac, android, ios))
            val add = "?addToReleaseId=${first.id}"
            upload(win, query = add, token = recipient, expected = 404)
            upload(mac, query = add, expected = 400)
            val more = upload(win, linux, query = add).json<AppVersion>()
            assertEquals(first.id, more.id)
            assertEquals(first.note, more.note)
            assertEquals(1, app().versionCount)
            assertEquals(10L, usage())
            val mac2 = "Game 2.dmg" to byteArrayOf(6)
            val swapped = upload(mac2, query = "$add&replaceFileId=${first.files.first().id}").json<AppVersion>()
            assertEquals(more.files.drop(1), swapped.files.drop(1))
            api(single, expected = 404)
            checkArchive(api(archive), listOf(mac2, android, ios, win, linux))
            api(member(swapped, 4), "DELETE")
            assertEquals(7L, usage())
            val second = upload(ios, win).json<AppVersion>()
            assertEquals(11L, usage())
            upload(linux, query = add)
            assertEquals(second.id, releases().first().id)
            assertEquals(12L, usage())
            upload(linux, query = "?replaceReleaseId=${UUID.randomUUID()}", expected = 404)
            upload(mac, "bad" to byteArrayOf(), query = "?keepLatest=true", expected = 400)
            val truncated = multipart(listOf(mac, win)).let { it.copyOf(it.size - 6) }
            api("releases?keepLatest=true", "POST", truncated, expected = 400, contentType = multipartType.toString())
            assertEquals(listOf(second.id, first.id), releases().map { it.id })
            assertEquals(7, store.list(filePrefix).size)
            assertEquals(12L, usage())
            // Simulate a full quota. Reject growth; allow same-size and smaller replacements.
            val userDoc = FirestoreClient.getFirestore().collection("users").document(uid)
            userDoc.update("releaseStorageBytes", PlanLimits.FREE_STORAGE_BYTES).get()
            upload("large.dmg" to ByteArray(13), query = "?keepLatest=true", expected = 402)
            assertEquals(PlanLimits.FREE_STORAGE_BYTES, usage())
            checkArchive(api(archive), listOf(mac2, android, ios, win, linux))
            val replaced = upload(win, ios, query = "?replaceReleaseId=${second.id}")
            assertEquals("replace", replaced.headers().firstValue(UPLOAD_POLICY).get())
            assertEquals(PlanLimits.FREE_STORAGE_BYTES, usage())
            userDoc.update("releaseStorageBytes", 12L).get()
            api(root(second), expected = 404)
            assertEquals(2, releases().size)
            val candidates = listOf(mac, win).map { platform -> async(Dispatchers.IO) {
                val result = upload(platform, ios, query = "?keepLatest=true")
                assertEquals("keep-latest", result.headers().firstValue(UPLOAD_POLICY).get())
                result.json<AppVersion>()
            } }.awaitAll()
            val latest = releases().single()
            assertTrue(candidates.any { it.id == latest.id })
            assertEquals(share, app().shareId)
            assertEquals(editedAgain.imageUrl, app().imageUrl)
            assertEquals(renamed.label, app().label)
            assertEquals(1, app().versionCount)
            assertEquals(latest.totalBytes, usage())
            assertEquals(2, store.list(filePrefix).size)
            assertEquals(1, store.list(iconPrefix).size)
            api(archive, expected = 404)
            api("$path/icon", "DELETE")
            api("app-shares/$share/icon", token = null, expected = 404)
            assertTrue(store.list(iconPrefix).isEmpty())
            System.getenv("DREBIN_ACTION_ENTRY")?.let { entry ->
                val actionFiles = listOf(mac, android, ios, "readme.txt" to "hello".encodeToByteArray())
                runAction(entry, actionFiles, png)
                val published = releases().single()
                assertEquals("CI build", published.versionName)
                assertEquals("Game from CI", app().label)
                assertEquals(share, app().shareId)
                assertTrue(app().imageUrl.isNotEmpty())
                assertEquals(actionFiles.size, store.list(filePrefix).size)
                checkArchive(api("${root(published)}/download", token = recipient), actionFiles)
                runAction(entry, listOf(win), addTo = published.id)
                checkArchive(api("${root(published)}/download"), actionFiles + win)
                runAction(entry, listOf(mac2), addTo = published.id, replaceFile = published.files.first().id)
                checkArchive(api("${root(published)}/download"), listOf(mac2) + actionFiles.drop(1) + win)
                runAction(entry, listOf(mac, ios), replaceRelease = published.id)
                val replacedByAction = releases().single()
                assertNotEquals(published.id, replacedByAction.id)
                checkArchive(api("${root(replacedByAction)}/download"), listOf(mac, ios))
            }
            val last = releases().single()
            api(root(last), "DELETE", expected = 204)
            assertTrue(releases().isEmpty())
            assertEquals(0L, usage())
            assertEquals(share, app().shareId)
            api(path, "DELETE", expected = 204)
            // Reusing a deleted project ID must not re-grant access to its old recipients.
            val recreated = upload(linux).json<AppVersion>()
            assertNotEquals(share, app().shareId)
            api("${root(recreated)}/download", token = recipient, expected = 403)
            assertTrue(api("shared-apps", token = recipient).json<PaginatedResponse<App>>().items.isEmpty())
            api(path, "DELETE", expected = 204)
            System.getenv("DREBIN_TEST_APK")?.let { apkPath ->
                val apk = "Not the project name.apk" to File(apkPath).readBytes()
                val bundle = upload(mac, apk, ios).json<AppVersion>()
                assertEquals("game", app().projectId)
                assertEquals("game", app().label)
                assertTrue(app().imageUrl.isNotBlank(), "Expected a raster icon in the debug APK")
                assertContentEquals(apk.second, api("${member(bundle, 1)}/download").body())
                val custom = api("$path/icon", "POST", png).json<App>()
                val next = upload(apk, query = "?keepLatest=true").json<AppVersion>()
                assertEquals(custom.imageUrl, app().imageUrl)
                assertEquals(custom.shareId, app().shareId)
                assertEquals(1, app().versionCount)
                assertEquals(apk.second.size.toLong(), usage())
                api(member(next, 0), "DELETE", expected = 400)
                // Two APKs with the same manifest and different names are distinct distributions.
                System.getenv("DREBIN_ACTION_ENTRY")?.let { action ->
                    val two = listOf(apk, "second.apk" to apk.second)
                    runAction(action, two)
                    assertEquals(two.map { it.first }, releases().single().files.map { it.fileName })
                    assertEquals(apk.second.size * 2L, usage())
                }
                api(path, "DELETE", expected = 204)
                assertEquals(0, usage())
            }
            assertTrue(store.list(filePrefix).isEmpty())
            assertTrue(store.list(iconPrefix).isEmpty())
        } finally {
            server.stop(0, 2000)
            firebase.delete()
            http.close()
        }
    }

    private suspend fun checkOrganizations(first: AppVersion, recipient: String, share: String) {
        val viewer = "viewer-$uid"
        val outsider = createKey("outsider-$uid")
        val game = "apps/${first.appId}"
        val release = "$game/releases/${first.id}"
        val file = "$release/files/${first.files.first().id}/download"
        fun postJson(path: String, json: String, token: String = key, expected: Int = 204) =
            api(path, "POST", json.encodeToByteArray(), token, expected, "application/json")
        fun create(name: String) = postJson("organizations", """{"name":"$name"}""", expected = 200).json<Organization>()
        fun shared(query: String = "") = api("shared-apps$query", token = recipient).json<PaginatedResponse<App>>()
        fun orgs(token: String) = api("organizations", token = token).json<List<Organization>>()
        api("organizations", token = null, expected = 401)
        postJson("organizations", """{"name":" "}""", expected = 400)
        postJson("organizations", """{"name":"Team","memberIds":["$viewer"]}""", expected = 400)
        val org = create(" Test Team ")
        assertTrue(org.isOwner)
        assertEquals(uid, org.members.single().uid)
        assertEquals(Owner, org.members.single().role)
        assertEquals("Test Team", org.name)
        val team = "organizations/${org.id}"
        val assignment = "$team/projects/game"
        fun add(value: String, expected: Int = 204, token: String = key) =
            postJson("$team/members", """{"emailOrId":"$value"}""", token, expected)
        api(assignment, "POST", expected = 204)
        api(assignment, "POST", expected = 204)
        assertEquals(listOf(org.id), api(game).json<App>().organizationIds)
        assertTrue(shared().items.isEmpty())
        add(uid, 400)
        add("unknown-$uid", 400)
        add("not/a/uid", 400)
        add("invalid@", 400)
        api("$team/projects/unknown", "POST", expected = 404)
        // Optional Firebase Auth emulator: verify that a claimed but unverified address grants nothing.
        System.getenv("FIREBASE_AUTH_EMULATOR_HOST")?.let { host ->
            check(host.matches(Regex("127\\.0\\.0\\.1:[0-9]+")))
            val auth = FirebaseAuth.getInstance()
            val email = "$viewer@example.invalid"
            add(email, 400)
            auth.createUser(UserRecord.CreateRequest().setUid(viewer).setEmail(email).setEmailVerified(false))
            add(email, 400)
            assertTrue(shared().items.isEmpty())
            auth.updateUser(UserRecord.UpdateRequest(viewer).setEmailVerified(true))
            add(email)
            assertEquals(first.appId, shared().items.single().id)
            api("$team/members/$viewer", "DELETE", expected = 204)
            auth.deleteUser(viewer)
        }
        // An old project reference must not carry its assignment into a later membership.
        val beforeJoin = requireNotNull(Firebasis.getApp(first.appId))
        val notification = "app-shares/${Firebasis.followTarget(beforeJoin)}"
        assertEquals(listOf(org.id), beforeJoin.organizationIds)
        api(game, token = recipient, expected = 403)
        checkChangingAccess(first.appId, viewer) {
            api(assignment, "DELETE", expected = 204)
            add(viewer)
        }
        assertTrue(shared().items.isEmpty())
        assertTrue(api(team, token = recipient).json<Organization>().projects.isEmpty())
        api(notification, "POST", token = recipient, expected = 404)
        for (path in listOf(game, "$game/releases", release, "$release/note", file, "$release/download")) {
            api(path, token = recipient, expected = 403)
        }
        api(assignment, "POST", expected = 204)
        add(viewer)
        assertEquals(listOf(uid, viewer), orgs(key).single().members.map { it.uid })
        assertEquals(api(team, token = recipient).json<Organization>(), orgs(recipient).single())
        checkRoles(team, viewer, recipient, outsider, first.appId)
        assertTrue(orgs(outsider).isEmpty())
        assertTrue(api("apps", token = recipient).json<PaginatedResponse<App>>().items.isEmpty())
        assertTrue(api("shared-apps").json<PaginatedResponse<App>>().items.isEmpty())
        val visible = shared().items.single()
        assertEquals(uid, visible.ownerUserId)
        assertEquals(listOf(org.name), visible.sharedVia)
        assertTrue(visible.shareId.isEmpty() && visible.organizationIds.isEmpty())
        assertEquals(visible, api(game, token = recipient).json<App>())
        assertEquals(visible, api(notification, "POST", token = recipient).json<App>())
        api(notification, "POST", token = outsider, expected = 404)
        api("$game/releases", token = recipient)
        api(release, token = recipient)
        api("$release/note", token = recipient)
        api(file, token = recipient)
        api("$release/download", token = recipient)
        api(file, token = outsider, expected = 403)
        api(game, "DELETE", token = recipient, expected = 403)
        api("$release/note", "DELETE", token = recipient, expected = 403)
        api("$game/share-id/refresh", "POST", token = recipient, expected = 403)
        api(assignment, "POST", token = recipient, expected = 403)
        api(assignment, "DELETE", token = recipient, expected = 403)
        add("outsider-$uid", 403, recipient)
        api("$team/members/$viewer", "DELETE", token = outsider, expected = 403)
        api(team, "DELETE", token = recipient, expected = 403)
        // Assign a project after joining and publish again. Pagination must not duplicate overlapping grants.
        fun publish() = upload("readme.txt" to byteArrayOf(1), fields = mapOf("projectId" to "second.app")).json<AppVersion>()
        val second = publish()
        assertEquals(listOf(first.appId), shared().items.map { it.id })
        api("$team/projects/second.app", "POST", expected = 204)
        val next = publish()
        api("apps/${next.appId}/releases/${next.id}/download", token = recipient)
        val page = shared("?pageSize=1")
        assertEquals(second.appId, page.items.single().id)
        assertEquals(first.appId, shared("?pageSize=1&pageToken=${requireNotNull(page.nextPageToken)}").items.single().id)
        // Rotating the link must not turn an organization-only viewer into a direct recipient.
        val oldShare = api("apps/${second.appId}").json<App>().shareId
        api("apps/${second.appId}/share-id/refresh", "POST")
        api("app-shares/$oldShare", "POST", token = recipient, expected = 404)
        assertTrue(api("apps/${second.appId}", token = recipient).json<App>().shareId.isEmpty())
        api("apps/${second.appId}", "DELETE", expected = 204)
        publish()
        api("apps/${second.appId}", token = recipient, expected = 403)
        api("apps/${second.appId}", "DELETE", expected = 204)
        api(assignment, "DELETE", expected = 204)
        assertTrue(shared().items.isEmpty())
        api(file, token = recipient, expected = 403)
        api(assignment, "POST", expected = 204)
        api("$team/members/$viewer", "DELETE", expected = 204)
        assertTrue(shared().items.isEmpty())
        api(notification, "POST", token = recipient, expected = 404)
        api("$release/download", token = recipient, expected = 403)
        add(viewer)
        val direct = api("app-shares/$share", "POST", token = recipient).json<App>()
        assertEquals(share, direct.shareId)
        assertTrue(direct.organizationIds.isEmpty())
        assertEquals(direct, shared().items.single())
        api("$team/members/$viewer", "DELETE", token = recipient, expected = 204)
        assertEquals(share, shared().items.single().shareId)
        add(viewer)
        api("shared-apps/${first.appId}", "DELETE", token = recipient, expected = 204)
        assertEquals(visible, shared().items.single())
        val secondTeam = create("QA")
        postJson("organizations/${secondTeam.id}/members", """{"emailOrId":"$viewer"}""")
        api("organizations/${secondTeam.id}/projects/game", "POST", expected = 204)
        assertEquals(listOf("QA", org.name), shared().items.single().sharedVia)
        api("organizations/${secondTeam.id}", "DELETE", expected = 204)
        assertEquals(visible, shared().items.single())
        // A deleted account loses membership and the groups it owns, not another owner's group.
        postJson("organizations", """{"name":"Personal"}""", token = outsider, expected = 200)
        add("outsider-$uid")
        Firebasis.organizations.removeAccount("outsider-$uid")
        assertTrue(orgs(outsider).isEmpty())
        assertEquals(listOf(uid, viewer), orgs(key).single().members.map { it.uid })
        api(team, "DELETE", expected = 204)
        assertTrue(orgs(recipient).isEmpty() && shared().items.isEmpty())
        assertTrue(api(game).json<App>().organizationIds.isEmpty())
        api(file, token = recipient, expected = 403)
    }

    /** Pause between project and membership reads. Neither side of the change permits access. */
    private suspend fun checkChangingAccess(appId: String, viewer: String, change: () -> Unit) = coroutineScope {
        val db = FirestoreClient.getFirestore()
        val projectRead = CompletableDeferred<Unit>()
        val resume = CountDownLatch(1)
        val visible = async(Dispatchers.IO) {
            db.readSnapshot { tx ->
                val ref = db.collection("projects").document(appId)
                val project = requireNotNull(tx.get(ref).get().toObject(App::class.java))
                projectRead.complete(Unit)
                check(resume.await(10, TimeUnit.SECONDS)) { "Timed out waiting for roster changes" }
                project.forViewer(viewer, null, Firebasis.organizations.forProject(tx, project))
            }
        }
        try {
            withTimeout(10_000) { projectRead.await() }
            change()
        } finally {
            resume.countDown()
        }
        assertNull(visible.await(), "An old assignment must not combine with a new membership")
    }

    private suspend fun checkRoles(team: String, viewer: String, recipient: String, outsider: String, appId: String) {
        val other = "outsider-$uid"
        fun view(token: String) = api(team, token = token).json<Organization>()
        fun add(target: String, role: String, actor: String = key, status: Int = 204) =
            api("$team/members", "POST", """{"emailOrId":"$target","role":"$role"}""".encodeToByteArray(),
                actor, status, "application/json")
        fun edit(target: String, role: String, actor: String = key, status: Int = 204) =
            api("$team/members/$target", "PATCH", """{"role":"$role"}""".encodeToByteArray(),
                actor, status, "application/json")
        fun leave(target: String, actor: String, status: Int = 204) =
            api("$team/members/$target", "DELETE", token = actor, expected = status)
        api(team, token = null, expected = 401)
        api(team, token = outsider, expected = 404)
        assertEquals(listOf(Owner, Member), view(key).members.map { it.role })
        assertEquals(appId, view(recipient).projects.single().appId)
        assertEquals("My game", view(recipient).projects.single().name)
        assertEquals(listOf("", viewer), view(recipient).members.map { it.uid })
        edit(viewer, "owner", recipient, 403)
        edit(uid, "member", outsider, 403)
        edit(other, "owner", status = 400)
        edit(viewer, "admin", status = 400)
        api("$team/members/$viewer", "PATCH", "{}".encodeToByteArray(), key, 400, "application/json")
        edit(uid, "member", status = 400)
        leave(uid, key, 400)
        add(viewer, "owner", status = 400) // Inviting someone again must not edit their role.
        add(other, "invalid", status = 400)
        add(other, "owner")
        assertEquals(2, view(outsider).ownerCount)
        assertTrue(view(outsider).isOwner)
        assertTrue(api("apps/$appId", token = outsider).json<App>().shareId.isBlank())
        api("apps/$appId", "DELETE", token = outsider, expected = 403)
        api("$team/projects/$appId", "POST", token = outsider, expected = 400)
        edit(viewer, "owner", outsider)
        assertTrue(view(recipient).isOwner)
        assertEquals(3, view(recipient).ownerCount)
        edit(other, "member", recipient)
        assertTrue(!view(outsider).isOwner)
        edit(viewer, "member", outsider, 403)
        leave(other, recipient)
        api(team, token = outsider, expected = 404)
        // Another owner can manage the organization without gaining control of any personal release.
        edit(uid, "member", recipient)
        assertTrue(!view(key).isOwner)
        assertEquals(1, view(key).ownerCount)
        edit(uid, "owner", key, 403)
        edit(viewer, "member", recipient, 400)
        leave(viewer, recipient, 400)
        assertTrue(api("apps/$appId", token = recipient).json<App>().shareId.isBlank())
        edit(uid, "owner", recipient)
        val contributed = listOf("game", "third").map { name ->
            val app = upload("notes.txt" to byteArrayOf(3), token = recipient, fields = mapOf("projectId" to name))
                .json<AppVersion>()
            api("$team/projects/$name", "POST", token = recipient, expected = 204)
            app.appId
        }
        assertEquals(3, view(key).projects.size)
        // Both newest apps belong to the viewer. Shared must keep scanning past them.
        val page = api("shared-apps?pageSize=1", token = recipient).json<PaginatedResponse<App>>()
        assertEquals(appId, page.items.single().id)
        assertEquals(contributed.toSet(), api("shared-apps").json<PaginatedResponse<App>>().items.map { it.id }.toSet())
        api("$team/projects/${contributed.first()}", "DELETE", expected = 204)
        api("apps/${contributed.first()}", expected = 403)
        edit(viewer, "member", recipient)
        assertTrue(!view(recipient).isOwner)
        assertEquals(2, view(recipient).projects.size)
        api("$team/projects/third", "DELETE", token = recipient, expected = 403)
        leave(viewer, key)
        add(viewer, "member")
        assertEquals(appId, view(key).projects.single().appId)
        contributed.forEach { id ->
            api("apps/$id", expected = 403)
            api("apps/$id", "DELETE", token = recipient, expected = 204)
        }
        // Co-owned organizations survive account deletion; a sole owner's organizations do not.
        add(other, "owner")
        Firebasis.organizations.removeAccount(other)
        assertEquals(listOf(uid, viewer), view(key).members.map { it.uid })
        assertEquals(1, view(key).ownerCount)

        val legacy = FirestoreClient.getFirestore().collection("organizations").document()
        legacy.create(mapOf("id" to legacy.id, "name" to "Legacy", "ownerUserId" to uid,
            "memberIds" to listOf(viewer))).get()
        val old = "organizations/${legacy.id}"
        assertEquals(listOf(Owner, Member), api(old).json<Organization>().members.map { it.role })
        assertTrue(api("organizations").json<List<Organization>>().any { it.id == legacy.id && it.isOwner })
        api("$old/members/$viewer", "PATCH", """{"role":"owner"}""".encodeToByteArray(), key, 204, "application/json")
        api("$old/members/$uid", "PATCH", """{"role":"member"}""".encodeToByteArray(), recipient, 204, "application/json")
        assertTrue(!api(old).json<Organization>().isOwner)
        assertTrue(!legacy.get().get().contains("ownerUserId"))
        api(old, "DELETE", expected = 403)
        api(old, "DELETE", token = recipient, expected = 204)

        // Both requests start from the same two-owner roster. The transaction must serialize them.
        val race = Firebasis.organizations.create(uid, "Concurrent changes")
        Firebasis.organizations.addMember(race.id, uid, viewer, Owner)
        val results = coroutineScope {
            listOf(uid, viewer).map { actor ->
                async(Dispatchers.IO) {
                    try {
                        Firebasis.organizations.changeRole(race.id, actor, actor, Member)
                        204
                    } catch (e: Exception) {
                        statusForException(e).value
                    }
                }
            }.awaitAll()
        }
        assertEquals(listOf(204, 400), results.sorted())
        val winner = if (results.first() == 400) key else recipient
        val finalRoster = api("organizations/${race.id}", token = winner).json<Organization>()
        assertTrue(finalRoster.isOwner)
        assertEquals(1, finalRoster.ownerCount)
        api("organizations/${race.id}", "DELETE", token = winner, expected = 204)
    }

    private fun runAction(
        entry: String,
        files: List<Pair<String, ByteArray>>,
        png: ByteArray? = null,
        addTo: String? = null,
        replaceFile: String? = null,
        replaceRelease: String? = null,
    ) {
        val dir = Files.createTempDirectory("drebin-action-").toFile()
        try {
            files.forEach { (name, data) -> File(dir, name).writeBytes(data) }
            val builder = ProcessBuilder("node", File(entry).absolutePath).directory(dir).redirectErrorStream(true)
            builder.environment().apply {
                clear()
                put("INPUT_API-URL", base)
                put("INPUT_API-KEY", key)
                put("INPUT_PROJECT-ID", "game")
                put("INPUT_FILES", files.joinToString("\n") { it.first })
                if (addTo != null) {
                    put("INPUT_ADD-TO-RELEASE-ID", addTo)
                    if (replaceFile != null) put("INPUT_REPLACE-FILE-ID", replaceFile)
                } else if (replaceRelease != null) {
                    put("INPUT_REPLACE-RELEASE-ID", replaceRelease)
                } else {
                    put("INPUT_PROJECT-NAME", "Game from CI")
                    put("INPUT_VERSION-NAME", "CI build")
                    put("INPUT_KEEP-LATEST", "true")
                }
                if (png != null) {
                    File(dir, "icon.png").writeBytes(png)
                    put("INPUT_ICON-PATH", "icon.png")
                }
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
