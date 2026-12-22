package com.commit451.drebin451.share

import kotlinx.serialization.Serializable

/** A public share link target, identified by a random share id. */
@Serializable
sealed interface ShareTarget : DeepLinkTarget {
    val shareId: String

    val path: String
        get() = when (this) {
            is App -> ShareLinks.appUrl(shareId)
            is Release -> ShareLinks.releaseUrl(shareId, versionId)
        }.removePrefix(ShareLinks.BASE)

    @Serializable
    data class App(override val shareId: String) : ShareTarget

    @Serializable
    data class Release(override val shareId: String, val versionId: String) : ShareTarget
}
