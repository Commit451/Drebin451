package com.commit451.drebin451.apk

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertNull

class ExtractApkIconTest {

    @Test
    fun `unreadable files simply have no suggested icon`() {
        val file = File.createTempFile("drebin451-invalid-", ".apk")
        try {
            file.writeText("not a package")
            assertNull(extractApkIcon(file))
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("hello.txt"))
                zip.write("test".encodeToByteArray())
                zip.closeEntry()
            }
            assertNull(extractApkIcon(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `rejects a compressed apk resource that would inflate beyond the parser limit`() {
        val file = File.createTempFile("drebin451-zip-bomb-", ".apk")
        try {
            ZipOutputStream(file.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zip.write("placeholder".encodeToByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("res/drawable/oversized.png"))
                val block = ByteArray(64 * 1024)
                repeat(256) { zip.write(block) }
                zip.write(0)
                zip.closeEntry()
            }

            assertNull(extractApkIcon(file))
        } finally {
            file.delete()
        }
    }
}
