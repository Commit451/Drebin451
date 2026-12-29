package com.commit451.drebin451.file

import com.commit451.drebin451.model.BuildFiles
import kotlinx.serialization.Serializable

@Serializable
data class PlatformUploadResponse(
    val statusCode: Int,
    val body: String,
)

internal const val BINARY_CONTENT_TYPE = "application/octet-stream"

/** Only the icon endpoint takes raw bytes. Release fields always precede the file parts. */
internal sealed interface UploadBody {
    class Release(val fields: Map<String, String>, val files: List<PickedFile>) : UploadBody

    class Icon(val file: PickedFile) : UploadBody {
        init {
            // Some Android providers don't know the size until the stream is opened.
            require(file.sizeBytes != 0L && file.sizeBytes <= BuildFiles.MAX_ICON_BYTES) {
                "Choose a non-empty PNG or JPEG no larger than 2 MiB."
            }
        }
    }
}

/** The caller owns every source handle across both auth attempts. */
internal expect suspend fun uploadFiles(
    body: UploadBody,
    uploadUrl: String,
    bearerToken: String,
): PlatformUploadResponse
