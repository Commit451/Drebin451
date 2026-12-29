package com.commit451.drebin451.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.auth.UserManager
import com.commit451.drebin451.file.PickedFile
import com.commit451.drebin451.file.ReleaseUpload
import com.commit451.drebin451.follow.followApp
import com.commit451.drebin451.follow.isFollowing
import com.commit451.drebin451.follow.unfollowApp
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BatchDeleteVersionsRequest
import com.commit451.drebin451.model.PaginatedResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// A confirmed multi-build delete must finish even if the user leaves the detail route. Keeping this
// bounded destructive operation outside viewModelScope prevents Navigation3 from cancelling a
// partially completed batch when it clears the route's ViewModel.
private val confirmedVersionDeletionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

internal fun versionDeletionBatches(versions: List<AppVersion>): List<List<AppVersion>> =
    versions.chunked(BatchDeleteVersionsRequest.MAX_VERSION_IDS)

internal class BuildDeletionOptions(val all: List<AppVersion>) {
    // Adding a file or editing notes must not promote an older release during cleanup.
    val latest = all.maxByOrNull { it.createdAt }
    val allButLatest = all.filterNot { it.id == latest?.id }
}

/** Take a fresh snapshot before confirmation. Never offer to delete an incomplete list. */
internal suspend fun fetchBuildDeletionOptions(
    appId: String,
    fetchPage: suspend (String?) -> PaginatedResponse<AppVersion>,
): BuildDeletionOptions {
    val builds = linkedMapOf<String, AppVersion>()
    val visited = mutableSetOf<String>()
    var token: String? = null
    do {
        val page = fetchPage(token)
        for (version in page.items) {
            check(version.appId == appId && version.id.isNotBlank()) { "Invalid release in project history" }
            builds[version.id] = version
        }
        token = page.nextPageToken
        check(token == null || visited.add(token)) { "Repeated release page token" }
    } while (token != null)
    return BuildDeletionOptions(builds.values.toList())
}

class AppDetailViewModel(initialApp: App) : ViewModel() {
    private val appId = initialApp.id
    private var projectRevision = 0L
    private val completedDeletedVersionIds = MutableStateFlow<Set<String>>(emptySet())
    private val _state = MutableStateFlow(
        AppDetailState(
            app = initialApp,
            deletingVersionIds = versionDeletionCoordinator.inFlightByApp.value[appId].orEmpty(),
        )
    )
    val state: StateFlow<AppDetailState> = _state.asStateFlow()

    init {
        load()
        viewModelScope.launch {
            AppListEvents.changes.collect { change ->
                if (change is AppListEvents.ReleaseChanged && change.release.appId == appId) {
                    // Preserve paging and scroll when returning from Release Detail.
                    _state.update { it.withUpdatedRelease(change.release) }
                }
            }
        }
        _state.update { it.copy(following = isFollowing(appId)) }
        viewModelScope.launch {
            versionDeletionCoordinator.inFlightByApp.collect { inFlightByApp ->
                _state.update {
                    it.copy(deletingVersionIds = inFlightByApp[appId].orEmpty())
                }
            }
        }
        viewModelScope.launch {
            versionDeletionCoordinator.completed.collect { completion ->
                if (completion.appId != appId) return@collect
                completedDeletedVersionIds.update { it + completion.deletedVersionIds }
                _state.update { state ->
                    state.copy(
                        versions = state.versions.filterNot {
                            it.id in completion.deletedVersionIds
                        }
                    )
                }
                viewModelScope.launch { refreshAfterCompletedDeletion() }
            }
        }
    }

    private suspend fun refreshAfterCompletedDeletion() {
        val revision = projectRevision
        val refreshedApp = runCatching { Api.app(appId) }.getOrNull()
        val refreshedVersions = runCatching { Api.appVersions(appId) }.getOrNull()
        if (refreshedApp == null && refreshedVersions == null) return
        _state.update { state ->
            state.copy(
                app = refreshedApp?.takeIf { revision == projectRevision } ?: state.app,
                versions = refreshedVersions?.items
                    ?.filterNot { it.id in completedDeletedVersionIds.value }
                    ?: state.versions,
                nextPageToken = if (refreshedVersions != null) {
                    refreshedVersions.nextPageToken
                } else {
                    state.nextPageToken
                },
            )
        }
    }

