package com.commit451.drebin451.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.PlatformContext
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest

internal fun appIconRequest(
    context: PlatformContext,
    imageUrl: String,
    sharePreview: Boolean,
): ImageRequest = ImageRequest.Builder(context)
    .data(imageUrl)
    .apply {
        // Preview URLs aren't versioned and can be revoked. Don't reuse even an existing hit.
        if (sharePreview) memoryCachePolicy(CachePolicy.DISABLED)
        configurePlatformIcon(sharePreview)
    }
    .build()

internal expect fun ImageRequest.Builder.configurePlatformIcon(sharePreview: Boolean)

/** Owner-selected or extracted icon. Use a neutral tile for projects without an image. */
@Composable
fun AppIcon(
    imageUrl: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    sharePreview: Boolean = false,
) {
    val iconModifier = modifier
        .size(size)
        .clip(RoundedCornerShape(size / 4))

    if (imageUrl.isBlank()) {
        Box(
            modifier = iconModifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(size / 2),
            )
        }
    } else {
        val context = LocalPlatformContext.current
        val request = remember(context, imageUrl, sharePreview) {
            appIconRequest(context, imageUrl, sharePreview)
        }
        val source = if (sharePreview) null else LocalIconPaletteSource.current
        AsyncImage(
            model = request,
            onSuccess = { source?.onLoaded(it.result.request.data, it.painter) },
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = iconModifier,
        )
    }
}
