package com.commit451.drebin451.file

import com.commit451.drebin451.model.BuildFiles
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

class StreamingUploadTest {
    @Test
    fun multipartLengthAndFramingMatchEveryUtf8FieldAndBinaryPart() = runTest {
        val first = byteArrayOf(0, -1, 2, 13, 10)
        val second = byteArrayOf(59, 7)
        val files = listOf(PickedFile("Ångström 🎮.dmg", 5, "a"), PickedFile("game.apk", 2, "b"))
        val fields = linkedMapOf("projectId" to "game", "projectName" to "星", "versionName" to "β 2")
        val body = UploadBody.Release(fields, files)
        val upload = StreamingUpload(body)
        val boundary = upload.contentType.substringAfter("multipart/form-data; boundary=", "")
        assertTrue(boundary.isNotBlank())
        assertNotEquals(upload.contentType, StreamingUpload(body).contentType)
        val output = ByteArrayOutputStream()
        val opened = mutableListOf<String>()
        upload.writeTo(output) {
            opened += it.sourceId
            (if (it.sourceId == "a") first else second).inputStream()
        }
        assertEquals(listOf("a", "b"), opened)
        val expected = buildString {
            append("--$boundary\r\nContent-Disposition: form-data; name=\"projectId\"\r\n\r\ngame\r\n")
            append("--$boundary\r\nContent-Disposition: form-data; name=\"projectName\"\r\n\r\n星\r\n")
            append("--$boundary\r\nContent-Disposition: form-data; name=\"versionName\"\r\n\r\nβ 2\r\n")
            append("--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"Ångström 🎮.dmg\"\r\n")
            append("Content-Type: application/octet-stream\r\n\r\n")
        }.encodeToByteArray() + first + (
            "\r\n--$boundary\r\nContent-Disposition: form-data; name=\"files\"; filename=\"game.apk\"\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n"
            ).encodeToByteArray() + second + "\r\n--$boundary--\r\n".encodeToByteArray()
        assertContentEquals(expected, output.toByteArray())
        assertEquals(expected.size.toLong(), upload.contentLength)
    }

    @Test
    fun knownLengthUsesLongAndAnyUnknownLengthRequiresChunking() = runTest {
        val files = List(BuildFiles.MAX_FILES) { PickedFile("file-$it", BuildFiles.MAX_FILE_SIZE_BYTES, "$it") }
        fun upload(items: List<PickedFile>) = StreamingUpload(UploadBody.Release(mapOf("projectId" to "game"), items))
        assertTrue(checkNotNull(upload(files).contentLength) > BuildFiles.MAX_FILES * BuildFiles.MAX_FILE_SIZE_BYTES)
        val unknown = upload(listOf(PickedFile("a", 2, "a"), PickedFile("b", -1, "b")))
        assertNull(unknown.contentLength)
        val out = ByteArrayOutputStream()
        unknown.writeTo(out) { byteArrayOf(1, 2).inputStream() }
        assertTrue(out.toString().endsWith("--${unknown.contentType.substringAfter("boundary=")}--\r\n"))
    }

    @Test
    fun aProviderErrorNeverPublishesTheClosingBoundaryOrReadsLaterFiles() = runTest {
        val files = listOf(PickedFile("a", 4, "a"), PickedFile("b", 1, "b"))
        val upload = StreamingUpload(UploadBody.Release(mapOf("projectId" to "p"), files))
        val output = ByteArrayOutputStream()
        assertFailsWith<IllegalArgumentException> {
            upload.writeTo(output) {
                assertEquals("a", it.sourceId)
                byteArrayOf(1).inputStream()
            }
        }
        assertFalse(output.toString().endsWith("--\r\n"))
    }

    @Test
    fun iconsRemainRaw() = runTest {
        val upload = StreamingUpload(UploadBody.Icon(PickedFile("icon.png", 3, "icon")))
        assertEquals("application/octet-stream", upload.contentType)
        assertEquals(3L, upload.contentLength)
        val output = ByteArrayOutputStream()
        val bytes = byteArrayOf(-1, 0, 7)
        upload.writeTo(output) { bytes.inputStream() }
        assertContentEquals(bytes, output.toByteArray())
    }

    @Test
    fun unknownSizeProvidersStreamAnOpaqueFileWithoutChangingIt() = runTest {
        val bytes = ByteArray(768 * 1024 + 9) { it.toByte() }
        val output = ByteArrayOutputStream()
        bytes.inputStream().sendFileTo(output, expectedSize = -1L, maxBytes = bytes.size.toLong())
        assertContentEquals(bytes, output.toByteArray())
    }

    @Test
    fun refusesEmptyOversizedOrChangedSources() = runTest {
        for ((actual, reported) in listOf(0 to -1, 17 to -1, 8 to 16)) {
            assertFailsWith<IllegalArgumentException> {
                ByteArray(actual).inputStream().sendFileTo(ByteArrayOutputStream(), reported.toLong(), 16)
            }
        }
    }

    @Test
    fun cancellationDuringAProviderReadDoesNotWriteOrFinishTheBody() = runTest {
        var written = 0
        var cancelled = false
        val job = launch {
            val scope = this
            val input = object : ByteArrayInputStream(byteArrayOf(1)) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    scope.cancel()
                    return super.read(b, off, len)
                }
            }
            val output = object : OutputStream() {
                override fun write(b: Int) { written++ }
                override fun close() = error("Only a completed upload can close the request stream")
            }
            try {
                input.sendFileTo(output, -1, 10)
            } catch (cancel: CancellationException) {
                cancelled = true
                throw cancel
            }
        }
        job.join()
        assertTrue(cancelled)
        assertEquals(0, written)
    }
}
