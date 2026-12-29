package com.commit451.drebin451.file

import kotlinx.serialization.Serializable

@Serializable
data class PlatformUploadResponse(
    val statusCode: Int,
    val body: String,
)

/** Sends one raw file without copying it into memory. The caller owns it across auth retries. */
internal expect suspend fun uploadPickedFile(
    picked: PickedFile,
    uploadUrl: String,
    bearerToken: String,
    headers: Map<String, String>,
    maxBytes: Long,
): PlatformUploadResponse
