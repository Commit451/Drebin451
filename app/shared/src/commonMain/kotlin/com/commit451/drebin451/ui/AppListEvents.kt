package com.commit451.drebin451.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Signals for list membership changes made outside Home's own actions. */
internal object AppListEvents {
    private val _sharedAppAdded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sharedAppAdded = _sharedAppAdded.asSharedFlow()

    fun notifySharedAppAdded() {
        _sharedAppAdded.tryEmit(Unit)
    }
}
