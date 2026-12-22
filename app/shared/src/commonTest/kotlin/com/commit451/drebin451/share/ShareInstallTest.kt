package com.commit451.drebin451.share

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShareInstallTest {
    private val share = "test_app-0123456789_____"

    @Test
    fun only_the_exact_share_path_crosses_the_install_boundary() {
        val app = ShareTarget.App(share)
        val release = ShareTarget.Release(share, "build-1")
        assertEquals("/app/$share", app.path)
        assertEquals("/app/$share/releases/build-1", release.path)
        for (target in listOf(app, release)) {
            val callback = "https://drebin451.com/install-complete#${target.path}"
            assertEquals(target, ShareInstall.parseCallback(callback))
            assertEquals(target, DeepLink.parse(ShareLinks.BASE + target.path))
        }
    }

    @Test
    fun callback_rejects_foreign_private_malformed_and_empty_destinations() {
        for (path in listOf("", "/", "/settings", "/app/..", "//app/$share", "/app/$share?redirect=x",
            "https://other.test/app/$share", "drebin451://app/owner:pkg/id", "/app/$share/releases/../")) {
            assertNull(ShareInstall.parseCallback("https://drebin451.com/install-complete#$path"))
        }
        assertNull(ShareInstall.parseCallback(null))
        assertNull(ShareInstall.parseCallback("https://other.test/install-complete#/app/$share"))
        assertNull(ShareInstall.parseCallback("https://drebin451.com/elsewhere#/app/$share"))
    }
}
