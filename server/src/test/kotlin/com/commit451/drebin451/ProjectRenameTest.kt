package com.commit451.drebin451

import com.commit451.drebin451.model.RenameProjectRequest
import io.ktor.client.request.patch
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.patch
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class ProjectRenameTest {
    @Test
    fun `rename requires sign-in before reading the body`() = testApplication {
        application { module() }
        assertEquals(HttpStatusCode.Unauthorized, client.patch("/v1/apps/owner:game").status)
    }

    @Test
    fun `rename accepts only a bounded plain display name`() = testApplication {
        application {
            routing {
                patch("/name") {
                    try {
                        call.respondText(call.receiveProjectName())
                    } catch (_: IllegalArgumentException) {
                        call.respondText("Invalid", status = HttpStatusCode.BadRequest)
                    }
                }
            }
        }
        suspend fun send(json: String) = client.patch("/name") {
            contentType(ContentType.Application.Json)
            setBody(json)
        }
        fun encode(name: String) = Json.encodeToString(RenameProjectRequest(name))
        assertEquals("Orbit 🎮", send(encode("  Orbit 🎮  ")).bodyAsText())
        val max = "🎮".repeat(128)
        assertEquals(max, send(encode(max)).bodyAsText())
        for (invalid in listOf(
            "", "{}", "not JSON", """{"projectName":null}""", """{"projectName":"Test","shareId":"other"}""",
            encode(" "), encode("a\nb"), encode(max + "!"), " ".repeat(4096) + encode("Game"),
        )) {
            assertEquals(HttpStatusCode.BadRequest, send(invalid).status)
        }
    }
}
