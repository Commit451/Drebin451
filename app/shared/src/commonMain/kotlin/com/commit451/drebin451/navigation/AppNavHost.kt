package com.commit451.drebin451.navigation

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.ui.NavDisplay
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.api.HttpException
import com.commit451.drebin451.auth.UserManager
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.share.AppVersionDeepLinkTarget
import com.commit451.drebin451.share.PendingDeepLink
import com.commit451.drebin451.share.SelfUpdate
import com.commit451.drebin451.share.ShareTarget
import com.commit451.drebin451.ui.AboutScreen
import com.commit451.drebin451.ui.ApiKeysScreen
import com.commit451.drebin451.ui.AppDetailScreen
import com.commit451.drebin451.ui.AppIconTheme
import com.commit451.drebin451.ui.AppListEvents
import com.commit451.drebin451.ui.AppShareScreen
import com.commit451.drebin451.ui.DebugScreen
import com.commit451.drebin451.ui.DrebinAlertDialog
import com.commit451.drebin451.ui.HomeScreen
import com.commit451.drebin451.ui.LoginScreen
import com.commit451.drebin451.ui.PricingScreen
import com.commit451.drebin451.ui.ReleaseDetailScreen
import com.commit451.drebin451.ui.SettingsScreen
import com.commit451.drebin451.ui.ShareLandingScreen
import com.commit451.drebin451.ui.SplashScreen
import com.commit451.drebin451.ui.StorageUsageScreen
import com.commit451.drebin451.ui.SubscriptionScreen
import io.ktor.http.HttpStatusCode
import kotlin.coroutines.cancellation.CancellationException

internal val LocalAppNavigator = staticCompositionLocalOf<AppNavigator> {
    error("No AppNavigator provided")
}

internal fun AppRoute.themedApp(): App? = when (this) {
    is AppDetailRoute -> app
    is AppShareRoute -> app
    is ReleaseDetailRoute -> app
    else -> null
}

internal fun canHandlePendingDeepLink(currentRoute: AppRoute?, isSignedIn: Boolean): Boolean =
    isSignedIn && currentRoute != null && currentRoute !is SplashRoute &&
            currentRoute !is LoginRoute && currentRoute !is ShareLandingRoute

private val appEntryProvider = entryProvider<AppRoute> {
    entry<SplashRoute> { SplashScreen() }
    entry<AboutRoute> { AboutScreen() }
    entry<PricingRoute> { PricingScreen() }
    entry<ShareLandingRoute> { route -> ShareLandingScreen(route.target) }
    entry<LoginRoute> { route -> LoginScreen(startOnSignUp = route.startOnSignUp) }
    entry<HomeRoute> { HomeScreen() }
    entry<DebugRoute> { DebugScreen() }
    entry<AppDetailRoute> { route -> AppDetailScreen(route) }
    entry<AppShareRoute> { route -> AppShareScreen(route) }
    entry<ReleaseDetailRoute> { route -> ReleaseDetailScreen(route) }
    entry<SettingsRoute> { SettingsScreen() }
    entry<ApiKeysRoute> { ApiKeysScreen() }
    entry<SubscriptionRoute> { SubscriptionScreen() }
    entry<StorageUsageRoute> { StorageUsageScreen() }
}

@Composable
internal fun rememberAppBackStack(): NavBackStack<AppRoute> =
    rememberSerializable(serializer = NavBackStackSerializer<AppRoute>()) {
        NavBackStack<AppRoute>(SplashRoute)
    }

@Composable
internal fun rememberAppNavigator(backStack: MutableList<AppRoute>): AppNavigator =
    remember(backStack) { AppNavigator(backStack) }

@Composable
internal fun AppNavHost(
    backStack: NavBackStack<AppRoute>,
    navigator: AppNavigator,
) {
    val currentRoute = backStack.lastOrNull()
    BrowserNavigationEffect(
        onBack = { navigator.popFromBrowser(isForward = false) },
        onForward = { navigator.popFromBrowser(isForward = true) },
    )
    PendingDeepLinkNavigationEffect(currentRoute = currentRoute, navigator = navigator)

    CompositionLocalProvider(LocalAppNavigator provides navigator) {
        AppIconTheme(currentRoute?.themedApp()) {
            NavDisplay(
                backStack = backStack,
                onBack = navigator::pop,
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = appEntryProvider,
            )
        }
    }
}

@Composable
private fun PendingDeepLinkNavigationEffect(
    currentRoute: AppRoute?,
    navigator: AppNavigator,
) {
    val pendingDeepLink by PendingDeepLink.target.collectAsStateWithLifecycle()
    val user by UserManager.user.collectAsStateWithLifecycle()

    var failure by remember(pendingDeepLink, user?.uid) { mutableStateOf<LinkFailure?>(null) }
    LaunchedEffect(currentRoute, pendingDeepLink, user?.uid, failure) {
        if (failure == null && pendingDeepLink != null) {
            failure = resolvePendingLink(currentRoute, user != null, navigator::push)
        }
    }
    failure?.let { problem ->
        val dismiss = { if (PendingDeepLink.target.value == pendingDeepLink) PendingDeepLink.set(null) }
        val retryable = problem == LinkFailure.Retryable
        DrebinAlertDialog(
            onDismissRequest = dismiss,
            title = { Text("Couldn’t open the link") },
            text = {
                Text(
                    if (retryable) "Check your connection and try again."
                    else "This link is no longer available. Ask the sender for a new link."
                )
            },
            confirmButton = {
                if (retryable) TextButton(onClick = { failure = null }) { Text("Try again") }
                else TextButton(onClick = dismiss) { Text("OK") }
            },
            dismissButton = {
                if (retryable) TextButton(onClick = dismiss) { Text("Cancel") }
            },
        )
    }
}

internal enum class LinkFailure { Retryable, Unavailable }

/** Leave the target intact while suspended: clearing it would cancel the effect driving this call. */
internal suspend fun resolvePendingLink(
    currentRoute: AppRoute?,
    signedIn: Boolean,
    navigate: (AppRoute) -> Unit,
    addSharedApp: suspend (String) -> App = Api::addSharedApp,
    appVersion: suspend (String, String) -> AppVersion = Api::appVersion,
): LinkFailure? {
    if (!canHandlePendingDeepLink(currentRoute, signedIn)) return null
    val target = PendingDeepLink.targetForResolution() ?: return null
    // The Shared entry is committed even if the subsequent release lookup fails.
    suspend fun openShare(shareId: String): App =
        addSharedApp(shareId).also { AppListEvents.notifyChanged() }

    val destination = try {
        when (target) {
            is SelfUpdate -> AppDetailRoute(openShare(SelfUpdate.SHARE_ID), target)
            is ShareTarget.App -> AppDetailRoute(openShare(target.shareId))
            is ShareTarget.Release -> {
                val app = openShare(target.shareId)
                ReleaseDetailRoute(app, appVersion(app.id, target.versionId))
            }
            is AppVersionDeepLinkTarget -> {
                val app = Api.app(target.appId)
                ReleaseDetailRoute(app, appVersion(target.appId, target.versionId))
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        if (PendingDeepLink.target.value != target) return null
        return when ((failure as? HttpException)?.statusCode) {
            HttpStatusCode.NotFound, HttpStatusCode.Forbidden -> LinkFailure.Unavailable
            else -> LinkFailure.Retryable
        }
    }
    if (PendingDeepLink.target.value == target) {
        navigate(destination)
        PendingDeepLink.set(null)
    }
    return null
}
