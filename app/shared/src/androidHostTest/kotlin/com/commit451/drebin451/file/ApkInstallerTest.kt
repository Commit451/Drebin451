package com.commit451.drebin451.file

import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.activity.ComponentActivity
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ApkInstallerTest {
    private val apk = ReleaseDownload("app", "release", "file", "Game.ApK", 4)

    @Test
    fun onlyIndividualApksQualifyEvenIfAnArchiveHasAnApkName() {
        assertTrue(apk.isApk)
        assertFalse(apk.copy(fileId = null).isApk)
        for (name in listOf("game.apk.zip", "game.apks", "game.aab", "game.ipa", "apk", "README")) {
            assertFalse(apk.copy(fileName = name).isApk, name)
        }
    }

    @Test
    fun completeApkCommitsToThePrivateReceiver() = runBlocking {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.installApk(apk, ByteReadChannel(ByteArray(4)), activity.lifecycle)
        val callback = shadowOf(activity.application).broadcastIntents.single {
            it.component?.className == ApkInstallReceiver::class.java.name
        }
        assertEquals(activity.packageName, callback.component?.packageName)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun incompleteAndCancelledDownloadsLeaveNoInstallSession() = runBlocking {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).create().start().get()
        val installer = activity.packageManager.packageInstaller
        assertFailsWith<IllegalStateException> {
            activity.installApk(apk, ByteReadChannel(ByteArray(3)), activity.lifecycle)
        }
        assertTrue(installer.allSessions.isEmpty())
        // Even a complete file must wait for this screen to resume before asking for confirmation.
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            activity.installApk(apk, ByteReadChannel(ByteArray(4)), activity.lifecycle)
        }
        assertEquals(1, installer.allSessions.size)
        job.cancelAndJoin()
        assertTrue(installer.allSessions.isEmpty())
        assertTrue(shadowOf(activity.application).broadcastIntents.none {
            it.component?.className == ApkInstallReceiver::class.java.name
        })
    }

    @Test
    fun onlyPendingUserActionLaunchesTheSystemConfirmation() {
        val app = RuntimeEnvironment.getApplication()
        val receiver = ApkInstallReceiver()
        val result = Intent().putExtra(Intent.EXTRA_INTENT, Intent("confirm.install"))
        for (status in listOf(PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED)) {
            receiver.onReceive(app, result.putExtra(PackageInstaller.EXTRA_STATUS, status))
            assertNull(shadowOf(app).nextStartedActivity)
        }
        result.putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
        receiver.onReceive(app, result)
        assertEquals("confirm.install", shadowOf(app).nextStartedActivity.action)
    }

    @Test
    fun missingConfirmationIntentDiscardsThePendingSession() {
        val app = RuntimeEnvironment.getApplication()
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = installer.createSession(params)
        val result = Intent()
            .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
        ApkInstallReceiver().onReceive(app, result)
        assertNull(installer.getSessionInfo(id))
        assertNull(shadowOf(app).nextStartedActivity)
    }
}
