package com.commit451.drebin451.model

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * One owner's project and its builds. [applicationId] is an Android package name or a
 * namespaced project ID for other files. Share links are independent of filenames.
 *
 * Persisted in Firestore (collection `apps`, keyed by [id] = `"$ownerUserId:$applicationId"`)
 * and returned to clients from the `/v1/apps` endpoints. Metadata comes from the Android
 * manifest or the upload request. [versionCount] and [updatedAt] track the history. All
 * fields default so Firestore's `toObject(App::class.java)` can instantiate it.
 */
@Serializable
data class App(
    val id: String = "",
    val applicationId: String = "",
    val ownerUserId: String = "",
    val ownerName: String = "",
    val label: String = "",
    val latestVersionName: String = "",
    val latestVersionCode: Long = 0,
    val versionCount: Int = 0,
    /**
     * Public, cache-keyed URL for an owner-selected icon or an extracted launcher icon.
     */
    val imageUrl: String = "",
    /**
     * Random, URL-safe token used in the app's public share URL (`/app/{shareId}`). This is generated
     * once by the server and intentionally does not expose the stable Firestore app id. It is required
     * in API JSON; the default exists only for Firestore's no-arg mapper.
     */
    @Required
    val shareId: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** Private B2 key; older APK rows use a deterministic path instead. */
    @Transient val iconStoragePath: String = "",
    /** An explicit removal must not be undone by the next automatic APK icon extraction. */
    @Transient val iconRemoved: Boolean = false,
)
