package com.commit451.drebin451.update

import com.commit451.drebin451.appinfo.currentAppBuildInfo
import com.commit451.drebin451.download.DREBIN451_APK_RELEASE_ASSET_NAME
import com.commit451.drebin451.share.SelfUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@Serializable
private data class Release(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val assets: List<Asset>,
)

@Serializable
private data class Asset(val name: String, val state: String, val size: Long, val digest: String? = null)

private val json = Json { ignoreUnknownKeys = true }
private val stableVersion = Regex("""(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})""")
private val sha256Digest = Regex("sha256:[a-f0-9]{64}")

private fun String.versionParts() = stableVersion.matchEntire(this)?.destructured?.toList()?.map(String::toInt)

private fun SelfUpdate.compareToInstalled(installed: String): Int? {
    val current = installed.removeSuffix("-dev").versionParts() ?: return null
    val candidate = version.versionParts() ?: return null
    val difference = candidate.zip(current).firstOrNull { (a, b) -> a != b } ?: return 0
    return difference.first.compareTo(difference.second)
}

fun SelfUpdate.isNewerThan(installed: String): Boolean = (compareToInstalled(installed) ?: 0) > 0

/** Never use Api's client here: it proactively attaches the user's Firebase bearer token. */
suspend fun checkForSelfUpdate(): UpdateCheckResult = withContext(Dispatchers.IO) {
    checkForSelfUpdate(currentAppBuildInfo().versionName) {
        val url = URL("https://api.github.com/repos/Commit451/Drebin451/releases/latest")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Drebin451-Android")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("No release")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}

internal suspend fun checkForSelfUpdate(
    installed: String,
    fetch: suspend () -> String,
): UpdateCheckResult {
    val release = try {
        json.decodeFromString<Release>(fetch())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return UpdateCheckResult.Failed
    }
    if (release.draft || release.prerelease) return UpdateCheckResult.Failed
    val apk = release.assets.firstOrNull { it.name == DREBIN451_APK_RELEASE_ASSET_NAME }
        ?: return UpdateCheckResult.Failed
    if (apk.state != "uploaded" || apk.size <= 0) return UpdateCheckResult.Failed
    val digest = apk.digest?.takeIf(sha256Digest::matches) ?: return UpdateCheckResult.Failed
    val update = SelfUpdate(release.tag.removePrefix("v"), digest.removePrefix("sha256:"))
    val comparison = update.compareToInstalled(installed) ?: return UpdateCheckResult.Failed
    return if (comparison > 0) UpdateCheckResult.Available(update) else UpdateCheckResult.UpToDate
}
