package com.commit451.drebin451.ui

import com.commit451.drebin451.navigation.AboutRoute
import com.commit451.drebin451.navigation.LoginRoute
import com.commit451.drebin451.navigation.PricingRoute
import kotlin.test.Test
import kotlin.test.assertEquals

class SplashViewModelTest {

    @Test
    fun sharedLink_signed_out_goes_straight_to_login() {
        assertEquals(
            LoginRoute(),
            loggedOutRoute(
                hasPendingDeepLink = true,
                showAbout = true,
                publicLandingRoute = null,
            ),
        )
    }

    @Test
    fun sharedLink_takes_priority_over_a_public_landing_route() {
        assertEquals(
            LoginRoute(),
            loggedOutRoute(
                hasPendingDeepLink = true,
                showAbout = true,
                publicLandingRoute = PricingRoute,
            ),
        )
    }

    @Test
    fun web_root_signed_out_shows_about() {
        assertEquals(
            AboutRoute,
            loggedOutRoute(
                hasPendingDeepLink = false,
                showAbout = true,
                publicLandingRoute = null,
            ),
        )
    }

    @Test
    fun web_public_landing_route_is_respected() {
        assertEquals(
            PricingRoute,
            loggedOutRoute(
                hasPendingDeepLink = false,
                showAbout = true,
                publicLandingRoute = PricingRoute,
            ),
        )
    }

    @Test
    fun android_signed_out_goes_straight_to_login() {
        assertEquals(
            LoginRoute(),
            loggedOutRoute(
                hasPendingDeepLink = false,
                showAbout = false,
                publicLandingRoute = null,
            ),
        )
    }
}
