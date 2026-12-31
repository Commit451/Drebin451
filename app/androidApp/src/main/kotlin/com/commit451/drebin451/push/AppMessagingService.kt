package com.commit451.drebin451.push

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.commit451.drebin451.MainActivity
import com.commit451.drebin451.R
import com.commit451.drebin451.share.DeepLink
import com.commit451.drebin451.share.ShareTarget
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Release pushes are data-only. Taps use the release link format but require existing access. */
class AppMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val link = data[PushData.DEEP_LINK] ?: return
        if (DeepLink.parse(link) !is ShareTarget.Release) return
        val appId = data[PushData.APP_ID]?.takeIf { it.isNotBlank() } ?: return
        val title = data[PushData.TITLE] ?: "New release available"
        showNotification(link, appId, title, data[PushData.BODY].orEmpty())
    }

    private fun showNotification(deepLink: String, appId: String, title: String, body: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(deepLink), this, MainActivity::class.java)
            .apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP }
        // One notification per app: a newer "update available" replaces the older.
        val id = appId.hashCode()
        val pendingIntent = PendingIntent.getActivity(
            this,
            id,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, NotificationChannels.APP_UPDATES)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder.setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        getSystemService(NotificationManager::class.java).notify(id, builder.build())
    }
}
