@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.file

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.api.withTransferAuth
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.await
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.js.Promise

@JsFun("(id, name) => window.drebinPrepareDownload(id, name)")
private external fun prepareDownload(id: JsString, name: JsString): Promise<JsString>

@JsFun("(id, url, token, name, size) => window.drebinDownloadFile(id, url, token, name, size)")
private external fun fetchFile(
    id: JsString,
    url: JsString,
    token: JsString,
    name: JsString,
    size: Double,
): Promise<JsString>

@Composable
internal actual fun rememberFileDownloader(onMessage: (String) -> Unit): FileDownloader {
    val scope = rememberCoroutineScope()
    val message = rememberUpdatedState(onMessage)
    return remember(scope) {
        object : FileDownloader {
            override val actionLabel = "Download"
            override var active by mutableStateOf<ReleaseDownload?>(null)
            private var job: Job? = null

            override fun start(download: ReleaseDownload) {
                if (active != null) return
                active = download
                job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        downloadFile(download)
                    } catch (_: Throwable) {
                        ensureActive()
                        message.value("Couldn't download ${download.fileName}. Try again.")
                    } finally {
                        active = null
                    }
                }
            }

            override fun cancel() {
                job?.cancel()
            }
        }
    }
}

/** The browser streams file bytes directly to disk where supported, never through Wasm. */
private suspend fun downloadFile(download: ReleaseDownload) {
    val id = fileToken()
    val name = download.fileName.toJsString()
    try {
        if (prepareDownload(id, name).await().toString() == "cancel") return
        val status = withTransferAuth<Int>(status = { it }) { token ->
            fetchFile(
                id,
                Api.downloadUrl(download).toJsString(),
                token.toJsString(),
                name,
                download.expectedBytes?.toDouble() ?: -1.0,
            ).await().toString().toInt()
        }
        check(status in 200..299)
    } finally {
        releaseFile(id)
    }
}
