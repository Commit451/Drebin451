package com.commit451.drebin451.file

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

private const val MAX_RESPONSE_BYTES = 1024 * 1024
private lateinit var fileContentResolver: ContentResolver

internal fun initializeFileUpload(contentResolver: ContentResolver) {
    fileContentResolver = contentResolver
}

internal actual suspend fun uploadPickedFile(
    picked: PickedFile,
    uploadUrl: String,
    bearerToken: String,
    headers: Map<String, String>,
    maxBytes: Long,
): PlatformUploadResponse = coroutineScope {
    val connection = URL(uploadUrl).openConnection() as HttpURLConnection
    // This sibling reacts to parent cancellation even while blocking URLConnection I/O is in progress.
    val cancellationWatcher = launch(Dispatchers.IO) {
        try {
            awaitCancellation()
        } finally {
            connection.disconnect()
        }
    }

    try {
        withContext(Dispatchers.IO) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 30_000
            connection.readTimeout = 3_600_000
            if (picked.sizeBytes > 0) {
                connection.setFixedLengthStreamingMode(picked.sizeBytes)
            } else {
                connection.setChunkedStreamingMode(256 * 1024)
            }
            connection.setRequestProperty("Authorization", "Bearer $bearerToken")
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }

            val input = fileContentResolver.openInputStream(Uri.parse(picked.sourceId))
                ?: throw IllegalArgumentException("Could not open the selected file.")
            input.use {
                val output = connection.outputStream.buffered(256 * 1024)
                // Closing a chunked stream signals a successful end-of-body. On a provider error,
                // cancellation or size violation disconnect instead of publishing a partial file.
                input.sendFileTo(output, picked.sizeBytes, maxBytes)
                output.close()
            }

            val statusCode = connection.responseCode
            val responseStream = if (statusCode >= 400) connection.errorStream else connection.inputStream
            PlatformUploadResponse(
                statusCode = statusCode,
                body = responseStream?.use { it.readUtf8Limited(MAX_RESPONSE_BYTES) }.orEmpty(),
            )
        }
    } finally {
        cancellationWatcher.cancelAndJoin()
        connection.disconnect()
    }
}

internal suspend fun InputStream.sendFileTo(output: OutputStream, expectedSize: Long, maxBytes: Long) {
    val buffer = ByteArray(256 * 1024)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = read(buffer)
        currentCoroutineContext().ensureActive()
        if (read < 0) break
        total += read
        require(total <= maxBytes) { "The selected file is too large." }
        output.write(buffer, 0, read)
    }
    require(total > 0L) { "The selected file is empty." }
    require(expectedSize < 0 || total == expectedSize) { "The file changed during upload. Try again." }
}

private fun InputStream.readUtf8Limited(maxBytes: Int): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        require(output.size() + read <= maxBytes) { "Drebin451 response is too large." }
        output.write(buffer, 0, read)
    }
    return output.toByteArray().decodeToString()
}
