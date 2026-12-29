package com.commit451.drebin451

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.commit451.drebin451.appinfo.AppBuildInfo
import com.commit451.drebin451.auth.initializeAuth
import com.commit451.drebin451.push.SelfUpdateNotifications
import com.commit451.drebin451.share.DeepLink
import com.commit451.drebin451.share.PendingDeepLink

internal val androidBuildInfo = AppBuildInfo(
    versionName = BuildConfig.VERSION_NAME,
    versionCode = BuildConfig.VERSION_CODE,
    commitHash = BuildConfig.COMMIT_HASH,
)

class MainActivity : ComponentActivity() {
    private val updates = SelfUpdateNotifications(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        // The app is always dark-themed (see App.kt), so force light system-bar icons regardless of
        // the device's light/dark setting. The default enableEdgeToEdge() uses SystemBarStyle.auto,
        // which keys icon color off the system setting and shows dark (invisible) icons in light mode.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        super.onCreate(savedInstanceState)

        // Production/local builds get this resource from the ignored google-services.json. Public
        // and fork builds can still compile without Firebase configuration; Google sign-in remains
        // unavailable until a real config file is supplied.
        // Keep this as a static R reference: release resource shrinking cannot see resources looked
        // up through getIdentifier() and previously removed this value from the published APK.
        initializeAuth(getString(R.string.default_web_client_id))
        captureDeepLink()

        setContent {
            updates.Provide { App(androidBuildInfo) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // singleTop: a link tapped while we're already running arrives here, not a fresh onCreate.
        setIntent(intent)
        captureDeepLink()
    }

    /** Records an incoming deep link (if any) so the UI can navigate to it once routing is ready. */
    private fun captureDeepLink() {
        val target = DeepLink.parse(intent?.dataString) ?: return
        PendingDeepLink.set(target)

        // Replace the App Link or notification intent so reopening the task can't replay it.
        setIntent(
            Intent(Intent.ACTION_MAIN)
                .setClass(this, MainActivity::class.java)
                .addCategory(Intent.CATEGORY_LAUNCHER),
        )
    }
}
