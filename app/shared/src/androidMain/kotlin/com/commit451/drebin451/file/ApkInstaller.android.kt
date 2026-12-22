package com.commit451.drebin451.file

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.model.AppVersion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.security.MessageDigest

internal fun ByteArray.matchesSha256(expected: String): Boolean =
    MessageDigest.getInstance("SHA-256").digest(this).toHexString() == expected

@Serializable
private data class InstallRequest(val version: AppVersion, val expectedSha256: String?)

@Composable
actual fun rememberApkInstaller(): ApkInstaller {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var installState by remember { mutableStateOf(InstallState()) }
    // Android may reclaim the process while Settings is on top. Restore the verification
    // requirement along with the requested version when the permission result arrives.
    var pendingPermission by rememberSerializable { mutableStateOf<InstallRequest?>(null) }

    // Returning from the system "allow from this source" screen: install if the user granted it,
    // otherwise surface why nothing happened.
    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        val request = pendingPermission
        pendingPermission = null
        if (request != null) {
            val version = request.version
            if (context.canInstallApks()) {
                scope.startInstall(context, lifecycle, request) { installState = it }
            } else {
                installState = InstallState(
                    InstallPhase.Error,
                    version.id,
                    "Allow installing apps from Drebin451 to continue.",
                )
            }
        }
    }

    return remember(context, lifecycle, scope) {
        object : ApkInstaller {
            override val supported = true
            override val actionLabel = "Install"
            override val busyLabel = "Installing…"
            override val state: InstallState get() = installState

            override fun install(version: AppVersion, expectedSha256: String?) {
                val request = InstallRequest(version, expectedSha256)
                // Ignore taps while a download/handoff is already running.
                if (installState.phase == InstallPhase.Downloading ||
                    installState.phase == InstallPhase.Installing
                ) {
                    return
                }
                if (context.canInstallApks()) {
                    scope.startInstall(context, lifecycle, request) { installState = it }
                } else {
                    // Send the user to enable "install unknown apps", then retry on return.
                    pendingPermission = request
                    settingsLauncher.launch(unknownSourcesSettingsIntent(context))
                }
            }
        }
    }
}

private fun CoroutineScope.startInstall(
    context: Context,
    lifecycle: Lifecycle,
    request: InstallRequest,
    onState: (InstallState) -> Unit,
) {
    val version = request.version
    onState(InstallState(InstallPhase.Downloading, version.id, expectedSha256 = request.expectedSha256))
    launch {
        val file = try {
            withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "apks").apply { mkdirs() }
                val bytes = Api.downloadVersion(version.appId, version.id)
                val digest = request.expectedSha256
                if (digest != null && !bytes.matchesSha256(digest)) return@withContext null
                // Keep verified bytes separate from manual downloads of the same version.
                val out = File(dir, "${digest ?: version.id}.apk")
                out.writeBytes(bytes)
                out
            }
        } catch (t: Throwable) {
            ensureActive()
            onState(
                InstallState(
                    InstallPhase.Error,
                    version.id,
                    "Download failed. Check your connection and try again.",
                ),
            )
            return@launch
        }
        if (file == null) {
            onState(InstallState(InstallPhase.Error, version.id, "The APK doesn’t match the GitHub release."))
            return@launch
        }
        fun handOff() {
            try {
                onState(InstallState(InstallPhase.Installing, version.id))
                launchInstaller(context, file)
                // The system installer is now in front; reset so the button returns to the idle label.
                onState(InstallState())
            } catch (t: Throwable) {
                onState(InstallState(InstallPhase.Error, version.id, "Couldn't start the installer."))
            }
        }
        // Don't hand off from a stopped Activity after it saved an interrupted download.
        if (request.expectedSha256 != null) lifecycle.withResumed { handOff() } else handOff()
    }
}

/** Hands the downloaded APK to the system package installer via a FileProvider content URI. */
private fun launchInstaller(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, AppVersion.CONTENT_TYPE_APK)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(intent)
}

/**
 * Whether this app may install APKs. On API 26+ it's a per-app grant we can check; below that it's a
 * single global toggle the system itself prompts for during install, so we just proceed.
 */
private fun Context.canInstallApks(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        packageManager.canRequestPackageInstalls()
    } else {
        true
    }

private fun unknownSourcesSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
