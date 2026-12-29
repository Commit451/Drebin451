package com.commit451.drebin451.file

import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StreamingDownloadTest {
    @Test
    fun individualFilesAndUnknownLengthArchivesStreamInBoundedChunks() = runTest {
        val bytes = ByteArray(512 * 1024 + 7) { it.toByte() }
        for (size in listOf(bytes.size.toLong(), null)) {
            var count = 0
            val output = object : OutputStream() {
                override fun write(b: Int) = error("Expected block writes")
                override fun write(b: ByteArray, off: Int, len: Int) {
                    assertTrue(b.size <= 64 * 1024)
                    repeat(len) { assertEquals(bytes[count++], b[off + it]) }
                }
            }
            ByteReadChannel(bytes).copyDownloadTo(output, size)
            assertEquals(bytes.size, count)
        }
    }

    @Test
    fun rejectsEmptyTruncatedAndOverlongFiles() = runTest {
        for (size in listOf(0, 2, 5)) {
            assertFailsWith<IllegalStateException> {
                ByteReadChannel(ByteArray(size)).copyDownloadTo(ByteArrayOutputStream(), 4)
            }
        }
        assertFailsWith<IllegalStateException> {
            ByteReadChannel(ByteArray(0)).copyDownloadTo(ByteArrayOutputStream(), null)
        }
    }
}
