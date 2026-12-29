package com.commit451.drebin451.navigation

import com.commit451.drebin451.api.HttpException
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.share.DeepLink
import com.commit451.drebin451.share.PendingDeepLink
import com.commit451.drebin451.share.ShareLinks
import com.commit451.drebin451.share.ShareTarget
import com.commit451.drebin451.ui.AppListEvents
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class ShareNavigationTest {
    private val app = App(id = "owner:example", shareId = "test_app-0123456789_____")
    private val target = ShareTarget.App(app.shareId)

    @AfterTest
    fun clear() = PendingDeepLink.set(null)

    @Test
    fun plain_launch_does_not_open_a_share() = runTest {
        assertNull(resolvePendingLink(HomeRoute, true, { error("Unexpected navigation") }, { error("No link") }))
    }

    @Test
    fun explicit_app_link_waits_for_login_and_opens_the_shared_app_exactly_once() = runTest {
        PendingDeepLink.set(DeepLink.parse(ShareLinks.appUrl(app.shareId)))
        val stack = mutableListOf<AppRoute>(LoginRoute())
        var opens = 0
        suspend fun resolve() = resolvePendingLink(stack.last(), signedIn = true, navigate = { stack.add(it) },
            addSharedApp = { id -> opens++; assertEquals(app.shareId, id); app })
        assertNull(resolve()) // SDK is signed in but login hasn't replaced its stack yet.
        assertEquals(0, opens)
        stack[0] = HomeRoute
        assertNull(resolve())
        assertNull(resolve())
        assertEquals(listOf<AppRoute>(HomeRoute, AppDetailRoute(app)), stack)
        assertEquals(1, opens)
        assertNull(PendingDeepLink.target.value)
    }

    @Test
    fun a_release_link_preserves_the_specific_release_through_sign_in() = runTest {
        val release = ShareTarget.Release(app.shareId, "version-1")
        PendingDeepLink.set(DeepLink.parse(ShareLinks.releaseUrl(app.shareId, release.versionId)))
        assertNull(resolvePendingLink(LoginRoute(), false, { error("Not signed in") }, { error("Not signed in") }))
        assertEquals(release, PendingDeepLink.target.value)
        var destination: AppRoute? = null
        val result = resolvePendingLink(HomeRoute, true, { destination = it }, { app }) { appId, id ->
            AppVersion(id = id, appId = appId)
        }
        assertNull(result)
        val route = assertIs<ReleaseDetailRoute>(destination)
        assertEquals(app, route.app)
        assertEquals(release.versionId, route.version.id)
        assertEquals(app.id, route.version.appId)
        assertNull(PendingDeepLink.target.value)
    }

    @Test
    fun homeIsNotifiedWhenAddingTheAppSucceedsEvenIfTheReleaseIsGone() = runTest {
        var changes = 0
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            AppListEvents.changes.collect { changes++ }
        }
        PendingDeepLink.set(ShareTarget.Release(app.shareId, "gone"))
        val failure = resolvePendingLink(
            HomeRoute, true, { error("Unexpected navigation") }, { app },
            appVersion = { _, _ -> throw HttpException(HttpStatusCode.NotFound) },
        )
        yield()
        assertEquals(LinkFailure.Unavailable, failure)
        assertEquals(1, changes)
    }

    @Test
    fun failure_can_retry_and_a_late_response_does_not_consume_a_new_intent() = runTest {
        PendingDeepLink.set(target)
        var destination: AppRoute? = null
        val offline = resolvePendingLink(HomeRoute, true, { destination = it }, { error("offline") })
        assertEquals(LinkFailure.Retryable, offline)
        assertEquals(target, PendingDeepLink.target.value)
        assertFailsWith<CancellationException> {
            resolvePendingLink(HomeRoute, true, { destination = it }, { throw CancellationException() })
        }
        val other = ShareTarget.App("other")
        resolvePendingLink(HomeRoute, true, { destination = it }, { PendingDeepLink.set(other); app })
        assertNull(destination)
        assertEquals(other, PendingDeepLink.target.value)
        val revoked = resolvePendingLink(HomeRoute, true, { destination = it }, {
            throw HttpException(HttpStatusCode.NotFound)
        })
        assertEquals(LinkFailure.Unavailable, revoked)
        assertNull(destination)
    }
}
