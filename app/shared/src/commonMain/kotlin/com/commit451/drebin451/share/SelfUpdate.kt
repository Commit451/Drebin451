package com.commit451.drebin451.share

import com.commit451.drebin451.appinfo.currentAppBuildInfo
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import kotlinx.serialization.Serializable

/** Created only for a private update notification, never by the public link parser. */
@Serializable
data class SelfUpdate(val version: String, val sha256: String) : DeepLinkTarget {
    internal fun selectBuild(
        app: App,
        versions: List<AppVersion>,
        installedCode: Int = currentAppBuildInfo().versionCode,
    ): AppVersion? {
        if (app.shareId != SHARE_ID || app.applicationId != PACKAGE_NAME) return null
        return versions.firstOrNull {
            it.appId == app.id && it.applicationId == PACKAGE_NAME && it.id.isNotBlank() &&
                    it.versionName == version && it.versionCode > installedCode
        }
    }

    companion object {
        const val SHARE_ID = "37D7ClYh4H7HXgyN70bedpdB"
        const val PACKAGE_NAME = "com.commit451.drebin451"
    }
}
