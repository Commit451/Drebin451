package com.commit451.drebin451.file

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StreamingUploadTest {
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
