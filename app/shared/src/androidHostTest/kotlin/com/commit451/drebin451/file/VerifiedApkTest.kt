package com.commit451.drebin451.file

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VerifiedApkTest {
    @Test
    fun downloaded_bytes_must_match_the_github_release_before_install() {
        val digest = "71797023110b386567654f0275330d5203d580ec0e53fa691aa6cda46d8413fb"
        assertTrue("verified APK".encodeToByteArray().matchesSha256(digest))
        assertFalse("other APK".encodeToByteArray().matchesSha256(digest))
        assertFalse("verified APK".encodeToByteArray().matchesSha256(""))
    }
}
