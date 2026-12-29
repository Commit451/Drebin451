package com.commit451.drebin451.ui

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update

/** Confirmed changes made outside Home. A newly created Home always loads its own snapshot. */
internal object AppListEvents {
    sealed interface Change
    data object Refresh : Change
    data class ReleaseChanged(val release: AppVersion) : Change
    data class SharedAppRemoved(val appId: String) : Change
    data class IconChanged(val appId: String, val imageUrl: String) : Change
    data class ShareLinkChanged(val appId: String, val shareId: String) : Change

    private val _changes = MutableSharedFlow<Change>(extraBufferCapacity = 1)
    val changes = _changes.asSharedFlow()

    suspend fun notifyReleaseChanged(release: AppVersion) = _changes.emit(ReleaseChanged(release))
    suspend fun notifyChanged() = _changes.emit(Refresh)
    suspend fun notifySharedAppRemoved(appId: String) = _changes.emit(SharedAppRemoved(appId))
    suspend fun notifyIconChanged(app: App) = _changes.emit(IconChanged(app.id, app.imageUrl))
    suspend fun notifyShareLinkChanged(app: App) = _changes.emit(ShareLinkChanged(app.id, app.shareId))
}

internal suspend fun observeAppListChanges(
    home: MutableStateFlow<HomeState>,
    refreshLists: () -> Unit,
) {
    AppListEvents.changes.collect { change ->
        // Don't let a slow or failed refresh leave a removed app or a revoked URL tappable.
        home.update { state ->
            when (change) {
                AppListEvents.Refresh, is AppListEvents.ReleaseChanged -> state
                is AppListEvents.SharedAppRemoved -> state.copy(
                    sharedApps = state.sharedApps.filterNot { it.id == change.appId },
                )
                is AppListEvents.IconChanged -> state.copy(
                    apps = state.apps.map { app ->
                        if (app.id == change.appId) app.copy(imageUrl = change.imageUrl) else app
                    },
                )
                is AppListEvents.ShareLinkChanged -> state.copy(
                    apps = state.apps.map { app ->
                        if (app.id == change.appId) app.copy(shareId = change.shareId) else app
                    },
                )
            }
        }
        refreshLists()
    }
}
