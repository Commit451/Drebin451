package com.commit451.drebin451

import com.commit451.drebin451.firebase.Firebasis
import com.commit451.drebin451.firebase.requireUser
import com.commit451.drebin451.model.AddOrganizationMemberRequest
import com.commit451.drebin451.model.ChangeOrganizationRoleRequest
import com.commit451.drebin451.model.CreateOrganizationRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.readBuffer
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json

private suspend inline fun <reified T> ApplicationCall.organizationRequest(): T {
    require(request.contentType().match(ContentType.Application.Json)) { "Send the request as JSON." }
    val bytes = receiveChannel().readBuffer(4097L).readByteArray()
    require(bytes.size <= 4096) { "Request too large." }
    return try {
        Json.decodeFromString<T>(bytes.decodeToString(throwOnInvalidSequence = true))
    } catch (_: CharacterCodingException) {
        throw IllegalArgumentException("Use UTF-8.")
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("Invalid organization request.")
    }
}

internal fun Route.organizationRoutes() {
    route("/v1/organizations") {
        get {
            val auth = requireUser() ?: return@get
            call.respond(Firebasis.organizations.list(auth.uid))
        }
        get("/{id}") {
            val auth = requireUser() ?: return@get
            call.respond(Firebasis.organizations.view(requireNotNull(call.parameters["id"]), auth.uid))
        }
        post {
            val auth = requireUser() ?: return@post
            val request = call.organizationRequest<CreateOrganizationRequest>()
            call.respond(Firebasis.organizations.create(auth.uid, request.name))
        }
        delete("/{id}") {
            val auth = requireUser() ?: return@delete
            Firebasis.organizations.delete(requireNotNull(call.parameters["id"]), auth.uid)
            call.respond(HttpStatusCode.NoContent)
        }
        post("/{id}/members") {
            val auth = requireUser() ?: return@post
            val request = call.organizationRequest<AddOrganizationMemberRequest>()
            Firebasis.organizations.addMember(requireNotNull(call.parameters["id"]), auth.uid, request.emailOrId, request.role)
            call.respond(HttpStatusCode.NoContent)
        }
        patch("/{id}/members/{uid}") {
            val auth = requireUser() ?: return@patch
            val request = call.organizationRequest<ChangeOrganizationRoleRequest>()
            Firebasis.organizations.changeRole(
                requireNotNull(call.parameters["id"]), auth.uid, requireNotNull(call.parameters["uid"]), request.role,
            )
            call.respond(HttpStatusCode.NoContent)
        }
        delete("/{id}/members/{uid}") {
            val auth = requireUser() ?: return@delete
            Firebasis.organizations.removeMember(
                requireNotNull(call.parameters["id"]), auth.uid, requireNotNull(call.parameters["uid"]),
            )
            call.respond(HttpStatusCode.NoContent)
        }
        post("/{id}/projects/{projectId}") {
            val auth = requireUser() ?: return@post
            Firebasis.organizations.assignProject(
                requireNotNull(call.parameters["id"]), auth.uid, requireNotNull(call.parameters["projectId"]), true,
            )
            call.respond(HttpStatusCode.NoContent)
        }
        delete("/{id}/projects/{projectId}") {
            val auth = requireUser() ?: return@delete
            Firebasis.organizations.assignProject(
                requireNotNull(call.parameters["id"]), auth.uid, requireNotNull(call.parameters["projectId"]), false,
            )
            call.respond(HttpStatusCode.NoContent)
        }
    }
}
