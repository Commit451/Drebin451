package com.commit451.drebin451.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import drebin451.app.shared.generated.resources.Res
import drebin451.app.shared.generated.resources.allDrawableResources
import drebin451.app.shared.generated.resources.project_other
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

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

internal fun projectIconInitial(projectName: String): Char? = projectName.firstOrNull { !it.isWhitespace() }
    ?.takeIf { it in 'A'..'Z' || it in 'a'..'z' }
    ?.lowercaseChar()

/** Never replace an owner-selected or APK-supplied icon with a generated one. */
internal fun projectIconFallback(imageUrl: String, projectName: String): DrawableResource? {
    if (imageUrl.isNotBlank()) return null
    val initial = projectIconInitial(projectName) ?: return Res.drawable.project_other
    return Res.allDrawableResources.getValue("project_$initial")
}

@Composable
fun AppIcon(
    imageUrl: String,
    projectName: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    sharePreview: Boolean = false,
) {
    val iconModifier = modifier
        .size(size)
        .clip(RoundedCornerShape(size / 4))

    val fallback = projectIconFallback(imageUrl, projectName)
    if (fallback != null) {
        Image(
            painter = painterResource(fallback),
            contentDescription = contentDescription,
            modifier = iconModifier,
        )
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
