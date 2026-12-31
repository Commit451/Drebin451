package com.commit451.drebin451.push

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.commit451.drebin451.MainActivity
import com.commit451.drebin451.R
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.ReleaseFile
import com.commit451.drebin451.share.ShareLinks
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = Application::class, qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReleaseNotificationTest {
    @Suppress("DEPRECATION") // Inspect the actual RemoteViews carried by the posted notification.
    @Test
    fun projectIconLeadsTextInEveryPrivateLayoutButNeverTheRedactedCopy() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(
            NotificationChannels.APP_UPDATES, "Project releases", NotificationManager.IMPORTANCE_DEFAULT,
        ))
        val link = ShareLinks.releaseUrl("follow_5b810976-f35c-4197-9cd6-56567100f909", "release-2")
        val push = requireNotNull(ReleasePush.parse("owner:orbit", link))
        val app = App(id = push.appId, projectId = "orbit", label = "Orbit")
        val version = AppVersion(
            id = "release-2", appId = app.id, projectId = app.projectId, versionName = "2.0 beta",
            files = listOf(ReleaseFile(fileName = "Orbit.apk", fileSizeBytes = 12_582_912)),
            note = "Added controller support and fixed login.",
        )
        val content = assertNotNull(push.notification("me", { "me" }, { app }, context::releaseIcon) { _, _ -> version })
        assertNotNull(content.icon)
        context.postRelease(push, content)
        val posted = manager.activeNotifications.single().notification
        assertEquals(R.drawable.ic_notification, posted.smallIcon.resId)
        assertNull(posted.getLargeIcon())
        assertNull(posted.publicVersion.contentView)
        assertNull(posted.publicVersion.bigContentView)
        assertNull(posted.publicVersion.headsUpContentView)
        assertEquals("Drebin451", posted.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        // Inflate Android's decorated layouts, not just the child XML in isolation.
        val display = Notification.Builder.recoverBuilder(context, posted)
        val expanded = assertNotNull(display.createBigContentView())
        val width = (360 * context.resources.displayMetrics.density).toInt()
        for (remote in listOf(display.createContentView(), assertNotNull(display.createHeadsUpContentView()), expanded)) {
            val view = remote.apply(context, FrameLayout(context)) as ViewGroup
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            view.layout(0, 0, width, view.measuredHeight)
            val image = view.findViewById<ImageView>(R.id.release_icon)
            val title = view.findViewById<TextView>(R.id.release_title)
            val body = view.findViewById<TextView>(R.id.release_body)
            fun bounds(child: View) = Rect().apply {
                child.getDrawingRect(this)
                view.offsetDescendantRectToMyCoords(child, this)
            }
            assertNotNull(image.drawable)
            assertTrue(image.width > 0 && bounds(image).right < bounds(title).left)
            assertTrue(body.width > 0 && body.height > 0)
            assertTrue(bounds(image).right < bounds(body).left)
            assertEquals("Orbit", title.text.toString())
            val summary = "2.0 beta • 1 file • 12.0 MiB"
            val expected = if (remote === expanded) "$summary\n${version.note}" else summary
            assertEquals(expected, body.text.toString())
        }
    }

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
