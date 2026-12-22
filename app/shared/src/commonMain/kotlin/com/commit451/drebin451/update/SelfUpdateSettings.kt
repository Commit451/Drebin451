package com.commit451.drebin451.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.commit451.drebin451.share.SelfUpdate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface UpdateCheckResult {
    data class Available(val update: SelfUpdate) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object Failed : UpdateCheckResult
}

// Only the Android host supplies these controls. Web keeps its APK download button.
val LocalSelfUpdateSettings = staticCompositionLocalOf<SelfUpdateSettings?> { null }

class SelfUpdateSettings(
    private val scope: CoroutineScope,
    readEnabled: (default: Boolean) -> Boolean,
    private val saveEnabled: (Boolean) -> Unit,
    private val lastNotified: () -> String?,
    private val lookup: suspend () -> UpdateCheckResult,
) {
    var automatic by mutableStateOf(readEnabled(true))
        private set
    var pendingUpdate by mutableStateOf<SelfUpdate?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    private var request: Job? = null

    init {
        if (automatic) startCheck()
    }

    fun setAutomaticChecks(enabled: Boolean) {
        automatic = enabled
        saveEnabled(enabled)
        if (!enabled && !checking) {
            request?.cancel()
            pendingUpdate = null
        }
    }

    fun checkNow() {
        if (checking) return
        checking = true
        message = null
        // A manual tap can take over a startup lookup without issuing a second request.
        if (request?.isActive != true && pendingUpdate == null) startCheck()
    }

    private fun startCheck() {
        request = scope.launch {
            when (val result = lookup()) {
                is UpdateCheckResult.Available -> {
                    if (shouldNotify(result.update)) pendingUpdate = result.update
                }
                UpdateCheckResult.UpToDate -> finish("You’re on the latest version of Drebin451.")
                UpdateCheckResult.Failed -> finish("Couldn't check for updates. Try again later.")
            }
        }
    }

    fun messageShown() {
        message = null
    }

    fun shouldNotify(update: SelfUpdate): Boolean = checking || update.version != lastNotified()

    fun notificationFinished(posted: Boolean) {
        val update = pendingUpdate ?: return
        pendingUpdate = null
        finish(
            if (posted) null
            else "Drebin451 ${update.version} is available. Enable update notifications in Android settings."
        )
    }

    private fun finish(feedback: String?) {
        if (checking) message = feedback
        checking = false
    }
}
