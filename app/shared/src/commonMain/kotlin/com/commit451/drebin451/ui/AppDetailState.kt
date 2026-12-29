package com.commit451.drebin451.ui

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion

internal fun App.isOwnedBy(uid: String?): Boolean = !uid.isNullOrBlank() && ownerUserId == uid

data class AppDetailState(
    val app: App,
    val versions: List<AppVersion> = emptyList(),
    val loading: Boolean = true,
    // Drives the pull-to-refresh indicator; distinct from [loading] (the initial full-screen spinner).
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val nextPageToken: String? = null,
    val uploading: Boolean = false,
    val updatingIcon: Boolean = false,
    // Confirmed releases still being deleted; cards stay disabled until each request finishes.
    val deletingVersionIds: Set<String> = emptySet(),
    // Flips true once the whole app has been deleted, signalling the screen to leave.
    val deleted: Boolean = false,
    // Whether this device follows the app (subscribed to its update topic); followBusy gates the toggle.
    val following: Boolean = false,
    val followBusy: Boolean = false,
    val message: String? = null,
    val storageLimitUploadDialogMessage: String? = null,
)

/** A file edit never inserts a new release, moves a row or replaces another project's data. */
internal fun AppDetailState.withUpdatedRelease(release: AppVersion): AppDetailState {
    if (release.appId != app.id) return this
    return copy(versions = versions.map { if (it.id == release.id) release else it })
}
