package com.commit451.drebin451.ui

import coil3.request.ImageRequest

internal actual fun ImageRequest.Builder.configurePlatformIcon(sharePreview: Boolean) {
    // Wasm has no Coil disk cache. The browser honors the server's no-store response;
    // disabling disk reads here would add a Cache-Control request header and trigger CORS.
}
