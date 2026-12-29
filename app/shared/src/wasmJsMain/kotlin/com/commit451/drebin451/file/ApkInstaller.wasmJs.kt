package com.commit451.drebin451.file

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.commit451.drebin451.model.AppVersion
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Browser builds always download the file, including APKs. */
@Composable
actual fun rememberApkInstaller(): ApkInstaller {
    val scope = rememberCoroutineScope()
    var downloadState by remember { mutableStateOf(InstallState()) }

    return remember(scope) {
        object : ApkInstaller {
            override val supported = true
            override fun actionLabel(version: AppVersion) = "Download"
            override fun busyLabel(version: AppVersion) = "Downloading…"
            override val state: InstallState get() = downloadState

            override fun install(version: AppVersion, expectedSha256: String?) {
                if (expectedSha256 != null) return // Verified self-installs are Android only.
                if (downloadState.phase == InstallPhase.Downloading ||
                    downloadState.phase == InstallPhase.Installing
                ) {
                    return
                }
                downloadState = InstallState(InstallPhase.Downloading, version.id)
                scope.launch {
                    try {
                        downloadFile(version)
                        downloadState = InstallState()
                    } catch (_: Throwable) {
                        ensureActive()
                        downloadState = InstallState(
                            InstallPhase.Error,
                            version.id,
                            "Download failed. Check your connection and try again.",
                        )
                    }
                }
            }
        }
    }
}
