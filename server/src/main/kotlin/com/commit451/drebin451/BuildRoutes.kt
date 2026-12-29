package com.commit451.drebin451

import com.commit451.drebin451.firebase.BuildNotFound
import com.commit451.drebin451.firebase.Firebasis
import com.commit451.drebin451.firebase.Messenger
import com.commit451.drebin451.firebase.ProjectForbidden
import com.commit451.drebin451.firebase.ProjectIcon
import com.commit451.drebin451.firebase.ProjectNotFound
import com.commit451.drebin451.firebase.Publication
import com.commit451.drebin451.firebase.StorageQuotaExceededException
import com.commit451.drebin451.firebase.acceptsLauncherIcon
import com.commit451.drebin451.firebase.requireUploader
import com.commit451.drebin451.model.isApk
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/** Firestore can wrap a transaction rejection in an SDK exception. */
internal tailrec fun Throwable.publicationRejection(): Throwable? = when (this) {
    is BuildNotFound, is ProjectNotFound, is ProjectForbidden, is StorageQuotaExceededException -> this
    else -> cause?.publicationRejection()
}

internal fun notifyFollowers(publication: Publication) {
    val (app, version) = publication
    Messenger.sendNewVersion(
        appId = app.id,
        versionId = version.id,
        title = app.label.ifBlank { app.applicationId },
        body = newVersionPushBody(version.versionName, version.versionCode, version.note, version.isApk),
        deepLink = newVersionPushDeepLink(app.shareId, version.id),
    )
}

internal fun Route.buildUploadRoute(publicBaseUrl: String, notify: (Publication) -> Unit) {
    post("/v1/apps") {
        val user = Firebasis.refreshPlanIfStale(requireUploader() ?: return@post)
        val file = Files.createTempFile("drebin451-upload-", ".build").toFile()
        try {
            val request = call.receiveBuild(file, user)
            val result = request.publish(file, publicBaseUrl)
            notify(result)
            call.response.header(UPLOAD_POLICY, request.policy.acknowledgement)
            call.respond(result.version)
        } finally {
            if (!file.delete()) file.deleteOnExit()
        }
    }
}

private suspend fun BuildRequest.publish(file: File, publicBaseUrl: String): Publication {
    var icon: ProjectIcon? = null
    var publishing = false
    val result = try {
        Firebasis.uploadFile(version.storagePath, file, version.contentType)
        if (launcherIcon != null && Firebasis.getApp(version.appId).acceptsLauncherIcon()) {
            icon = newProjectIcon(publicBaseUrl, version.appId, version.ownerUserId)
            Firebasis.uploadBytes(icon.path, launcherIcon.bytes, launcherIcon.contentType)
        }
        // Don't let a caller disconnect between committing the new row and learning the outcome.
        withContext(NonCancellable) {
            publishing = true
            Firebasis.publishVersion(version, label, icon, policy, requireExisting)
        }
    } catch (t: Throwable) {
        // On ambiguous commit failures let reconciliation inspect the rows. Never delete a
        // potentially published object, and never remove any old files on an unsuccessful upload.
        if (!publishing || t.publicationRejection() != null) withContext(NonCancellable) {
            Firebasis.deleteBlob(version.storagePath)
            icon?.let { Firebasis.deleteBlob(it.path) }
        }
        throw t
    }
    withContext(NonCancellable) {
        if (icon != null && result.app.iconStoragePath != icon.path) Firebasis.deleteBlob(icon.path)
        result.retired.forEach { Firebasis.deleteBlob(it.storagePath) }
    }
    return result
}
