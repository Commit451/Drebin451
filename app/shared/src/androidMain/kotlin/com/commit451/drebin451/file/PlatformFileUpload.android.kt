package com.commit451.drebin451.file

import android.content.ContentResolver
import android.net.Uri
import com.commit451.drebin451.model.BuildFiles
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpRetryException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

private const val MAX_RESPONSE_BYTES = 1024 * 1024
private lateinit var fileContentResolver: ContentResolver

internal fun initializeFileUpload(contentResolver: ContentResolver) {
    fileContentResolver = contentResolver
}

/** Header bytes are encoded once, so UTF-8 filenames count exactly as many bytes as we write. */
internal class StreamingUpload(body: UploadBody) {
    private class Part(val prefix: ByteArray, val file: PickedFile, val limit: Long)

    val contentType: String
    val contentLength: Long?
    private val parts: List<Part>
    private val ending: ByteArray

    init {
        when (body) {
            is UploadBody.Icon -> {
                contentType = BINARY_CONTENT_TYPE
                parts = listOf(Part(byteArrayOf(), body.file, BuildFiles.MAX_ICON_BYTES))
                ending = byteArrayOf()
            }
            is UploadBody.Release -> {
                val boundary = UUID.randomUUID().toString()
                contentType = "multipart/form-data; boundary=$boundary"
                val fields = buildString {
                    body.fields.forEach { (name, value) ->
                        append("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n")
                    }
                }
                parts = body.files.mapIndexed { index, file ->
                    require(BuildFiles.isValidFileName(file.fileName)) { "Invalid filename." }
                    val prefix = buildString {
                        append(if (index == 0) fields else "\r\n")
                        append("--$boundary\r\nContent-Disposition: form-data; name=\"files\"; ")
                        append("filename=\"${file.fileName}\"\r\nContent-Type: $BINARY_CONTENT_TYPE\r\n\r\n")
                    }
                    Part(prefix.encodeToByteArray(), file, BuildFiles.MAX_FILE_SIZE_BYTES)
                }
                ending = "\r\n--$boundary--\r\n".encodeToByteArray()
            }
        }
        contentLength = if (parts.any { it.file.sizeBytes < 0 }) null else {
            parts.sumOf { it.prefix.size + it.file.sizeBytes } + ending.size
        }
    }

    suspend fun writeTo(output: OutputStream, open: (PickedFile) -> InputStream) {
        for (part in parts) {
            currentCoroutineContext().ensureActive()
            output.write(part.prefix)
            open(part.file).use { it.sendFileTo(output, part.file.sizeBytes, part.limit) }
        }
        currentCoroutineContext().ensureActive()
        output.write(ending)
    }
}

internal actual suspend fun uploadFiles(
    body: UploadBody,
    uploadUrl: String,
    bearerToken: String,
): PlatformUploadResponse {
    val connection = URL(uploadUrl).openConnection() as HttpURLConnection
    return connection.postUpload(StreamingUpload(body), bearerToken) { picked ->
        fileContentResolver.openInputStream(Uri.parse(picked.sourceId))
            ?: throw IllegalArgumentException("Could not open ${picked.fileName}.")
    }
}

internal suspend fun HttpURLConnection.postUpload(
    upload: StreamingUpload,
    bearerToken: String,
    open: (PickedFile) -> InputStream,
): PlatformUploadResponse = coroutineScope {
    val activeSource = AtomicReference<InputStream?>()
    // Closing both ends also unblocks a cloud-backed document provider stuck in read().
    val cancellationWatcher = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            try {
                activeSource.getAndSet(null)?.close()
            } catch (_: Exception) {
                // A provider may already have closed the pipe. Still disconnect the request.
            }
            disconnect()
        }
    }
    try {
        withContext(Dispatchers.IO) {
            requestMethod = "POST"
            doOutput = true
            instanceFollowRedirects = false
            connectTimeout = 30_000
            readTimeout = 3_600_000
            val length = upload.contentLength
            if (length != null) {
                setFixedLengthStreamingMode(length)
            } else {
                setChunkedStreamingMode(256 * 1024)
            }
            setRequestProperty("Authorization", "Bearer $bearerToken")
            setRequestProperty("Content-Type", upload.contentType)

            val output = outputStream.buffered(256 * 1024)
            // Only finish a complete body. A failed or cancelled provider never writes the closing
            // boundary; disconnect instead of ending a chunked request with partial content.
            try {
                upload.writeTo(output) { picked -> open(picked).also(activeSource::set) }
            } finally {
                activeSource.set(null)
            }
            output.close()

            val status = responseCode
            val responseStream = if (status >= 400) errorStream else inputStream
            PlatformUploadResponse(
                statusCode = status,
                body = responseStream?.use { it.readUtf8Limited(MAX_RESPONSE_BYTES) }.orEmpty(),
            )
        }
    } catch (challenge: HttpRetryException) {
        // A streaming URLConnection cannot replay the body on its own. Let withTransferAuth reopen
        // the same handles with a fresh token, never forward a bearer token to a redirect.
        if (challenge.responseCode() != HttpURLConnection.HTTP_UNAUTHORIZED) throw challenge
        PlatformUploadResponse(HttpURLConnection.HTTP_UNAUTHORIZED, "Sign in to transfer files.")
    } finally {
        cancellationWatcher.cancel()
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
