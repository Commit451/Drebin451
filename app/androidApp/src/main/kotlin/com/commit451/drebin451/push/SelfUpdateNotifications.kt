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
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.withResumed
import com.commit451.drebin451.BuildConfig
import com.commit451.drebin451.R
import com.commit451.drebin451.share.SelfUpdate
import com.commit451.drebin451.share.ShareLinks
import com.commit451.drebin451.update.checkForSelfUpdate
import com.commit451.drebin451.update.isNewerThan
import kotlinx.coroutines.async

private const val LAST_NOTIFIED = "last-notified"
private const val ASKED_PERMISSION = "asked-permission"
private const val VERSION = "version"
private const val SHA256 = "sha256"

/** One check per UI launch, not per rotation or background FCM process start. */
internal class StartupUpdate(application: Application) : AndroidViewModel(application) {
    val prefs = application.getSharedPreferences("self-update", Context.MODE_PRIVATE)
    val result = viewModelScope.async { checkForSelfUpdate(prefs.getString(LAST_NOTIFIED, null)) }
    var pendingPermission by mutableStateOf<SelfUpdate?>(null)
}

internal class SelfUpdateNotifications(private val activity: ComponentActivity) {
    private val check by activity.viewModels<StartupUpdate>()

    @Composable
    fun CheckOnLaunch() {
        LaunchedEffect(Unit) {
            val update = check.result.await() ?: return@LaunchedEffect
            activity.lifecycle.withResumed {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                ) {
                    post(update)
                } else if (!check.prefs.getBoolean(ASKED_PERMISSION, false) &&
                    !activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
                ) {
                    check.prefs.edit { putBoolean(ASKED_PERMISSION, true) }
                    check.pendingPermission = update
                }
            }
        }
        check.pendingPermission?.let { update ->
            RequestNotificationPermission { granted ->
                check.pendingPermission = null
                if (granted) post(update)
            }
        }
    }

    private val alias get() = ComponentName(activity, "${activity.packageName}.SelfUpdate")

    private fun post(update: SelfUpdate) {
        val manager = activity.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled() || check.prefs.getString(LAST_NOTIFIED, null) == update.version) return
        val channel = NotificationChannels.SELF_UPDATES
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE
        ) return
        val intent = Intent(Intent.ACTION_VIEW, ShareLinks.appUrl(SelfUpdate.SHARE_ID).toUri()).apply {
            component = alias
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(VERSION, update.version)
            putExtra(SHA256, update.sha256)
        }
        val tap = PendingIntent.getActivity(
            activity, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_ONE_SHOT,
        )
        val notification = NotificationCompat.Builder(activity, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Drebin451 ${update.version} is available")
            .setContentText("Tap to download and install the update.")
            .setAutoCancel(true)
            .setContentIntent(tap)
            .build()
        try {
            manager.notify(channel, 0, notification)
            check.prefs.edit { putString(LAST_NOTIFIED, update.version) }
        } catch (_: SecurityException) {
            // Notifications were disabled between the permission check and posting.
        }
    }

    fun fromTap(intent: Intent?): SelfUpdate? {
        if (intent == null || intent.component != alias ||
            intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        ) return null
        val version = intent.getStringExtra(VERSION) ?: return null
        val digest = intent.getStringExtra(SHA256) ?: return null
        return SelfUpdate(version, digest).takeIf { it.isNewerThan(BuildConfig.VERSION_NAME) }
    }
}
