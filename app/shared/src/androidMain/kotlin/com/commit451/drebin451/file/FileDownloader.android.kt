package com.commit451.drebin451.file

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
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
import com.commit451.drebin451.api.Api
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every file, regardless of extension, goes to a destination selected by the user. */
@Composable
internal actual fun rememberFileDownloader(onMessage: (String) -> Unit): FileDownloader {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val message = rememberUpdatedState(onMessage)
    var pending by rememberSerializable { mutableStateOf<ReleaseDownload?>(null) }
    var saving by remember { mutableStateOf<ReleaseDownload?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BINARY_CONTENT_TYPE)) { uri ->
        val download = pending
        pending = null
        if (download != null && uri != null) {
            saving = download
            job = scope.launch {
                try {
                    context.saveDownload(download, uri)
                    message.value("Saved ${download.fileName}")
                } catch (_: Exception) {
                    ensureActive()
                    message.value("Couldn't save ${download.fileName}. Try again.")
                } finally {
                    saving = null
                }
            }
        }
    }
    return remember(scope, picker) {
        object : FileDownloader {
            override val actionLabel = "Save as…"
            override val active: ReleaseDownload? get() = saving ?: pending

            override fun start(download: ReleaseDownload) {
                if (active != null) return
                pending = download
                try {
                    picker.launch(download.fileName)
                } catch (_: Exception) {
                    pending = null
                    message.value("Couldn't open Save as.")
                }
            }

            override fun cancel() {
                job?.cancel()
            }
        }
    }
}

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
