package com.commit451.drebin451.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.commit451.drebin451.api.Api
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class StorageUsageViewModel : ViewModel() {
    private val _state = MutableStateFlow(StorageUsageState())
    val state: StateFlow<StorageUsageState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val breakdown = Api.storageBreakdown()
                _state.update { it.copy(breakdown = breakdown, loading = false) }
            } catch (t: Throwable) {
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
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            try {
                val breakdown = Api.storageBreakdown()
                _state.update { it.copy(breakdown = breakdown, refreshing = false) }
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        refreshing = false,
                        message = t.message ?: "Failed to refresh storage usage",
                    )
                }
            }
        }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }
}
