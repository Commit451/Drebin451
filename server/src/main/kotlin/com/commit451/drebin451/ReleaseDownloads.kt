package com.commit451.drebin451

import com.commit451.drebin451.firebase.BuildNotFound
import com.commit451.drebin451.firebase.Firebasis
import com.commit451.drebin451.firebase.ProjectNotFound
import com.commit451.drebin451.firebase.requireUser
import com.commit451.drebin451.firebase.validateFiles
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.ReleaseFile
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.utils.io.writeFully
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val releasePath = "/v1/apps/{appId}/releases/{releaseId}"

internal fun Route.releaseFileRoutes() {
    get("$releasePath/files/{fileId}/download") {
        val release = accessibleRelease() ?: return@get
        val file = release.files.singleOrNull { it.id == call.parameters["fileId"] } ?: throw BuildNotFound()
        file.verifySize()
        call.attachment(file.fileName)
        call.respondBytesWriter(contentType = ContentType.Application.OctetStream, contentLength = file.fileSizeBytes) {
            Firebasis.streamBlob(file.storagePath) { writeFully(it) }
        }
    }
    get("$releasePath/download") {
        val release = accessibleRelease() ?: return@get
        // Don't start a successful response if any member is already missing.
        validateFiles(release.files)
        release.files.forEach { it.verifySize() }
        call.attachment(release.archiveFileName)
        call.respondBytesWriter(contentType = ContentType.parse("application/zip")) {
            streamReleaseZip(release.files, Firebasis::streamBlob) { writeFully(it) }
        }
    }
    delete("$releasePath/files/{fileId}") {
        val auth = requireUser() ?: return@delete
        val params = call.parameters
        call.respond(Firebasis.deleteFile(
            requireNotNull(params["appId"]), requireNotNull(params["releaseId"]),
            requireNotNull(params["fileId"]), auth.uid,
        ))
    }
}

private suspend fun RoutingContext.accessibleRelease(): AppVersion? {
    val auth = requireUser() ?: return null
    val appId = requireNotNull(call.parameters["appId"])
    val app = Firebasis.getApp(appId) ?: throw ProjectNotFound()
    if (!Firebasis.canAccessApp(auth.uid, app)) {
        call.respond(HttpStatusCode.Forbidden)
        return null
    }
    return Firebasis.getVersion(appId, requireNotNull(call.parameters["releaseId"])) ?: throw BuildNotFound()
}

private suspend fun ReleaseFile.verifySize() {
    if (Firebasis.blobSize(storagePath) != fileSizeBytes) throw BuildNotFound()
}

internal fun downloadDisposition(fileName: String): String {
    val fallback = fileName.replace(Regex("[^A-Za-z0-9._ -]"), "_")
    val encoded = URLEncoder.encode(fileName, Charsets.UTF_8).replace("+", "%20").replace("*", "%2A")
    return "attachment; filename=\"$fallback\"; filename*=UTF-8''$encoded"
}

private fun ApplicationCall.attachment(fileName: String) {
    response.header(HttpHeaders.ContentDisposition, downloadDisposition(fileName))
    response.header(HttpHeaders.CacheControl, "private, no-store")
    response.header("X-Content-Type-Options", "nosniff")
}

/**
 * Drain the ZIP encoder after each source chunk, suspending on downstream backpressure. Avoid a
 * second copy of the release in storage or RAM. Files are usually compressed already. ZIP data
 * descriptors let us write CRCs after each entry, including archives with offsets beyond 4 GiB.
 */
internal suspend fun streamReleaseZip(
    files: List<ReleaseFile>,
    stream: suspend (String, suspend (ByteArray) -> Unit) -> Unit,
    send: suspend (ByteArray) -> Unit,
) {
    val pending = ByteArrayOutputStream(64 * 1024)
    suspend fun drain() {
        if (pending.size() > 0) {
            send(pending.toByteArray())
            pending.reset()
        }
    }
    ZipOutputStream(pending).use { zip ->
        zip.setLevel(Deflater.NO_COMPRESSION)
        for (file in files) {
            zip.putNextEntry(ZipEntry(file.fileName))
            var size = 0L
            stream(file.storagePath) { chunk ->
                size += chunk.size
                zip.write(chunk)
                drain()
            }
            check(size == file.fileSizeBytes) { "Incomplete release file." }
            zip.closeEntry()
            drain()
        }
    }
    drain()
}
