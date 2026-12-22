@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.storagewarning

private const val STORAGE_LIMIT_WARNING_DISMISSED_LOCAL_STORAGE_KEY =
    "drebin451.storageLimitWarning.dismissed"

internal actual suspend fun isStorageLimitWarningDismissed(): Boolean =
    readStorageLimitWarningDismissed(STORAGE_LIMIT_WARNING_DISMISSED_LOCAL_STORAGE_KEY)

internal actual suspend fun dismissStorageLimitWarning() {
    writeStorageLimitWarningDismissed(
        STORAGE_LIMIT_WARNING_DISMISSED_LOCAL_STORAGE_KEY,
        dismissed = true
    )
}

@JsFun("(key) => window.localStorage.getItem(key) === 'true'")
private external fun jsReadStorageLimitWarningDismissed(key: String): Boolean

@JsFun("(key, value) => { window.localStorage.setItem(key, value); }")
private external fun jsWriteStorageLimitWarningDismissed(key: String, value: String)

private fun readStorageLimitWarningDismissed(key: String): Boolean =
    runCatching { jsReadStorageLimitWarningDismissed(key) }.getOrDefault(false)

private fun writeStorageLimitWarningDismissed(key: String, dismissed: Boolean) {
    runCatching { jsWriteStorageLimitWarningDismissed(key, dismissed.toString()) }
}
