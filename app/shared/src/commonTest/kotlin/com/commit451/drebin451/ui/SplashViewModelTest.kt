package com.commit451.drebin451.ui

import com.commit451.drebin451.navigation.AboutRoute
import com.commit451.drebin451.navigation.LoginRoute
import com.commit451.drebin451.navigation.PricingRoute
import com.commit451.drebin451.navigation.ShareLandingRoute
import com.commit451.drebin451.share.AppVersionDeepLinkTarget
import com.commit451.drebin451.share.DeepLink
import com.commit451.drebin451.share.ShareTarget
import kotlin.test.Test
import kotlin.test.assertEquals

class SplashViewModelTest {
    private val share = ShareTarget.App("test_app-0123456789_____")

    @Test
    fun web_share_offers_a_landing_page_for_the_exact_app_before_login() {
        val link = DeepLink.parse("https://drebin451.com/app/${share.shareId}?ref=chat")
        assertEquals(ShareLandingRoute(share), loggedOutRoute(link, true, null))
    }

    @Test
    fun web_release_keeps_the_release_and_takes_priority_over_generic_landing_pages() {
        val release = ShareTarget.Release(share.shareId, "release-1")
        assertEquals(ShareLandingRoute(release), loggedOutRoute(release, true, PricingRoute))
    }

    @Test
    fun web_root_and_pricing_keep_their_public_pages() {
        assertEquals(AboutRoute, loggedOutRoute(null, true, null))
        assertEquals(PricingRoute, loggedOutRoute(null, true, PricingRoute))
    }

    @Test
    fun android_and_private_notifications_never_offer_a_download() {
        assertEquals(LoginRoute(), loggedOutRoute(share, false, null))
        assertEquals(LoginRoute(), loggedOutRoute(null, false, null))
        val push = AppVersionDeepLinkTarget("owner:app", "v1")
        assertEquals(LoginRoute(), loggedOutRoute(push, true, null))
    }
}
