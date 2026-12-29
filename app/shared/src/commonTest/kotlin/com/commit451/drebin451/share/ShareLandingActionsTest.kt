package com.commit451.drebin451.share

import com.commit451.drebin451.download.DREBIN451_LATEST_APK_DOWNLOAD_URL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShareLandingActionsTest {
    private val share = "test_app-0123456789_____"

    @Test
    fun the_download_is_the_standard_apk() {
        assertEquals(
            "https://github.com/Commit451/Drebin451/releases/latest/download/Drebin451.apk",
            DREBIN451_LATEST_APK_DOWNLOAD_URL,
        )
    }

    @Test
    fun open_in_app_and_its_browser_fallback_keep_the_exact_project_or_release() {
        for (target in listOf(ShareTarget.App(share), ShareTarget.Release(share, "build-1"))) {
            val path = target.path
            val fallback = "https%3A%2F%2Fdrebin451.com" + path.replace("/", "%2F")
            assertEquals(
                "intent://drebin451.com$path#Intent;scheme=https;package=com.commit451.drebin451;" +
                    "S.browser_fallback_url=$fallback;end",
                androidShareIntent(path),
            )
            assertEquals(target, DeepLink.parse(ShareLinks.BASE + path))
        }
    }

    @Test
    fun only_canonical_share_paths_can_be_used_in_an_intent() {
        for (path in listOf(
            "", "/settings", "/app/short", "//app/$share", "https://other.test/app/$share",
            "/app/$share?redirect=x", "/app/$share#Intent;end", "/app/$share/releases/..",
            "/app/$share/releases/bad;end", "/app/$share/releases/build-1/",
        )) assertNull(androidShareIntent(path), path)
    }
}