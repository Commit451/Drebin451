package com.commit451.drebin451.push

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.commit451.drebin451.MainActivity
import com.commit451.drebin451.R

class ReleaseNotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val push = ReleasePush.parse(inputData.getString(PushData.APP_ID), inputData.getString(PushData.DEEP_LINK))
            ?: return Result.failure()
        val viewer = inputData.getString(VIEWER_ID) ?: return Result.failure()
        if (!applicationContext.canNotifyReleases()) return Result.success()
        val content = push.notification(viewer, loadIcon = applicationContext::releaseIcon) ?: return Result.success()
        if (!isStopped) applicationContext.postRelease(push, content)
        return Result.success()
    }
}

internal fun Context.dismissRelease(appId: String) {
    getSystemService(NotificationManager::class.java).cancel(appId.hashCode())
}

internal fun Context.postRelease(push: ReleasePush, content: ReleaseNotification) {
    val intent = Intent(Intent.ACTION_VIEW, push.link.toUri(), this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    // One notification per project; a new release replaces the last one with its own tap target.
    val id = push.appId.hashCode()
    val tap = PendingIntent.getActivity(
        this, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    fun builder(text: ReleaseNotification) = NotificationCompat.Builder(this, NotificationChannels.APP_UPDATES)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(text.title)
        .setContentText(text.summary)
        .setAutoCancel(true)
        .setContentIntent(tap)
    val expanded = if (content.note.isBlank()) content.summary else "${content.summary}\n${content.note}"
    val privateBuilder = builder(content)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setPublicVersion(builder(ReleaseNotification.Generic).build())
    if (content.icon == null) {
        privateBuilder.setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
    } else {
        // A large icon trails the text. Give releases a leading icon without declaring a chat.
        fun layout(big: Boolean) = RemoteViews(packageName, R.layout.notification_release).apply {
            setImageViewBitmap(R.id.release_icon, content.icon)
            setTextViewText(R.id.release_title, content.title)
            setTextViewText(R.id.release_body, if (big) expanded else content.summary)
            if (big) {
                setInt(R.id.release_title, "setMaxLines", 2)
                setInt(R.id.release_body, "setMaxLines", 7)
            }
        }
        val compact = layout(big = false)
        privateBuilder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(compact)
            .setCustomHeadsUpContentView(compact)
            .setCustomBigContentView(layout(big = true))
    }
    try {
        getSystemService(NotificationManager::class.java).notify(id, privateBuilder.build())
    } catch (_: SecurityException) {
        // Permission may have changed during the lookup.
    }
}
