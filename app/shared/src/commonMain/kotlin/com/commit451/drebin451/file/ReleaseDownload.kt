package com.commit451.drebin451.file

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.ReleaseFile
import kotlinx.serialization.Serializable

/** Small enough to save while a system screen is on top. A null file ID requests a ZIP. */
@Serializable
internal data class ReleaseDownload(
    val appId: String,
    val releaseId: String,
    val fileId: String?,
    val fileName: String,
    val expectedBytes: Long?,
)

internal fun AppVersion.download(file: ReleaseFile? = null): ReleaseDownload {
    val name = (file?.fileName ?: archiveFileName).substringAfterLast('/').substringAfterLast('\\')
    val fallback = if (file == null) "release.zip" else "download"
    return ReleaseDownload(appId, id, file?.id, name.takeIf(BuildFiles::isValidFileName) ?: fallback, file?.fileSizeBytes)
}

@Stable
internal interface FileDownloader {
    val actionLabel: String
    val active: ReleaseDownload?
    fun start(download: ReleaseDownload)
    fun cancel()

    /** Optional additional action. Browsers only offer the regular download. */
    fun installAction(download: ReleaseDownload): (() -> Unit)? = null
}

@Composable
internal expect fun rememberFileDownloader(onMessage: (String) -> Unit): FileDownloader
