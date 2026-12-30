package com.commit451.drebin451.file

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.os.Build
import android.widget.Toast
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.withResumed
import com.commit451.drebin451.model.BuildFiles
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal val ReleaseDownload.isApk: Boolean
    get() = !fileId.isNullOrBlank() && fileName.endsWith(".apk", ignoreCase = true)

/** Stream directly into Android's private staging area, without saving a second copy of the APK. */
internal suspend fun Context.installApk(download: ReleaseDownload, channel: ByteReadChannel, lifecycle: Lifecycle) {
    require(download.isApk)
    val size = requireNotNull(download.expectedBytes)
    require(size in 1..BuildFiles.MAX_FILE_SIZE_BYTES)
    val installer = packageManager.packageInstaller
    val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
        setSize(size)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setRequireUserAction(SessionParams.USER_ACTION_REQUIRED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
        }
    }
    val id = installer.createSession(params)
    try {
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, size).use { output ->
                channel.copyDownloadTo(output, size)
                session.fsync(output)
            }
            // Android fills in the status and confirmation intent. Only our private receiver handles them.
            val result = PendingIntent.getBroadcast(
                this, id, Intent(this, ApkInstallReceiver::class.java),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
            )
            val coroutine = currentCoroutineContext()
            lifecycle.withResumed {
                coroutine.ensureActive()
                session.commit(result.intentSender)
            }
        }
    } catch (failure: Throwable) {
        // Closing the handle alone does not discard a cancelled or incomplete session.
        runCatching { installer.abandonSession(id) }
        throw failure
    }
}

internal class ApkInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                try {
                    context.startActivity(checkNotNull(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                } catch (_: Exception) {
                    val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                    if (id >= 0) runCatching { context.packageManager.packageInstaller.abandonSession(id) }
                    "Couldn't open the Android installer."
                }
            }
            PackageInstaller.STATUS_SUCCESS -> return
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                // A user cancellation needs no message, but a developer verification failure does.
                if (!intent.hasExtra(PackageInstaller.EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON)) return
                "Android couldn't verify the developer of this APK."
            }
            PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough space to install this APK."
            PackageInstaller.STATUS_FAILURE_INVALID -> "Android couldn't read this APK."
            else -> "Android couldn't install this APK."
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
}
