package com.commit451.drebin451.file

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpRetryException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UploadConnectionTest {
    private fun request(size: Long) = StreamingUpload(
        UploadBody.Release(mapOf("projectId" to "project"), listOf(PickedFile("Game.ipa", size, "game"))),
    )

    @Test
    fun requestUsesBearerAndExactLengthOrChunkingWithoutRedirects() = runTest {
        for (size in listOf(3L, -1L)) {
            val connection = RecordingConnection()
            val upload = request(size)
            val response = connection.postUpload(upload, "test-token") { byteArrayOf(5, 7, 12).inputStream() }
            assertEquals(201, response.statusCode)
            assertEquals("POST", connection.requestMethod)
            assertEquals("Bearer test-token", connection.getRequestProperty("Authorization"))
            assertEquals(upload.contentType, connection.getRequestProperty("Content-Type"))
            assertFalse(connection.instanceFollowRedirects)
            if (size == -1L) {
                assertTrue(connection.chunked)
            } else {
                assertEquals(connection.written.size().toLong(), connection.length)
                assertFalse(connection.chunked)
            }
            assertTrue(connection.disconnected)
        }
    }

    @Test
    fun onlyAnAuthChallengeCanRequestATokenRetry() = runTest {
        val response = RecordingConnection(401).postUpload(request(1), "stale") { byteArrayOf(1).inputStream() }
        assertEquals(401, response.statusCode)
        assertFailsWith<HttpRetryException> {
            RecordingConnection(302).postUpload(request(1), "token") { byteArrayOf(1).inputStream() }
        }
    }

    @Test
    fun cancellationUnblocksTheCurrentlyOpenProviderAndDisconnects() = runTest {
        val reading = CompletableDeferred<Unit>()
        val closed = CountDownLatch(1)
        val source = object : InputStream() {
            override fun read(): Int {
                reading.complete(Unit)
                check(closed.await(5, TimeUnit.SECONDS)) { "Source was not closed while suspended in read" }
                return -1
            }

            override fun close() = closed.countDown()
        }
        val connection = RecordingConnection()
        val job = launch { connection.postUpload(request(-1), "token") { source } }
        reading.await()
        job.cancelAndJoin()
        assertTrue(connection.disconnected)
        assertEquals(0L, closed.count)
        assertEquals(0, connection.written.size())
    }

    private class RecordingConnection(private val challenge: Int? = null) : HttpURLConnection(URL("https://example.invalid/")) {
        val written = ByteArrayOutputStream()
        val length get() = fixedContentLengthLong
        val chunked get() = chunkLength > 0
        var disconnected = false

        override fun connect() = Unit
        override fun usingProxy() = false
        override fun disconnect() { disconnected = true }
        override fun getOutputStream() = written
        override fun getInputStream() = byteArrayOf().inputStream()
        override fun getResponseCode(): Int {
            challenge?.let { throw HttpRetryException("streaming", it) }
            return 201
        }
    }
}
