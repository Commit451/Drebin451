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

@JsFun("(token, iconsOnly) => window.drebinPickFiles(token, iconsOnly)")
private external fun pickFiles(token: JsString, iconsOnly: Boolean): Promise<JsString>

@JsFun("token => { window.drebinClaimFiles(token); }")
private external fun claimFiles(token: JsString)

@JsFun("(id, url, token, files, fields) => window.drebinUploadFiles(id, url, token, files, fields)")
private external fun postFiles(
    id: JsString,
    url: JsString,
    token: JsString,
    files: JsString,
    fields: JsString,
): Promise<JsString>

@Serializable
private data class WebFile(val id: String, val name: String, val size: Long)

@Composable
internal actual fun rememberFilePicker(
    iconsOnly: Boolean,
    onError: (String) -> Unit,
    onResult: (List<PickedFile>) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val result = rememberUpdatedState(onResult)
    return {
        // Open the input synchronously in the click handler. Allocate the token before awaiting:
        // even disposal between selection and Promise resumption must release the browser File.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val token = fileToken()
            try {
                val raw = pickFiles(token, iconsOnly).await().toString()
                if (raw.isBlank()) return@launch
                val metadata = Json.decodeFromString<List<WebFile>>(raw)
                val files = metadata.map { file ->
                    PickedFile(file.name, file.size, file.id) { releaseFile(file.id.toJsString()) }
                }
                result.value(files)
                claimFiles(token)
            } catch (_: Throwable) {
                ensureActive()
                onError("Couldn't open the selection. Try choosing the files again.")
            } finally {
                releaseFile(token)
            }
        }
    }
}

internal actual suspend fun uploadFiles(
    body: UploadBody,
    uploadUrl: String,
    bearerToken: String,
): PlatformUploadResponse {
    val files = when (body) {
        is UploadBody.Icon -> listOf(body.file)
        is UploadBody.Release -> body.files
    }
    val fields = if (body is UploadBody.Release) Json.encodeToString(body.fields) else ""
    val id = fileToken()
    try {
        val response = postFiles(
            id,
            uploadUrl.toJsString(),
            bearerToken.toJsString(),
            Json.encodeToString(files.map { it.sourceId }).toJsString(),
            fields.toJsString(),
        )
        return Json.decodeFromString(response.await().toString())
    } finally {
        releaseFile(id)
    }
}
