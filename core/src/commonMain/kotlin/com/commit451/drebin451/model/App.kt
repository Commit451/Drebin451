package com.commit451.drebin451.model

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/** One owner's project, identified by a user-chosen [projectId], independent of its files. */
@Serializable
data class App(
    val id: String = "",
    @Required val projectId: String = "",
    val ownerUserId: String = "",
    val ownerName: String = "",
    val label: String = "",
    val latestVersionName: String = "",
    val versionCount: Int = 0,
    val imageUrl: String = "",
    /** Public share token; unlike an app ID it is unguessable and rotatable. */
    @Required val shareId: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    /** Scope shared access to this instance, not to a reusable user-chosen project ID. */
    @Transient val instanceId: String = "",
    @Transient val iconStoragePath: String = "",
    /** An explicit removal must not be undone by automatic icon extraction. */
    @Transient val iconRemoved: Boolean = false,
)
