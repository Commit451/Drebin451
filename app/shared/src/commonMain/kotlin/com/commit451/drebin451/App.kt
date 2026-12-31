package com.commit451.drebin451

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.ktor3.KtorNetworkFetcherFactory
import com.commit451.drebin451.appinfo.AppBuildInfo
import com.commit451.drebin451.appinfo.LocalAppBuildInfo
import com.commit451.drebin451.navigation.AppNavHost
import com.commit451.drebin451.navigation.rememberAppBackStack
import com.commit451.drebin451.navigation.rememberAppNavigator
import com.commit451.drebin451.ui.drebinColorScheme
import drebin451.app.shared.generated.resources.Res
import drebin451.app.shared.generated.resources.asimovian_regular
import org.jetbrains.compose.resources.Font

/** A background notification can request a project icon before the first Activity is created. */
fun initProjectImageLoader() {
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory()) }
            .build()
    }
}

@Composable
fun App(buildInfo: AppBuildInfo) {
    initProjectImageLoader()
    val darkTheme = isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = drebinColorScheme(darkTheme),
        typography = appTypography(),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            // The back stack starts on the splash, which fetches config + resolves auth and
            // then replaces itself with either the login or home route.
            val backStack = rememberAppBackStack()
            val navigator = rememberAppNavigator(backStack)
            CompositionLocalProvider(LocalAppBuildInfo provides buildInfo) {
                AppNavHost(backStack = backStack, navigator = navigator)
            }
        }
    }
}

@Composable
private fun appTypography(): Typography {
    val base = Typography()
    val appBarTitleFontFamily = FontFamily(Font(Res.font.asimovian_regular))
    return base.copy(
        titleLarge = base.titleLarge.copy(fontFamily = appBarTitleFontFamily),
    )
}
