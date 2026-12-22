package com.commit451.drebin451.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelfUpdateTest {
    private val hash = "a".repeat(64)
    private val release = """{
        "tag_name":"v1.0.10", "draft":false, "prerelease":false, "other":"ignored",
        "assets":[
            {"name":"Drebin451-share.apk","state":"uploaded","size":100},
            {"name":"Drebin451.apk","state":"uploaded","size":120,"digest":"sha256:$hash"}
        ]
    }"""

    @Test
    fun detects_a_newer_published_apk_by_numeric_tag_and_keeps_its_digest() = runTest {
        val update = checkForSelfUpdate("1.0.9") { release }
        assertEquals("1.0.10", update?.version)
        assertEquals(hash, update?.sha256)
        assertNull(checkForSelfUpdate("1.0.10") { release })
        assertNull(checkForSelfUpdate("1.1.0") { release })
    }

    @Test
    fun skips_unpublished_malformed_or_unverifiable_releases() = runTest {
        for (bad in listOf(
            release.replace("\"draft\":false", "\"draft\":true"),
            release.replace("\"prerelease\":false", "\"prerelease\":true"),
            release.replace("v1.0.10", "1.0.11-beta"),
            release.replace("v1.0.10", "1.0.0.5"),
            release.replace("v1.0.10", "999999999999999.0.0"),
            release.replace("Drebin451.apk", "debug.apk"),
            release.replace("uploaded", "new"),
            release.replace("120", "0"),
            release.replace(hash, "bad"),
            release.replace("sha256:", "md5:"),
            "not json",
        )) assertNull(checkForSelfUpdate("1.0.0") { bad }, bad)
        assertNull(checkForSelfUpdate("unknown") { release })
        assertNull(checkForSelfUpdate("1.0.0") { throw SecurityException("network blocked") })
        assertNull(checkForSelfUpdate("1.0.0") { throw IOException("offline") })
        assertFailsWith<CancellationException> {
            checkForSelfUpdate("1.0.0") { throw CancellationException() }
        }
        assertEquals("1.0.10", checkForSelfUpdate("1.0.9-dev") { release.replace("v1", "1") }?.version)
    }

    @Test
    fun ignores_stale_taps_and_repeat_notifications() = runTest {
        val update = checkForSelfUpdate("1.0.9") { release }!!
        assertTrue(update.isNewerThan("1.0.9"))
        assertFalse(update.isNewerThan("1.0.10"))
        assertFalse(update.isNewerThan("1.0.11-dev"))
        assertNull(checkForSelfUpdate("1.0.9", lastNotified = "1.0.10") { release })
    }
}
