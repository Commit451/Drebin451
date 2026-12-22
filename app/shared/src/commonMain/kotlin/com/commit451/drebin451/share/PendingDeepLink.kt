package com.commit451.drebin451.share

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds a deep link captured at app launch (from an App Links, custom-scheme, or FCM tap intent)
 * until the app is ready to navigate to it — consumed once at the nav host, after splash/login
 * resolve. A [StateFlow] so a link that arrives while the app is already running (onNewIntent) also
 * triggers navigation. Mirrors the in-memory holder style of [com.commit451.drebin451.auth.UserManager].
 */
object PendingDeepLink {
    private val _target = MutableStateFlow<DeepLinkTarget?>(null)
    val target: StateFlow<DeepLinkTarget?> = _target.asStateFlow()

    private var isValid: (() -> Boolean)? = null
    private var onConsumed: (() -> Unit)? = null

    // Main thread only. A newer explicit intent also retires a persisted install handoff.
    fun set(
        target: DeepLinkTarget?,
        isValid: (() -> Boolean)? = null,
        onConsumed: (() -> Unit)? = null,
    ) {
        this.onConsumed?.invoke()
        this.isValid = isValid
        this.onConsumed = onConsumed
        _target.value = target
    }

    /** Sign-in or a retry can outlast an install handoff even without a process restart. */
    internal fun targetForResolution(): DeepLinkTarget? {
        if (isValid?.invoke() == false) set(null)
        return target.value
    }
}
