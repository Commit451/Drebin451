package com.commit451.drebin451

import com.commit451.drebin451.firebase.BuildNotFound
import com.commit451.drebin451.firebase.Firebasis
import com.commit451.drebin451.firebase.InvalidRelease
import com.commit451.drebin451.firebase.Messenger
import com.commit451.drebin451.firebase.ProjectForbidden
import com.commit451.drebin451.firebase.ProjectIcon
import com.commit451.drebin451.firebase.ProjectNotFound
import com.commit451.drebin451.firebase.Publication
import com.commit451.drebin451.firebase.StorageQuotaExceededException
import com.commit451.drebin451.firebase.UploadPolicy
import com.commit451.drebin451.firebase.acceptsLauncherIcon
import com.commit451.drebin451.firebase.requireUploader
import com.commit451.drebin451.share.ShareLinks
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Firestore can wrap a transaction rejection in an SDK exception. */
internal tailrec fun Throwable.publicationRejection(): Throwable? = when (this) {
    is InvalidRelease, is BuildNotFound, is ProjectNotFound, is ProjectForbidden, is StorageQuotaExceededException -> this
    else -> cause?.publicationRejection()
}

internal fun notifyFollowers(publication: Publication) {
    val (app, version) = publication
    Messenger.sendNewVersion(
        appId = app.id,
        title = app.label.ifBlank { app.projectId },
        body = newVersionPushBody(version.versionName, version.note),
        deepLink = ShareLinks.releaseUrl(app.shareId, version.id),
    )
}

internal fun Route.buildUploadRoute(publicBaseUrl: String, notify: (Publication) -> Unit) {
    post("/v1/releases") {
        val user = Firebasis.refreshPlanIfStale(requireUploader() ?: return@post)
        val staged = mutableListOf<String>()
        var committing = false
        val request: BuildRequest
        val result: Publication
        try {
            request = call.receiveRelease(user) { file, temp ->
                staged += file.storagePath
                Firebasis.uploadFile(file.storagePath, temp, "application/octet-stream")
            }
            val release = request.version
            var icon: ProjectIcon? = null
            if (request.launcherIcon != null && Firebasis.getApp(release.appId).acceptsLauncherIcon()) {
                icon = newProjectIcon(publicBaseUrl, release.appId, user.uid)
                staged += icon.path
                Firebasis.uploadBytes(icon.path, request.launcherIcon.bytes, request.launcherIcon.contentType)
            }
            result = withContext(NonCancellable) {
                committing = true
                val published = Firebasis.publishVersion(release, request.label, icon, request.policy, request.requireExisting)
                // Retire only objects from the committed snapshot, never a concurrent publisher's data.
                if (icon != null && published.app.iconStoragePath != icon.path) Firebasis.deleteBlob(icon.path)
                published.retiredFiles.forEach { Firebasis.deleteBlob(it.storagePath) }
                published
            }
        } catch (t: Throwable) {
            // An ambiguous commit must be reconciled, never blindly rolled back in object storage.
            if (!committing || t.publicationRejection() != null) withContext(NonCancellable) {
                staged.forEach { Firebasis.deleteBlob(it) }
            }
            throw t
        }
        if (request.policy !is UploadPolicy.Edit) notify(result)
        call.response.header(UPLOAD_POLICY, request.policy.acknowledgement)
        call.respond(result.version)
    }
}
