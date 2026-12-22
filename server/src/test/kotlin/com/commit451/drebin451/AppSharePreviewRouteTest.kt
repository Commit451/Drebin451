package com.commit451.drebin451

import com.commit451.drebin451.model.App
import com.commit451.drebin451.storage.StoredObject
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class AppSharePreviewRouteTest {
    private val share = "test_app-0123456789_____"

    @Test
    fun `preview never returns the app document or an owner-bearing icon URL`() = testApplication {
        val app = App(
            id = "private:com.example", ownerUserId = "private", ownerName = "Test User",
            applicationId = "com.example", label = "Example", shareId = share,
            imageUrl = "https://api.drebin451.com/v1/apps/private:com.example/icon?v=1",
            latestVersionCode = 123,
        )
        application {
            install(ContentNegotiation) { json() }
            routing { appSharePreviewRoutes(findApp = { id -> app.takeIf { id == share } }) }
        }
        val response = client.get("/v1/app-shares/$share")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(
            Json.parseToJsonElement("""{"label":"Example","hasIcon":true}""").jsonObject,
            Json.parseToJsonElement(response.bodyAsText()).jsonObject,
        )
    }

    @Test
    fun `revoking the share invalidates preview and icon without serving cached data`() = testApplication {
        var current: App? = App(label = "Example", shareId = share, imageUrl = "private")
        application {
            install(ContentNegotiation) { json() }
            routing {
                appSharePreviewRoutes(
                    findApp = { id -> current?.takeIf { it.shareId == id } },
                    loadIcon = { StoredObject("image".encodeToByteArray(), "image/png") },
                )
            }
        }
        val path = "/v1/app-shares/$share"
        val icon = client.get("$path/icon")
        assertEquals(HttpStatusCode.OK, icon.status)
        assertEquals("no-store", icon.headers[HttpHeaders.CacheControl])
        assertEquals("image/png", icon.headers[HttpHeaders.ContentType])
        current = null
        assertEquals(HttpStatusCode.NotFound, client.get(path).status)
        assertEquals(HttpStatusCode.NotFound, client.get("$path/icon").status)
    }

    @Test
    fun `malformed share ids do not trigger database lookups`() = testApplication {
        application {
            routing { appSharePreviewRoutes(findApp = { error("unexpected lookup") }) }
        }
        assertEquals(HttpStatusCode.NotFound, client.get("/v1/app-shares/owner:com.example").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/v1/app-shares/${"a".repeat(200)}/icon").status)
    }

    @Test
    fun `opening the share still requires authentication`() = testApplication {
        application { module() }
        assertEquals(HttpStatusCode.Unauthorized, client.post("/v1/app-shares/$share").status)
    }
}
