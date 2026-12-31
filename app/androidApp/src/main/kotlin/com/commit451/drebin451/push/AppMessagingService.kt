package com.commit451.drebin451.push

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Leave authenticated network reads to WorkManager, not the short-lived FCM callback. */
class AppMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val push = ReleasePush.parse(data[PushData.APP_ID], data[PushData.DEEP_LINK]) ?: return
        if (!canNotifyReleases()) return
        val viewer = push.followerId() ?: return
        val request = OneTimeWorkRequestBuilder<ReleaseNotificationWorker>()
            .setInputData(
                workDataOf(
                    PushData.APP_ID to push.appId,
                    PushData.DEEP_LINK to push.link,
                    VIEWER_ID to viewer,
                ),
            )
            .apply {
                // Before Android 12 expedited work would need its own foreground notification.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && message.priority == RemoteMessage.PRIORITY_HIGH) {
                    setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
            }
            .build()
        WorkManager.getInstance(this).enqueueUniqueWork("release:${push.appId}", ExistingWorkPolicy.REPLACE, request)
    }
}

internal const val VIEWER_ID = "viewerId"

internal fun Context.canNotifyReleases(): Boolean {
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return false
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
    val channel = manager.getNotificationChannel(NotificationChannels.APP_UPDATES)
    return channel?.importance != NotificationManager.IMPORTANCE_NONE
}
