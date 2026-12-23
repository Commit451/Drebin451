package com.commit451.drebin451.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.auth.UserManager
import com.commit451.drebin451.model.StorageBreakdown
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class StorageUsageViewModel internal constructor(
    private val fetchBreakdown: suspend () -> StorageBreakdown,
) : ViewModel() {
    constructor() : this(Api::storageBreakdown)

    private val _state = MutableStateFlow(StorageUsageState())
    val state: StateFlow<StorageUsageState> = _state.asStateFlow()
    private var refreshGeneration = 0L
    private val refreshObserver = StorageUsageRefreshObserver(
        refresh = ::silentRefresh,
        currentUserId = { UserManager.current()?.uid },
    )

    init {
        load()
        viewModelScope.launch { refreshObserver.observeAppListChanges(AppListEvents.changes) }
        viewModelScope.launch {
            refreshObserver.observeVersionDeletions(versionDeletionCoordinator.completed)
        }
        viewModelScope.launch { refreshObserver.observeAppDeletions() }
    }

    fun load() {
        val generation = ++refreshGeneration
        viewModelScope.launch {
            _state.update { it.copy(loading = true, refreshing = false) }
            try {
                val breakdown = fetchBreakdown()
                if (generation != refreshGeneration) return@launch
                _state.update { it.copy(breakdown = breakdown, loading = false) }
            } catch (t: Throwable) {
                if (generation != refreshGeneration) return@launch
                _state.update {
                    it.copy(
                        loading = false,
                        message = t.message ?: "Failed to load storage usage",
                    )
                }
            }
        }
    }

    /** User-initiated refresh (toolbar button or pull-to-refresh); surfaces failures. */
    fun refresh() {
        val generation = ++refreshGeneration
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            try {
                val breakdown = fetchBreakdown()
                if (generation != refreshGeneration) return@launch
                _state.update { it.copy(breakdown = breakdown, refreshing = false) }
            } catch (t: Throwable) {
                if (generation != refreshGeneration) return@launch
                _state.update {
                    it.copy(
                        refreshing = false,
                        message = t.message ?: "Failed to refresh storage usage",
                    )
                }
            }
        }
    }

    /**
     * Background refresh after uploads or deletions (including detached batches that finish after
     * the user returns from App Detail). Keeps the last good breakdown and stays quiet on failure.
     */
    private fun silentRefresh() {
        val generation = ++refreshGeneration
        viewModelScope.launch {
            try {
                val breakdown = fetchBreakdown()
                if (generation != refreshGeneration) return@launch
                _state.update {
                    it.copy(breakdown = breakdown, loading = false, refreshing = false)
                }
            } catch (_: Throwable) {
                if (generation != refreshGeneration) return@launch
                _state.update { it.copy(loading = false, refreshing = false) }
            }
        }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }
}

/**
 * Refreshes the storage breakdown when Home's existing change and deletion notifications report
 * that uploads or version rows changed. Kept separate from the ViewModel so event wiring can be
 * tested without a Main dispatcher.
 */
internal class StorageUsageRefreshObserver(
    private val refresh: () -> Unit,
    private val appDeletionState: StateFlow<AppDeletions> = appDeletionCoordinator.state,
    private val currentUserId: () -> String? = { UserManager.current()?.uid },
) {
    private val handledAppDeletionRevisions = appDeletionState.value.entries.values
        .filterNot { it.pending }
        .mapTo(mutableSetOf()) { it.revision }

    suspend fun observeAppListChanges(changes: Flow<AppListEvents.Change>) {
        changes.collect { refresh() }
    }

    suspend fun observeVersionDeletions(completed: Flow<VersionDeletionCompletion>) {
        completed.collect { refresh() }
    }

    suspend fun observeAppDeletions() {
        appDeletionState.collect(::apply)
    }

    private fun apply(deletions: AppDeletions) {
        val userId = currentUserId()
        val relevant = deletions.entries.values.filter { it.app.ownerUserId == userId }
        val newlyCompleted = relevant.filter { deletion ->
            !deletion.pending && handledAppDeletionRevisions.add(deletion.revision)
        }
        if (newlyCompleted.any { it.failureMessage == null }) refresh()
    }
}
