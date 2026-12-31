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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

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
        body = newVersionPushBody(version.versionName, version.note, organizationShared = app.organizationIds.isNotEmpty()),
        // Following is a device preference, not an access grant. Never put a permanent
        // invitation in a topic that former organization members may still receive.
        deepLink = ShareLinks.releaseUrl(Firebasis.followTarget(app), version.id),
    )
}

private val iconLog = LoggerFactory.getLogger("Drebin451.upload")

/** Only the extra launcher artwork is optional. Never retry the release transaction. */
internal suspend fun stageLauncherIcon(
    prepare: suspend () -> ProjectIcon?,
    store: suspend (String) -> Unit,
    discard: suspend (String) -> Boolean = Firebasis::deleteBlob,
): ProjectIcon? {
    var pending: ProjectIcon? = null
    try {
        val icon = prepare() ?: return null
        pending = icon
        store(icon.path)
        return icon
    } catch (failure: Exception) {
        // An interrupted PUT may have created an object. This unique path has not been
        // passed to publishVersion, so only this candidate is safe to discard here.
        pending?.let { icon ->
            withContext(NonCancellable) {
                // Orphan reconciliation can retry if the storage service is still down.
                val removed = try { discard(icon.path) } catch (_: Exception) { false }
                if (!removed) iconLog.warn("Automatic icon cleanup deferred to reconciliation")
            }
        }
        if (failure is CancellationException) throw failure
        currentCoroutineContext().ensureActive()
        iconLog.warn(
            "Skipping automatic launcher icon ({}); continuing release", failure.javaClass.simpleName,
        )
        return null
    }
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
            val icon = request.launcherIcon?.let { image ->
                stageLauncherIcon(
                    prepare = {
                        if (Firebasis.getApp(release.appId).acceptsLauncherIcon()) {
                            newProjectIcon(publicBaseUrl, release.appId, user.uid)
                        } else null
                    },
                    store = { path -> Firebasis.uploadBytes(path, image.bytes, image.contentType) },
                )
            }
            if (icon != null) staged += icon.path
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
