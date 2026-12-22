@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.commit451.drebin451.file

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.js.Promise

@JsFun("() => drebinPickApk()")
private external fun drebinPickApk(): Promise<JsString>

@JsFun("(sourceId, uploadUrl, bearerToken, retainOnUnauthorized) => drebinUploadPickedApk(sourceId, uploadUrl, bearerToken, retainOnUnauthorized)")
private external fun drebinUploadPickedApk(
    sourceId: JsString,
    uploadUrl: JsString,
    bearerToken: JsString,
    retainOnUnauthorized: Boolean,
): Promise<JsString>

@JsFun("(sourceId) => drebinDiscardPickedApk(sourceId)")
private external fun drebinDiscardPickedApk(sourceId: JsString)

private suspend fun pickApkRaw(): String = drebinPickApk().await().toString()

private suspend fun uploadPickedApkRaw(
    sourceId: String,
    uploadUrl: String,
    bearerToken: String,
    retainOnUnauthorized: Boolean,
): String = drebinUploadPickedApk(
    sourceId.toJsString(),
    uploadUrl.toJsString(),
    bearerToken.toJsString(),
    retainOnUnauthorized,
).await().toString()

private fun discardPickedApkRaw(sourceId: String) {
    drebinDiscardPickedApk(sourceId.toJsString())
}

private val pickerJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class WebPickedApk(
    val token: String,
    val name: String,
    val size: Long,
)

/**
 * The browser keeps the File object in a short-lived token map. Kotlin receives only metadata,
 * so selecting a large APK does not copy it into Wasm memory.
 */
@Composable
actual fun rememberApkPicker(onResult: (PickedApk?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            val picked = runCatching { parsePickedApk(pickApkRaw()) }.getOrNull()
            onResult(picked)
        }
    }
}

private fun parsePickedApk(raw: String): PickedApk? {
    if (raw.isBlank()) return null
    val metadata = pickerJson.decodeFromString<WebPickedApk>(raw)
    return PickedApk(
        fileName = metadata.name.ifBlank { "app.apk" },
        sizeBytes = metadata.size,
        sourceId = metadata.token,
    )
}

actual suspend fun uploadPickedApk(
    picked: PickedApk,
    uploadUrl: String,
    bearerToken: String,
    retainOnUnauthorized: Boolean,
): PlatformUploadResponse = try {
    pickerJson.decodeFromString(
        uploadPickedApkRaw(picked.sourceId, uploadUrl, bearerToken, retainOnUnauthorized),
    )
} catch (t: Throwable) {
    // Promise cancellation/network failure must abort fetch and release the retained browser File.
    discardPickedApkRaw(picked.sourceId)
    throw t
}

actual suspend fun discardPickedApk(picked: PickedApk) {
    discardPickedApkRaw(picked.sourceId)
}
