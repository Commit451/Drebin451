package com.commit451.drebin451.push

import android.graphics.Bitmap
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.api.HttpException
import com.commit451.drebin451.follow.isFollowing
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.share.DeepLink
import com.commit451.drebin451.share.ShareLinks
import com.commit451.drebin451.share.ShareTarget
import com.commit451.drebin451.ui.displayName
import com.commit451.drebin451.ui.fileSummary
import com.commit451.drebin451.ui.releaseTitle
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.auth.auth
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

data class ReleaseNotification(
    val title: String,
    val summary: String,
    val note: String = "",
    val icon: Bitmap? = null,
) {
    companion object {
        val Generic = ReleaseNotification("Drebin451", "A new release is available")
    }
}

/** A topic is a wake-up signal, not proof of access. Never open an invitation in the background. */
class ReleasePush private constructor(val appId: String, private val target: ShareTarget.Release) {
    val link = ShareLinks.releaseUrl(target.shareId, target.versionId)

    companion object {
        fun parse(appId: String?, link: String?): ReleasePush? {
            if (appId.isNullOrBlank()) return null
            val target = DeepLink.parse(link) as? ShareTarget.Release ?: return null
            if (!ShareLinks.isFollowTarget(target.shareId)) return null
            return ReleasePush(appId, target)
        }
    }

    // A cold start for FCM restores Firebase and the local follow store, not the UI's UserManager.
    fun followerId(): String? = if (isFollowing(appId)) Firebase.auth.currentUser?.uid else null

    /** Null suppresses stale/denied pushes. Only a temporary lookup failure gets generic copy. */
    suspend fun notification(
        viewerId: String,
        currentFollower: () -> String? = ::followerId,
        getApp: suspend (String) -> App = Api::app,
        loadIcon: suspend (App) -> Bitmap? = { null },
        getVersion: suspend (String, String) -> AppVersion = Api::appVersion,
    ): ReleaseNotification? {
        if (currentFollower() != viewerId) return null
        val details = try {
            withTimeoutOrNull(10_000) {
                // Both GETs enforce current access. A delayed push must not use latestVersionName.
                val project = async { getApp(appId) }
                val version = getVersion(appId, target.versionId)
                project.await() to version
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: HttpException) {
            when (failure.statusCode) {
                HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden, HttpStatusCode.NotFound -> return null
                else -> null
            }
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        if (currentFollower() != viewerId) return null
        val (app, version) = details ?: return ReleaseNotification.Generic
        if (app.id != appId || version.appId != appId || version.id != target.versionId ||
            version.projectId != app.projectId
        ) return null
        // Only use artwork from the authorized project, never a URL from the topic.
        val icon = try {
            loadIcon(app)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null // A graphics failure shouldn't cost the release notification.
        }
        currentCoroutineContext().ensureActive()
        if (currentFollower() != viewerId) return null
        return ReleaseNotification(
            title = app.displayName,
            summary = "${releaseTitle(version)} • ${version.fileSummary()}",
            note = version.note.trim(),
            icon = icon,
        )
    }
}
