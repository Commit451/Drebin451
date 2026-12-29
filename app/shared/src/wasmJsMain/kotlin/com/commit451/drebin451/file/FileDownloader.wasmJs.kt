@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.file

import com.commit451.drebin451.api.Api
import com.commit451.drebin451.api.withTransferAuth
import com.commit451.drebin451.model.AppVersion
import kotlinx.coroutines.await
import kotlin.js.Promise

@JsFun("(id, url, token, name, size) => window.drebinDownloadFile(id, url, token, name, size)")
private external fun fetchFile(
    id: JsString,
    url: JsString,
    token: JsString,
    name: JsString,
    size: Double,
): Promise<JsString>

/** Only the status crosses into Wasm; the browser downloads the response Blob itself. */
internal suspend fun downloadFile(version: AppVersion) {
    val id = fileToken()
    try {
        val status = withTransferAuth<Int>(status = { it }) { token ->
            fetchFile(
                id,
                Api.versionDownloadUrl(version).toJsString(),
                token.toJsString(),
                version.downloadFileName().toJsString(),
                version.fileSizeBytes.toDouble(),
            ).await().toString().toInt()
        }
        check(status in 200..299)
    } finally {
        releaseFile(id)
    }
}
