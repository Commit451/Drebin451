package com.commit451.drebin451.share

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.commit451.drebin451.file.InstallPhase
import com.commit451.drebin451.file.InstallState
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.PaginatedResponse
import com.commit451.drebin451.navigation.AppDetailRoute
import com.commit451.drebin451.navigation.AppRoute
import com.commit451.drebin451.navigation.HomeRoute
import com.commit451.drebin451.navigation.LoginRoute
import com.commit451.drebin451.navigation.resolvePendingLink
import com.commit451.drebin451.ui.AppDetailState
import com.commit451.drebin451.ui.SelfUpdateAttempt
import com.commit451.drebin451.ui.findBuild
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.fail

class SelfUpdateNavigationTest {
    private val app = App(
        id = "owner:com.commit451.drebin451",
        applicationId = "com.commit451.drebin451",
        shareId = "37D7ClYh4H7HXgyN70bedpdB",
    )
    private val installedCode = 42
    private val update = SelfUpdate("2.0.0", "a".repeat(64))
    private val release = AppVersion(
        id = "release", appId = app.id, applicationId = app.applicationId,
        versionName = update.version, versionCode = 43,
    )

    @AfterTest
    fun clear() = PendingDeepLink.set(null)

    @Test
    fun only_a_notification_tap_requests_an_install_after_login() = runTest {
        val destinations = mutableListOf<AppRoute>()
        val shares = mutableListOf<String>()
        suspend fun resolve(route: AppRoute, signedIn: Boolean) = resolvePendingLink(
            route, signedIn, { destinations += it }, { shares += it; app },
        )
        PendingDeepLink.set(update)
        resolve(LoginRoute(), false)
        resolve(HomeRoute, false)
        assertEquals(emptyList(), shares)
        resolve(HomeRoute, true)
        resolve(HomeRoute, true)
        assertEquals(listOf(app.shareId), shares)
        assertEquals(AppDetailRoute(app, update), destinations.single())
        assertNull(PendingDeepLink.target.value)

        PendingDeepLink.set(DeepLink.parse("https://drebin451.com/app/${app.shareId}?install=true"))
        resolve(HomeRoute, true)
        assertEquals(AppDetailRoute(app), destinations.last())
    }

    @Test
    fun selects_the_tagged_build_not_an_arbitrary_recent_upload() {
        val tagged = AppVersion(
            id = "tagged", appId = app.id, applicationId = app.applicationId,
            versionName = "2.0.0", versionCode = 20,
        )
        val other = listOf(
            tagged.copy(id = "dev", versionName = "2.0.0-dev"),
            tagged.copy(id = "future", versionName = "2.1.0"),
            tagged.copy(id = "old", versionCode = 9),
            tagged.copy(id = "same", versionCode = 10),
            tagged.copy(id = "different", applicationId = "example"),
            tagged.copy(id = "other-app", appId = "another"),
            tagged.copy(id = "binary", contentType = AppVersion.CONTENT_TYPE_BINARY),
        )
        assertNull(update.selectBuild(app, other, installedCode = 10))
        assertEquals(tagged, update.selectBuild(app, other + tagged, installedCode = 10))
        assertNull(update.selectBuild(app.copy(shareId = "wrong"), listOf(tagged), installedCode = 10))
        assertNull(update.selectBuild(app.copy(applicationId = "example"), listOf(tagged), installedCode = 10))
    }

    @Test
    fun a_tagged_build_buried_under_newer_dev_builds_is_still_found() = runTest {
        val firstPage = AppDetailState(
            app = app, loading = false, nextPageToken = "next",
            versions = listOf(release.copy(id = "dev", versionName = "2.0.0-dev")),
        )
        val found = update.findBuild(firstPage, installedCode) { token ->
            assertEquals("next", token)
            PaginatedResponse(listOf(release))
        }
        assertEquals(release, found)
        assertNull(update.findBuild(firstPage, installedCode) { PaginatedResponse(nextPageToken = "next") })
        assertNull(update.findBuild(firstPage.copy(nextPageToken = null), installedCode) { error("no more pages") })
    }

    @Test
    fun the_installed_variant_code_applies_to_every_page() = withListing {
        val same = release.copy(id = "same", versionCode = installedCode.toLong())
        show(loaded.copy(versions = listOf(same), nextPageToken = "next")) {
            PaginatedResponse(listOf(same, release))
        }
        assertEquals(listOf(release to update.sha256), installs)
    }

    @Test
    fun initial_failure_and_missing_release_wait_for_a_deliberate_refresh() = withListing {
        show(empty.copy(loading = true))
        show(empty.copy(message = "Failed to load versions"))
        show(empty.copy(refreshing = true))
        show(empty.copy(successfulRefreshes = 1))
        assertEquals(2, notifications.size)
        recreate(InstallState())
        show(loaded.copy(successfulRefreshes = 1))
        show(loaded.copy(successfulRefreshes = 1, refreshing = true))
        assertEquals(0, installs.size)
        show(loaded.copy(successfulRefreshes = 2))
        assertEquals(listOf(release to update.sha256), installs)
    }

    @Test
    fun later_page_failure_retries_the_same_page_only_after_refresh() = withListing {
        val paged = empty.copy(nextPageToken = "next")
        show(paged) { throw IOException("offline") }
        show(paged)
        assertEquals(1, notifications.size)
        assertEquals(0, installs.size)
        // A quick refresh can finish between frames without Compose seeing refreshing = true.
        show(paged.copy(successfulRefreshes = 1)) { token ->
            assertEquals("next", token)
            PaginatedResponse(listOf(release))
        }
        assertEquals(listOf(release to update.sha256), installs)
    }

    @Test
    fun recreation_mid_download_allows_a_verified_retry_but_never_replays_handoff() = withListing {
        show(loaded)
        recreate(InstallState(InstallPhase.Downloading, release.id, expectedSha256 = update.sha256))
        show(loaded)
        assertEquals(1, notifications.size)
        show(loaded.copy(refreshing = true))
        // A failed refresh leaves the old rows in place. Don't spend the retry on stale data.
        show(loaded.copy(message = "Failed to refresh"))
        assertEquals(1, installs.size)
        show(loaded.copy(refreshing = true))
        show(loaded.copy(successfulRefreshes = 1))
        assertEquals(List(2) { release to update.sha256 }, installs)

        // Idle includes pending Settings and returning after cancelling the package installer.
        for (phase in listOf(InstallPhase.Idle, InstallPhase.Installing, InstallPhase.Downloading)) {
            recreate(InstallState(phase, release.id))
            show(loaded)
            show(loaded.copy(refreshing = true))
            show(loaded.copy(successfulRefreshes = 1))
        }
        assertEquals(2, installs.size)
        assertEquals(1, notifications.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun withListing(test: suspend Listing.() -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            Listing().test()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private inner class Listing : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        private var attempt = SelfUpdateAttempt(update, installedCode)
        val empty = AppDetailState(app, loading = false)
        val loaded = empty.copy(versions = listOf(release))
        val installs = mutableListOf<Pair<AppVersion, String>>()
        val notifications = mutableListOf<String>()

        fun recreate(install: InstallState) {
            attempt = SelfUpdateAttempt(update, installedCode, attempt.save(install))
        }

        suspend fun show(
            state: AppDetailState,
            nextPage: suspend (String) -> PaginatedResponse<AppVersion> = { fail("Unexpected page: $it") },
        ) = attempt.onListing(
            state, lifecycle, { build, digest -> installs += build to digest }, notifications::add, nextPage,
        )
    }
}
