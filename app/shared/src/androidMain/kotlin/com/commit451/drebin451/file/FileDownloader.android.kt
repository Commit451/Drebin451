package com.commit451.drebin451.file

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.commit451.drebin451.api.Api
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberFileDownloader(onMessage: (String) -> Unit): FileDownloader {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val message = rememberUpdatedState(onMessage)
    var pendingSave by rememberSerializable { mutableStateOf<ReleaseDownload?>(null) }
    var pendingInstall by rememberSerializable { mutableStateOf<ReleaseDownload?>(null) }
    var transferring by remember { mutableStateOf<ReleaseDownload?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun transfer(download: ReleaseDownload, failureMessage: String, action: suspend () -> Unit) {
        transferring = download
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                action()
            } catch (_: Exception) {
                ensureActive()
                message.value(failureMessage)
            } finally {
                transferring = null
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BINARY_CONTENT_TYPE)) { uri ->
        val download = pendingSave
        pendingSave = null
        if (download != null && uri != null) {
            transfer(download, "Couldn't save ${download.fileName}. Try again.") {
                context.saveDownload(download, uri)
                message.value("Saved ${download.fileName}")
            }
        }
    }

    fun install(download: ReleaseDownload) {
        transfer(download, "Couldn't install ${download.fileName}. Try again.") {
            withContext(Dispatchers.IO) {
                Api.download(download) { channel -> context.installApk(download, channel, lifecycle) }
            }
        }
    }

    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val download = pendingInstall
        pendingInstall = null
        if (download != null && download.isApk) {
            if (context.canInstallApks()) {
                install(download)
            } else {
                message.value("Allow installs from Drebin451 to install this APK.")
            }
        }
    }

    return remember(scope, picker, settings, lifecycle) {
        object : FileDownloader {
            override val actionLabel = "Save as…"
            override val active: ReleaseDownload? get() = transferring ?: pendingSave ?: pendingInstall

            override fun start(download: ReleaseDownload) {
                if (active != null) return
                pendingSave = download
                try {
                    picker.launch(download.fileName)
                } catch (_: Exception) {
                    pendingSave = null
                    message.value("Couldn't open Save as.")
                }
            }

            override fun installAction(download: ReleaseDownload): (() -> Unit)? {
                if (!download.isApk) return null
                return { requestInstall(download) }
            }

            private fun requestInstall(download: ReleaseDownload) {
                if (active != null) return
                if (context.canInstallApks()) return install(download)
                pendingInstall = download
                try {
                    val uri = Uri.fromParts("package", context.packageName, null)
                    settings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri))
                } catch (_: Exception) {
                    pendingInstall = null
                    message.value("Couldn't open install settings.")
                }
            }

            override fun cancel() {
                pendingInstall = null
                pendingSave = null
                job?.cancel()
            }
        }
    }
}

private fun Context.canInstallApks(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()

private suspend fun Context.saveDownload(download: ReleaseDownload, uri: Uri) = withContext(Dispatchers.IO) {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    try {
        Api.download(download) { channel ->
            val output = checkNotNull(contentResolver.openOutputStream(uri))
            output.buffered().use { channel.copyDownloadTo(it, download.expectedBytes) }
        }
    } catch (failure: Throwable) {
        // CreateDocument returned a new destination. Don't leave a partial file behind.
        try {
            if (DocumentsContract.isDocumentUri(this@saveDownload, uri)) {
                DocumentsContract.deleteDocument(contentResolver, uri)
            }
        } catch (_: Exception) {
            // Some providers don't support deletion. Report the original download error.
        }
        throw failure
    }
}
