package com.commit451.drebin451.appinfo

import androidx.compose.runtime.staticCompositionLocalOf

data class AppBuildInfo(
    val versionName: String,
    val versionCode: Int,
    val commitHash: String,
) {
    val versionLabel: String
        get() {
            val name = versionName.trim().ifBlank { "unknown" }
            return if (versionCode > 0) "$name ($versionCode)" else name
        }

    val commitHashLabel: String
        get() = commitHash.trim().ifBlank { "unknown" }
}

internal val LocalAppBuildInfo = staticCompositionLocalOf<AppBuildInfo> {
    error("No AppBuildInfo provided")
}
