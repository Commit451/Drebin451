package com.commit451.drebin451.push

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.drawable.toBitmap
import coil3.SingletonImageLoader
import coil3.request.SuccessResult
import coil3.size.Scale
import coil3.toBitmap
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.app.shared.R
import com.commit451.drebin451.model.App
import com.commit451.drebin451.ui.appIconRequest
import com.commit451.drebin451.ui.displayName
import com.commit451.drebin451.ui.projectIconInitial
import kotlinx.coroutines.withTimeoutOrNull

// Keep the bitmap sent to System UI small even when Coil has a larger image cached.
private const val ICON_PX = 144

/** Use the versioned project image and the same cache as the project list, without a bearer token. */
suspend fun Context.releaseIcon(app: App): Bitmap? {
    val url = app.imageUrl
    if (url.startsWith("${Api.baseUrl}/apps/${app.id}/icon?v=")) {
        val icon = withTimeoutOrNull(1_500) {
            val request = appIconRequest(applicationContext, url, sharePreview = false).newBuilder()
                .size(ICON_PX).scale(Scale.FIT).build()
            val result = SingletonImageLoader.get(applicationContext).execute(request) as? SuccessResult
            result?.image?.toBitmap()?.fitProjectIcon()
        }
        if (icon != null) return icon
    }
    val initial = projectIconInitial(app.displayName)
    val drawable = if (initial == null) R.drawable.project_other else initials[initial - 'a']
    return getDrawable(drawable)?.toBitmap(ICON_PX, ICON_PX)
}

/** Fit without stretching or cropping, then match AppIcon's quarter-radius corners. */
private fun Bitmap.fitProjectIcon(): Bitmap {
    val square = RectF(0f, 0f, ICON_PX.toFloat(), ICON_PX.toFloat())
    val fit = Matrix().apply {
        setRectToRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), square, Matrix.ScaleToFit.CENTER)
    }
    val result = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
    Canvas(result).apply {
        clipPath(Path().apply { addRoundRect(square, ICON_PX / 4f, ICON_PX / 4f, Path.Direction.CW) })
        drawBitmap(this@fitProjectIcon, fit, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return result
}

// Static resource references keep the initials in resource-shrunk release builds.
private val initials = intArrayOf(
    R.drawable.project_a, R.drawable.project_b, R.drawable.project_c, R.drawable.project_d,
    R.drawable.project_e, R.drawable.project_f, R.drawable.project_g, R.drawable.project_h,
    R.drawable.project_i, R.drawable.project_j, R.drawable.project_k, R.drawable.project_l,
    R.drawable.project_m, R.drawable.project_n, R.drawable.project_o, R.drawable.project_p,
    R.drawable.project_q, R.drawable.project_r, R.drawable.project_s, R.drawable.project_t,
    R.drawable.project_u, R.drawable.project_v, R.drawable.project_w, R.drawable.project_x,
    R.drawable.project_y, R.drawable.project_z,
)
