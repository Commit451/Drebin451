package com.commit451.drebin451.push

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.commit451.drebin451.BuildConfig
import com.commit451.drebin451.Drebin451Application
import com.commit451.drebin451.R
import com.commit451.drebin451.share.SelfUpdate
import com.commit451.drebin451.share.ShareLinks
import com.commit451.drebin451.update.LocalSelfUpdateSettings
import com.commit451.drebin451.update.SelfUpdateSettings
import com.commit451.drebin451.update.checkForSelfUpdate
import com.commit451.drebin451.update.isNewerThan

private const val VERSION = "version"
private const val SHA256 = "sha256"

/** Keep the preference, current check and permission request across Activity recreation. */
internal class SelfUpdateViewModel(application: Application) : AndroidViewModel(application) {
    val prefs = (application as Drebin451Application).selfUpdatePreferences
    val settings = SelfUpdateSettings(
        scope = viewModelScope,
        readEnabled = prefs::automatic,
        saveEnabled = prefs::setAutomatic,
        lastNotified = prefs::lastNotified,
        lookup = { checkForSelfUpdate(BuildConfig.VERSION_NAME) },
    )
    var requestingPermission = false

    fun deliver(update: SelfUpdate, granted: Boolean) {
        settings.deliver(update) {
            granted && prefs.postNotification(update.version, manual = { settings.checking }) {
                settings.pendingUpdate === update && getApplication<Application>().post(update)
            }
        }
    }
}

internal class SelfUpdateNotifications(private val activity: ComponentActivity) {
    private val check by activity.viewModels<SelfUpdateViewModel>()

    @Composable
    fun Provide(content: @Composable () -> Unit) {
        val settings = check.settings
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (check.requestingPermission) {
                check.requestingPermission = false
                settings.pendingUpdate?.let { check.deliver(it, granted) }
            }
        }
        CompositionLocalProvider(LocalSelfUpdateSettings provides settings, content = content)
        val update = settings.pendingUpdate ?: return
        LaunchedEffect(update, settings.checking) {
            activity.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (settings.pendingUpdate !== update || check.requestingPermission) return@repeatOnLifecycle
                val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                val canAsk = !granted &&
                        !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
                if (canAsk) {
                    val launched = check.prefs.requestPermission(manual = { settings.checking }) {
                        if (settings.pendingUpdate !== update) return@requestPermission false
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        check.requestingPermission = true
                        true
                    }
                    if (launched) return@repeatOnLifecycle
                }
                check.deliver(update, granted)
            }
        }
    }

    fun fromTap(intent: Intent?): SelfUpdate? {
        if (intent == null || intent.component != activity.updateAlias ||
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        ) return null
        val version = intent.getStringExtra(VERSION) ?: return null
        val digest = intent.getStringExtra(SHA256) ?: return null
        return SelfUpdate(version, digest).takeIf { it.isNewerThan(BuildConfig.VERSION_NAME) }
    }
}

private val Context.updateAlias get() = ComponentName(this, "$packageName.SelfUpdate")

private fun Context.post(update: SelfUpdate): Boolean {
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return false
    val channel = NotificationChannels.SELF_UPDATES
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE
    ) return false
    val intent = Intent(Intent.ACTION_VIEW, ShareLinks.appUrl(SelfUpdate.SHARE_ID).toUri()).apply {
        component = updateAlias
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(VERSION, update.version)
        putExtra(SHA256, update.sha256)
    }
    val tap = PendingIntent.getActivity(
        this, 0, intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_ONE_SHOT,
    )
    val notification = NotificationCompat.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Drebin451 ${update.version} is available")
        .setContentText("Tap to download and install the update.")
        .setAutoCancel(true)
        .setContentIntent(tap)
        .build()
    return try {
        manager.notify(channel, 0, notification)
        true
    } catch (_: SecurityException) {
        // Notifications were disabled between the permission check and posting.
        false
    }
}
