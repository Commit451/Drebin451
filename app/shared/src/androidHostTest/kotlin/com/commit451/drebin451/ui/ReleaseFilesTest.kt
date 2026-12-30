package com.commit451.drebin451.ui

import android.app.Activity
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.allViews
import com.commit451.drebin451.file.FileDownloader
import com.commit451.drebin451.file.ReleaseDownload
import com.commit451.drebin451.file.download
import com.commit451.drebin451.file.rememberFileDownloader
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.ReleaseFile
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReleaseFilesTest {
    private val release = AppVersion(
        id = "release", appId = "app", projectId = "game",
        files = listOf(
            ReleaseFile("a", "game.apk", 4),
            ReleaseFile("b", "game.apk.zip", 8),
            ReleaseFile("c", "test.APK", 6),
        ),
    )

    @Test
    fun androidOffersBothActionsForEachApkAndOnlySaveForOtherFiles() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        shadowOf(activity.packageManager).setCanRequestPackageInstalls(false)
        lateinit var downloader: FileDownloader
        val messages = mutableListOf<String>()
        activity.setContent {
            downloader = rememberFileDownloader { messages.add(it) }
            Column { ReleaseFiles(release, downloader) }
        }
        val buttons = activity.fileButtons()
        assertEquals(
            setOf(
                "Save as… game.apk", "Install game.apk",
                "Save as… game.apk.zip",
                "Save as… test.APK", "Install test.APK",
            ),
            buttons.keys,
        )
        val screen = shadowOf(activity)
        assertTrue(buttons.getValue("Save as… game.apk").invoke())
        val picker = screen.nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.action)
        assertEquals("game.apk", picker.getStringExtra(Intent.EXTRA_TITLE))
        screen.receiveResult(picker, Activity.RESULT_CANCELED, null)
        assertNull(downloader.active)

        assertTrue(buttons.getValue("Install test.APK").invoke())
        val settings = screen.nextStartedActivityForResult.intent
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, settings.action)
        assertEquals("package:${activity.packageName}", settings.dataString)
        assertEquals(release.download(release.files.last()), downloader.active)
        downloader.start(release.download())
        assertNull(screen.nextStartedActivityForResult)
        screen.receiveResult(settings, Activity.RESULT_CANCELED, null)
        assertNull(downloader.active)
        assertTrue(messages.single().contains("Allow installs"))
    }

    @Test
    fun downloadOnlyPlatformsNeverGetInstallEvenForApks() {
        val downloader = object : FileDownloader {
            override val actionLabel = "Download"
            override val active: ReleaseDownload? = null
            override fun start(download: ReleaseDownload) = Unit
            override fun cancel() = Unit
        }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { Column { ReleaseFiles(release, downloader) } }
        assertEquals(release.files.map { "Download ${it.fileName}" }.toSet(), activity.fileButtons().keys)
    }

    private fun ComponentActivity.fileButtons(): Map<String, () -> Boolean> {
        shadowOf(Looper.getMainLooper()).idle()
        val root = window.decorView.allViews.filterIsInstance<ViewRootForTest>().single()
        return root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).mapNotNull { node ->
            val label = node.config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull()
                ?: return@mapNotNull null
            val click = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: return@mapNotNull null
            label to click
        }.toMap()
    }
}
