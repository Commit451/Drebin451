package com.commit451.drebin451.ui

import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware

internal actual fun ImageRequest.Builder.configurePlatformIcon(sharePreview: Boolean) {
    if (sharePreview) {
        diskCachePolicy(CachePolicy.DISABLED)
    } else {
        // KMPalette draws the displayed icon onto a software canvas. Keep cached icons
        // readable too, so opening a project can reuse the bitmap from the home list.
        allowHardware(false)
    }
}
