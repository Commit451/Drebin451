package com.commit451.drebin451.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Only a validated GitHub release can produce an update notification. Never an app share. */
data class SelfUpdate(val version: String, val sha256: String, val tag: String = "v$version") {
    val releaseUrl: String get() = "https://github.com/Commit451/Drebin451/releases/tag/$tag"
}

sealed interface UpdateCheckResult {
    data class Available(val update: SelfUpdate) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data object Failed : UpdateCheckResult
}

// Only the Android host supplies these controls. Web keeps its APK download button.
val LocalSelfUpdateSettings = staticCompositionLocalOf<SelfUpdateSettings?> { null }

class SelfUpdateSettings(
    private val scope: CoroutineScope,
    readEnabled: suspend () -> Boolean,
    private val saveEnabled: suspend (Boolean) -> Boolean,
    private val lastNotified: suspend () -> String?,
    private val lookup: suspend () -> UpdateCheckResult,
) {
    var automatic by mutableStateOf(false)
        private set
    var canToggle by mutableStateOf(false)
        private set
    var pendingUpdate by mutableStateOf<SelfUpdate?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    private var request: Job? = null
    private var delivery: Job? = null

    init {
        // Don't issue a request based on a default while DataStore is still reading an opt-out.
        request = scope.launch {
            automatic = readEnabled()
            canToggle = true
            if (automatic || checking) checkForUpdate()
        }
    }

    fun setAutomaticChecks(enabled: Boolean) {
        if (!canToggle || automatic == enabled) return
        canToggle = false
        automatic = enabled
        if (!enabled && !checking) {
            request?.cancel()
            delivery?.cancel()
            pendingUpdate = null
        }
        // Queue the write on the store mutex before a replacement Activity can read the switch.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val saved = withContext(NonCancellable) { saveEnabled(enabled) }
            if (!saved) {
                automatic = !enabled
                message = "Couldn't save update settings. Try again."
            }
            canToggle = true
        }
    }

    fun checkNow() {
        if (checking) return
        checking = true
        message = null
        // A manual tap can take over a startup lookup without issuing a second request.
        if (request?.isActive != true && pendingUpdate == null) {
            request = scope.launch { checkForUpdate() }
        }
    }

    private suspend fun checkForUpdate() {
        when (val result = lookup()) {
            is UpdateCheckResult.Available -> {
                if (shouldNotify(result.update)) pendingUpdate = result.update
            }
            UpdateCheckResult.UpToDate -> finish("You’re on the latest version of Drebin451.")
            UpdateCheckResult.Failed -> finish("Couldn't check for updates. Try again later.")
        }
    }

    fun messageShown() {
        message = null
    }

    internal suspend fun shouldNotify(update: SelfUpdate): Boolean {
        if (checking) return true
        val last = lastNotified()
        // A manual check can join while the history read is suspended.
        return checking || update.version != last
    }

    // Rotation can offer the same result again. Only the current check owns its delivery.
    fun deliver(update: SelfUpdate, post: suspend () -> Boolean) {
        if (pendingUpdate !== update || delivery?.isActive == true) return
        delivery = scope.launch {
            val posted = post()
            if (isActive && pendingUpdate === update) notificationFinished(posted)
        }
    }

    private fun notificationFinished(posted: Boolean) {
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
