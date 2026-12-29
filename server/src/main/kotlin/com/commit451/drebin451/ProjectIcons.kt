package com.commit451.drebin451

import com.commit451.drebin451.firebase.Firebasis
import com.commit451.drebin451.firebase.ProjectForbidden
import com.commit451.drebin451.firebase.ProjectIcon
import com.commit451.drebin451.firebase.ProjectNotFound
import com.commit451.drebin451.firebase.projectIconPath
import com.commit451.drebin451.firebase.requireUser
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.BuildFiles
import io.ktor.http.HttpHeaders
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.delete
import io.ktor.server.routing.post
import io.ktor.utils.io.readBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream

private const val MAX_DIMENSION = 2048
private const val STORED_DIMENSION = 512

/** Decode a bounded raster, never serving arbitrary owner-supplied bytes on the public API origin. */
internal fun normalizedIcon(bytes: ByteArray): ByteArray {
    require(bytes.size in 1..BuildFiles.MAX_ICON_BYTES) { "Use a PNG or JPEG up to 2 MiB." }
    val image = try {
        MemoryCacheImageInputStream(bytes.inputStream()).use { input ->
            val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull()
                ?: throw IllegalArgumentException("Choose a valid PNG or JPEG.")
            try {
                require(reader.formatName.lowercase() in setOf("png", "jpeg")) { "Choose a PNG or JPEG." }
                reader.setInput(input, true, true)
                require(reader.getWidth(0) in 1..MAX_DIMENSION && reader.getHeight(0) in 1..MAX_DIMENSION) {
                    "Choose an icon no larger than 2048 × 2048 pixels."
                }
                reader.read(0)
            } finally {
                reader.dispose()
            }
        }
    } catch (e: IOException) {
        throw IllegalArgumentException("Choose a valid PNG or JPEG.", e)
    }
    val scale = maxOf(STORED_DIMENSION, image.width, image.height)
    val icon = BufferedImage(
        (image.width * STORED_DIMENSION / scale).coerceAtLeast(1),
        (image.height * STORED_DIMENSION / scale).coerceAtLeast(1),
        BufferedImage.TYPE_INT_ARGB,
    )
    val graphics = icon.createGraphics()
    try {
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        graphics.drawImage(image, 0, 0, icon.width, icon.height, null)
    } finally {
        graphics.dispose()
    }
    val output = ByteArrayOutputStream()
    MemoryCacheImageOutputStream(output).use { check(ImageIO.write(icon, "png", it)) }
    return output.toByteArray()
}

internal fun newProjectIcon(baseUrl: String, appId: String, uid: String): ProjectIcon {
    val key = UUID.randomUUID().toString()
    return ProjectIcon(appIconUrl(baseUrl, "v1", appId, key), projectIconPath(uid, key))
}

private suspend fun RoutingContext.ownedProject(): App? {
    val auth = requireUser() ?: return null
    val app = Firebasis.getApp(requireNotNull(call.parameters["id"])) ?: throw ProjectNotFound()
    if (auth.uid != app.ownerUserId) throw ProjectForbidden()
    return app
}

internal fun Route.projectIconRoutes(publicBaseUrl: String) {
    post("/v1/apps/{id}/icon") {
        val app = ownedProject() ?: return@post
        val length = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        require(length == null || length in 1..BuildFiles.MAX_ICON_BYTES) { "Use a PNG or JPEG up to 2 MiB." }
        val bytes = call.receiveChannel().readBuffer(BuildFiles.MAX_ICON_BYTES + 1).readByteArray()
        require(length == null || length == bytes.size.toLong()) { "Incomplete icon upload." }
        val image = withContext(Dispatchers.IO) { normalizedIcon(bytes) }
        val icon = newProjectIcon(publicBaseUrl, app.id, app.ownerUserId)
        val updated = withContext(NonCancellable) {
            Firebasis.uploadBytes(icon.path, image, "image/png")
            try {
                Firebasis.changeIcon(app.id, app.ownerUserId, icon)
            } catch (t: Throwable) {
                // A lost commit response is ambiguous. Never delete a possibly live image.
                if (t.publicationRejection() != null) Firebasis.deleteBlob(icon.path)
                throw t
            }
        }
        call.respond(updated)
    }
    delete("/v1/apps/{id}/icon") {
        val app = ownedProject() ?: return@delete
        call.respond(withContext(NonCancellable) { Firebasis.changeIcon(app.id, app.ownerUserId, null) })
    }
}
