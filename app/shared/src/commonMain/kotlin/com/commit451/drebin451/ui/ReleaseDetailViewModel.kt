package com.commit451.drebin451.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.auth.UserManager
import com.commit451.drebin451.file.ReleaseUpload
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.ReleaseFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class ReleaseDetailState(
    val app: App,
    val release: AppVersion,
    val uploading: Boolean = false,
    val removing: Boolean = false,
    val message: String? = null,
    val storageProblem: String? = null,
) {
    val editing get() = uploading || removing

    fun canManage(uid: String?) = app.isOwnedBy(uid) && release.appId == app.id && !editing
}

internal class ReleaseDetailViewModel(app: App, release: AppVersion) : ViewModel() {
    private val _state = MutableStateFlow(ReleaseDetailState(app, release))
    val state = _state.asStateFlow()
    private var edit: Job? = null
    private var revision = 0L

    init {
        viewModelScope.launch {
            // An edit can complete while the initial route data is being refreshed.
            val before = revision
            val latest = runCatching { Api.appVersion(app.id, release.id) }.getOrNull()
            if (before == revision && latest != null && latest.id == release.id && latest.appId == app.id) {
                _state.update { it.copy(release = latest) }
            }
        }
        // A direct release link can put the project editor above this screen in the back stack.
        viewModelScope.launch {
            AppListEvents.changes.collect { change ->
                if (change is AppListEvents.ProjectChanged && change.project.id == app.id) {
                    revision++
                    _state.update { it.copy(app = change.project) }
                }
            }
        }
        refreshApp()
    }

    private fun refreshApp() {
        viewModelScope.launch {
            val before = revision
            val updated = runCatching { Api.app(_state.value.app.id) }.getOrNull() ?: return@launch
            if (before == revision) _state.update { it.copy(app = updated) }
        }
    }

    fun addFiles(upload: ReleaseUpload) {
        val current = _state.value
        if (!current.canManage(UserManager.current()?.uid)) {
            upload.close()
            return
        }
        changeFiles(uploading = true, message = "Added ${fileCountLabel(upload.files.size)}") {
            Api.uploadRelease(upload, target = current.app, addTo = current.release)
        }
    }

    fun removeFile(file: ReleaseFile) {
        val current = _state.value
        if (!current.canManage(UserManager.current()?.uid) || current.release.files.size <= 1 ||
            file !in current.release.files
        ) return
        changeFiles(uploading = false, message = "Removed ${file.fileName}") {
            Api.deleteReleaseFile(current.release, file)
        }
    }

    private fun changeFiles(uploading: Boolean, message: String, request: suspend () -> AppVersion) {
        // Take ownership of picked files synchronously, even if the route is about to disappear.
        edit = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            _state.update { it.copy(uploading = uploading, removing = !uploading, storageProblem = null) }
            try {
                val updated = request()
                revision++
                _state.update { it.copy(release = updated, message = message) }
                AppListEvents.notifyReleaseChanged(updated)
                if (uploading) refreshApp() // The server may have found a project icon.
            } catch (cancelled: CancellationException) {
                if (uploading) notify("Upload cancelled")
                throw cancelled
            } catch (t: Throwable) {
                val storage = uploadStorageLimitDialogMessage(t)
                _state.update {
                    it.copy(
                        storageProblem = storage,
                        message = if (storage == null) t.message ?: "Couldn't change the release files." else null,
                    )
                }
            } finally {
                _state.update { it.copy(uploading = false, removing = false) }
            }
        }
    }

    fun cancelUpload() {
        if (_state.value.uploading) edit?.cancel()
    }

    fun notify(message: String?) = _state.update { it.copy(message = message) }
    fun dismissStorageProblem() = _state.update { it.copy(storageProblem = null) }
}
