package com.commit451.drebin451.push

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import com.commit451.drebin451.MainActivity
import com.commit451.drebin451.share.ShareLinks
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReleaseNotificationTest {
    @Test
    fun showsDetailsPrivatelyAndReplacesTheTapTargetForTheSameProject() {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(
            NotificationChannels.APP_UPDATES, "Project releases", NotificationManager.IMPORTANCE_DEFAULT,
        ))
        val target = "follow_5b810976-f35c-4197-9cd6-56567100f909"
        fun push(id: String) = requireNotNull(ReleasePush.parse("owner:orbit", ShareLinks.releaseUrl(target, id)))
        val latest = push("release-2")
        context.postRelease(push("release-1"), ReleaseNotification.Generic)
        context.postRelease(latest, ReleaseNotification("Orbit", "2.0 beta • 2 files • 1.0 KiB", "Fixed login."))

        val notification = manager.activeNotifications.single().notification
        assertEquals(NotificationChannels.APP_UPDATES, notification.channelId)
        assertEquals("Orbit", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("2.0 beta • 2 files • 1.0 KiB", notification.extras.getString(Notification.EXTRA_TEXT))
        assertEquals("2.0 beta • 2 files • 1.0 KiB\nFixed login.", notification.extras.getString(Notification.EXTRA_BIG_TEXT))
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals("Drebin451", notification.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("A new release is available", notification.publicVersion.extras.getString(Notification.EXTRA_TEXT))
        val intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals(latest.link, intent.dataString)

        context.dismissRelease(latest.appId)
        assertTrue(manager.activeNotifications.isEmpty())
    }
}
