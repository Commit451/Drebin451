package com.commit451.drebin451.update

import com.commit451.drebin451.appinfo.currentAppBuildInfo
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

fun SelfUpdate.isNewerThan(installed: String): Boolean {
    val current = installed.removeSuffix("-dev").versionParts() ?: return false
    val candidate = version.versionParts() ?: return false
    val difference = candidate.zip(current).firstOrNull { (a, b) -> a != b } ?: return false
    return difference.first > difference.second
}

/** Never use Api's client here: it proactively attaches the user's Firebase bearer token. */
suspend fun checkForSelfUpdate(lastNotified: String?): SelfUpdate? = withContext(Dispatchers.IO) {
    checkForSelfUpdate(currentAppBuildInfo().versionName, lastNotified) {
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
    lastNotified: String? = null,
    fetch: suspend () -> String,
): SelfUpdate? {
    val release = try {
        json.decodeFromString<Release>(fetch())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Offline, blocked, rate limited or malformed: try again on the next UI launch.
        return null
    }
    if (release.draft || release.prerelease) return null
    val version = release.tag.removePrefix("v")
    if (version == lastNotified) return null
    val apk = release.assets.firstOrNull { it.name == "Drebin451.apk" } ?: return null
    if (apk.state != "uploaded" || apk.size <= 0) return null
    val digest = apk.digest?.takeIf(sha256Digest::matches) ?: return null
    return SelfUpdate(version, digest.removePrefix("sha256:")).takeIf { it.isNewerThan(installed) }
}
