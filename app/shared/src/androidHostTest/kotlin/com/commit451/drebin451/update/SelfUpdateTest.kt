package com.commit451.drebin451.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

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
        val update = assertIs<UpdateCheckResult.Available>(checkForSelfUpdate("1.0.9") { release }).update
        assertEquals("1.0.10", update.version)
        assertEquals(hash, update.sha256)
        assertEquals(UpdateCheckResult.UpToDate, checkForSelfUpdate("1.0.10") { release })
        assertEquals(UpdateCheckResult.UpToDate, checkForSelfUpdate("1.1.0") { release })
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
        )) assertEquals(UpdateCheckResult.Failed, checkForSelfUpdate("1.0.0") { bad }, bad)
        assertEquals(UpdateCheckResult.Failed, checkForSelfUpdate("unknown") { release })
        assertEquals(UpdateCheckResult.Failed, checkForSelfUpdate("1.0.0") { throw SecurityException("network blocked") })
        assertEquals(UpdateCheckResult.Failed, checkForSelfUpdate("1.0.0") { throw IOException("offline") })
        assertFailsWith<CancellationException> {
            checkForSelfUpdate("1.0.0") { throw CancellationException() }
        }
        val dev = checkForSelfUpdate("1.0.9-dev") { release.replace("v1", "1") }
        assertEquals("1.0.10", assertIs<UpdateCheckResult.Available>(dev).update.version)
    }

    @Test
    fun targetsOnlyThePublishedTagOnTheOfficialRepository() = runTest {
        for (tag in listOf("v1.0.10", "1.0.10")) {
            val result = checkForSelfUpdate("1.0.9") { release.replace("v1.0.10", tag) }
            val update = assertIs<UpdateCheckResult.Available>(result).update
            assertEquals("https://github.com/Commit451/Drebin451/releases/tag/$tag", update.releaseUrl)
        }
        val invalidTag = release.replace("v1.0.10", "../../untrusted")
        assertEquals(UpdateCheckResult.Failed, checkForSelfUpdate("1.0.9") { invalidTag })
    }
}
