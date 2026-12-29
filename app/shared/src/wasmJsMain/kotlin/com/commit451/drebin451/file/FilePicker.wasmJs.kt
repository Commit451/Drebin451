@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.file

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.await
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.js.Promise

@JsFun("() => window.drebinFileToken()")
internal external fun fileToken(): JsString

@JsFun("token => { window.drebinReleaseFile(token); }")
internal external fun releaseFile(token: JsString)

@JsFun("(token, iconsOnly) => window.drebinPickFile(token, iconsOnly)")
private external fun pickFile(token: JsString, iconsOnly: Boolean): Promise<JsString>

@JsFun("(id, url, token, headers) => window.drebinUploadPickedFile(id, url, token, headers)")
private external fun postFile(
    id: JsString,
    url: JsString,
    token: JsString,
    headers: JsString,
): Promise<JsString>

@Serializable
private data class WebFile(val name: String, val size: Long)

@Composable
internal actual fun rememberFilePicker(
    iconsOnly: Boolean,
    onError: (String) -> Unit,
    onResult: (PickedFile) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val result = rememberUpdatedState(onResult)
    return {
        // Open the input synchronously in the click handler. Allocate the token before awaiting:
        // even disposal between selection and Promise resumption must release the browser File.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val token = fileToken()
            var handedOff = false
            try {
                val raw = pickFile(token, iconsOnly).await().toString()
                if (raw.isBlank()) return@launch
                val metadata = Json.decodeFromString<WebFile>(raw)
                result.value(PickedFile(metadata.name, metadata.size, token.toString()) { releaseFile(token) })
                handedOff = true
            } catch (_: Throwable) {
                ensureActive()
                onError("Couldn't open that file. Try choosing it again.")
            } finally {
                if (!handedOff) releaseFile(token)
            }
        }
    }
}

internal actual suspend fun uploadPickedFile(
    picked: PickedFile,
    uploadUrl: String,
    bearerToken: String,
    headers: Map<String, String>,
    maxBytes: Long,
): PlatformUploadResponse {
    require(picked.sizeBytes in 1L..maxBytes) { "Invalid file size." }
    val response = postFile(
        picked.sourceId.toJsString(),
        uploadUrl.toJsString(),
        bearerToken.toJsString(),
        Json.encodeToString(headers).toJsString(),
    )
    return Json.decodeFromString(response.await().toString())
}
