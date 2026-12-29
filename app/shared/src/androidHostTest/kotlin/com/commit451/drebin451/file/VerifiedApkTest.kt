package com.commit451.drebin451.file

import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VerifiedApkTest {
    @Test
    fun downloaded_bytes_must_match_the_github_release_before_install() = runTest {
        val digest = "71797023110b386567654f0275330d5203d580ec0e53fa691aa6cda46d8413fb"
        suspend fun verify(text: String, expected: String): Boolean {
            val bytes = text.encodeToByteArray()
            val out = ByteArrayOutputStream()
            return ByteReadChannel(bytes).copyBuildTo(out, bytes.size.toLong(), expected).also {
                assertEquals(text, out.toByteArray().decodeToString())
            }
        }
        assertTrue(verify("verified APK", digest))
        assertFalse(verify("other APK", digest))
        assertFalse(verify("verified APK", ""))
    }

    @Test
    fun arbitrary_binary_is_copied_in_bounded_chunks() = runTest {
        val bytes = ByteArray(512 * 1024 + 7) { it.toByte() }
        var count = 0
        val output = object : OutputStream() {
            override fun write(b: Int) = error("Expected block writes")
            override fun write(b: ByteArray, off: Int, len: Int) {
                assertTrue(b.size <= 64 * 1024)
                repeat(len) { assertEquals(bytes[count++], b[off + it]) }
            }
        }
        assertTrue(ByteReadChannel(bytes).copyBuildTo(output, bytes.size.toLong()))
        assertEquals(bytes.size, count)
    }

    @Test
    fun empty_truncated_and_too_long_downloads_are_not_handed_off() = runTest {
        for (size in listOf(0, 2, 5)) {
            assertFailsWith<IllegalStateException> {
                ByteReadChannel(ByteArray(size)).copyBuildTo(ByteArrayOutputStream(), 4)
            }
        }
    }
}