    /** Refreshes the parent app row, including shareId changes made on the share screen. */
    fun refreshApp() {
        viewModelScope.launch {
            try {
                val revision = projectRevision
                val app = Api.app(appId)
                if (revision == projectRevision) _state.update { it.copy(app = app) }
            } catch (_: Throwable) {
                // Keep the route-provided app cached. Version loading/deletion surfaces actionable
                // errors; this refresh is best-effort so returning from Share picks up a new URL.
            }
        }
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, loadingMore = false, nextPageToken = null) }
            try {
                val page = Api.appVersions(appId)
                _state.update {
                    it.copy(
                        versions = page.items.filterNot {
                            it.id in completedDeletedVersionIds.value
                        },
                        nextPageToken = page.nextPageToken,
                        loading = false,
                    )
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        loading = false,
                        message = t.message ?: "Failed to load releases"
                    )
                }
            }
        }
    }

    /**
     * User-initiated pull-to-refresh of the version list. Drives [AppDetailState.refreshing] and
     * surfaces failures (a deliberate refresh that didn't work should be visible). Handy while a
     * CI/API upload is in flight — pull to see the new version land.
     */
    fun refresh() {
        refreshApp()
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true, loadingMore = false, nextPageToken = null) }
            try {
                val page = Api.appVersions(appId)
                _state.update {
                    it.copy(
                        versions = page.items.filterNot {
                            it.id in completedDeletedVersionIds.value
                        },
                        nextPageToken = page.nextPageToken,
                        refreshing = false,
                    )
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        refreshing = false,
                        message = t.message ?: "Failed to refresh"
                    )
                }
            }
        }
    }

    fun loadMore() {
        val current = _state.value
        val token = current.nextPageToken ?: return
        if (current.loading || current.refreshing || current.loadingMore) return
        viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            try {
                val page = Api.appVersions(appId = appId, pageToken = token)
                _state.update { state ->
                    state.copy(
                        versions = (
                            state.versions + page.items.filterNot {
                                it.id in completedDeletedVersionIds.value
                            }
                        ).distinctBy { it.id },
                        nextPageToken = page.nextPageToken,
                        loadingMore = false,
                    )
                }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        loadingMore = false,
                        message = t.message ?: "Failed to load more releases"
                    )
                }
            }
        }
    }

    /** A null draft closes the editor without changing the persisted name. */
    internal fun editName(draft: String?) {
        if (!_state.value.canEditProject(UserManager.current()?.uid)) return
        _state.update { it.copy(renameDraft = draft, renameError = null) }
    }

    internal fun saveName() {
        val current = _state.value
        if (!current.canEditProject(UserManager.current()?.uid) || !current.canSaveName) return
        val name = current.renameDraft?.trim() ?: return
        updateProject("Project renamed") { Api.renameProject(appId, name) }
    }

    /** Null means an explicit removal, never a cancelled file picker. */
    internal fun updateIcon(file: PickedFile?) {
        val current = _state.value
        if (!current.canEditProject(UserManager.current()?.uid) || current.renameDraft != null) {
            file?.close()
            return
        }
        updateProject(if (file == null) "Icon removed" else "Icon updated") {
            if (file == null) Api.deleteIcon(appId) else Api.updateIcon(appId, file)
        }
    }

    private fun updateProject(message: String, request: suspend () -> App) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            _state.update { it.copy(updatingProject = true, renameError = null) }
            try {
                val updated = request()
                check(updated.id == appId) { "Unexpected project returned." }
                // Don't let a refresh started before this edit restore an old name or icon.
                projectRevision++
                _state.update {
                    it.copy(app = updated, updatingProject = false, renameDraft = null, message = message)
                }
                AppListEvents.notifyProjectChanged(updated)
            } catch (cancelled: CancellationException) {
                _state.update { it.copy(updatingProject = false) }
                throw cancelled
            } catch (t: Throwable) {
                _state.update {
                    if (it.renameDraft != null) {
                        it.copy(updatingProject = false, renameError = t.message ?: "Couldn't rename the project.")
                    } else {
                        it.copy(updatingProject = false, message = t.message ?: "Couldn't update the icon.")
                    }
                }
            }
        }
    }

    private var uploadJob: Job? = null

    fun cancelUpload() {
        uploadJob?.cancel()
    }

    internal fun upload(upload: ReleaseUpload) {
        val current = _state.value
        if (!current.canEditProject(UserManager.current()?.uid) || current.renameDraft != null) {
            upload.close()
            return
        }
        // Take ownership synchronously, including if this scope is cancelled before the next frame.
        uploadJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            _state.update { it.copy(uploading = true, storageLimitUploadDialogMessage = null) }
            try {
                val version = Api.uploadRelease(upload, target = current.app)
                AppListEvents.notifyChanged()
                val label = releaseTitle(version)
                _state.update { it.copy(uploading = false, message = "Created $label • ${version.fileSummary()}") }
                refreshApp()
                load()
            } catch (cancelled: CancellationException) {
                _state.update { it.copy(uploading = false, message = "Upload cancelled") }
                throw cancelled
            } catch (t: Throwable) {
                val storageLimitMessage = uploadStorageLimitDialogMessage(t)
                _state.update {
                    if (storageLimitMessage != null) {
                        it.copy(
                            uploading = false,
                            message = null,
                            storageLimitUploadDialogMessage = storageLimitMessage,
                        )
                    } else {
                        it.copy(uploading = false, message = t.message ?: "Upload failed")
                    }
                }
            }
        }
    }

    /** Deletes a single version and drops it from the list in place. */
    fun deleteVersion(version: AppVersion) {
        viewModelScope.launch {
            try {
                Api.deleteVersion(version.appId, version.id)
                AppListEvents.notifyChanged()
                val label = releaseTitle(version)
                refreshApp()
                _state.update { s ->
                    s.copy(
                        versions = s.versions.filterNot { it.id == version.id },
                        message = "Deleted $label",
                    )
                }
            } catch (t: Throwable) {
                _state.update { it.copy(message = t.message ?: "Delete failed") }
            }
        }
    }

    internal suspend fun loadBuildDeletionOptions(): BuildDeletionOptions =
        fetchBuildDeletionOptions(appId) { token ->
            Api.appVersions(appId, pageToken = token, pageSize = 50)
        }

    /** Deletes selected builds in bounded server batches and removes every success immediately. */
    fun deleteVersions(versions: Collection<AppVersion>) {
        val candidates = versions
            .asSequence()
            .filter { it.appId == appId }
            .distinctBy { it.id }
            .toList()
        val reservedIds = versionDeletionCoordinator.reserve(
            appId = appId,
            versionIds = candidates.mapTo(mutableSetOf()) { it.id },
        )
        if (reservedIds.isEmpty()) return
        val requested = candidates.filter { it.id in reservedIds }
        _state.update { state ->
            state.copy(deletingVersionIds = state.deletingVersionIds + reservedIds)
        }

        confirmedVersionDeletionScope.launch {
            val deletedIds = mutableSetOf<String>()
            var firstFailure: Throwable? = null
            versionDeletionBatches(requested).forEach { batch ->
                try {
                    val batchIds = batch.mapTo(mutableSetOf()) { it.id }
                    val response = Api.deleteVersions(appId, batchIds)
                    val confirmedDeletedIds = response.deletedVersionIds
                        .filterTo(mutableSetOf()) { it in batchIds }
                    deletedIds += confirmedDeletedIds
                    _state.update { state ->
                        state.copy(
                            versions = state.versions.filterNot { it.id in confirmedDeletedIds },
                        )
                    }
                } catch (t: Throwable) {
                    if (firstFailure == null) firstFailure = t
                }
            }

            val failedCount = requested.size - deletedIds.size
            val deletedLabel = releaseCountLabel(deletedIds.size)
            val failedLabel = releaseCountLabel(failedCount)
            val message = when {
                failedCount == 0 -> "Deleted $deletedLabel"
                deletedIds.isEmpty() -> firstFailure?.message ?: "Couldn't delete $failedLabel"
                else -> "Deleted $deletedLabel; couldn't delete $failedLabel"
            }
            _state.update { state -> state.copy(message = message) }
            versionDeletionCoordinator.complete(
                appId = appId,
                reservedVersionIds = reservedIds,
                deletedVersionIds = deletedIds,
            )
        }
    }

    /** Edits the note attached to a version and updates the local row in place. */
    fun updateVersionNote(version: AppVersion, note: String) {
        viewModelScope.launch {
            try {
                val updated = Api.updateVersionNote(version.appId, version.id, note)
                _state.update { s ->
                    s.withUpdatedRelease(updated).copy(
                        message = if (updated.note.isBlank()) "Note cleared" else "Note updated",
                    )
                }
            } catch (t: Throwable) {
                _state.update { it.copy(message = t.message ?: "Couldn't update note") }
            }
        }
    }

    /** Clears a version note without deleting the version itself. */
    fun deleteVersionNote(version: AppVersion) {
        viewModelScope.launch {
            try {
                Api.deleteVersionNote(version.appId, version.id)
                _state.update { s ->
                    s.copy(
                        versions = s.versions.map { if (it.id == version.id) it.copy(note = "") else it },
                        message = "Note deleted",
                    )
                }
            } catch (t: Throwable) {
                _state.update { it.copy(message = t.message ?: "Couldn't delete note") }
            }
        }
    }

    /** Leaves immediately; the app-scoped coordinator finishes deletion and Home handles failures. */
    fun deleteApp() {
        appDeletionCoordinator.delete(_state.value.app)
        _state.update { it.copy(deleted = true) }
    }

    /**
     * Removes this app from the signed-in user's Shared collection. Reuses [AppDetailState.deleted]
     * to send the screen back, since the app is gone from this user's Shared tab (the owner's copy is
     * untouched).
     */
    fun deleteSharedApp() {
        viewModelScope.launch {
            try {
                Api.deleteSharedApp(appId)
                AppListEvents.notifySharedAppRemoved(appId)
                _state.update { it.copy(deleted = true) }
            } catch (t: Throwable) {
                _state.update { it.copy(message = t.message ?: "Couldn't remove the shared project") }
            }
        }
    }

    /**
     * Follows or unfollows this app — subscribing/unsubscribing this device to its FCM update topic.
     * Only reachable where push is supported (the screen hides the control otherwise).
     */
    fun toggleFollow() {
        if (_state.value.followBusy) return
        viewModelScope.launch {
            val wasFollowing = _state.value.following
            _state.update { it.copy(followBusy = true) }
            try {
                if (wasFollowing) unfollowApp(appId) else followApp(appId)
                _state.update {
                    it.copy(
                        following = !wasFollowing,
                        followBusy = false,
                        message = if (wasFollowing) {
                            "Unfollowed"
                        } else {
                            "Following — you'll be notified of new releases"
                        },
                    )
                }
            } catch (t: Throwable) {
                // Covers both a real subscribe failure and the awaitUnit() timeout (FCM can leave a
                // rejected topic op's Task uncompleted). Either way clear followBusy so the spinner
                // stops, and show a retryable message rather than leaking a raw exception string.
                _state.update {
                    it.copy(
                        followBusy = false,
                        message = "Couldn't update notifications. Try again."
                    )
                }
            }
        }
    }

    fun notify(message: String) {
        _state.update { it.copy(message = message) }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    fun storageLimitUploadDialogShown() {
        _state.update { it.copy(storageLimitUploadDialogMessage = null) }
    }
}
