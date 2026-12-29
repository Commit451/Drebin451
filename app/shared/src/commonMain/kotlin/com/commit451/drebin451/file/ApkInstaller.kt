package com.commit451.drebin451.file

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import com.commit451.drebin451.model.AppVersion

/** One version action at a time. Only Android APKs use the installer; all other builds download. */
@Stable
interface ApkInstaller {
    val supported: Boolean
    fun actionLabel(version: AppVersion): String
    fun busyLabel(version: AppVersion): String
    val state: InstallState

    /** A non-null digest is reserved for verified Android self-updates. */
    fun install(version: AppVersion, expectedSha256: String? = null)
}

@Composable
expect fun rememberApkInstaller(): ApkInstaller
