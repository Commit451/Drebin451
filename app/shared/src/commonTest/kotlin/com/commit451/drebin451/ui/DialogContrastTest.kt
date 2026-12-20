package com.commit451.drebin451.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DialogContrastTest {
    private val dark = drebinColorScheme(darkTheme = true)
    private val light = drebinColorScheme(darkTheme = false)

    // Sampled from the PostHaste delete confirmation in dark mode.
    private val postHaste = dark.copy(
        surfaceContainerHigh = Color(0xff7a7475),
        primary = Color(0xff9d8051),
    )

    @Test
    fun deleteDialog_isReadableWithMutedIconColors() {
        assertReadable(postHaste)
    }

    @Test
    fun dialog_isReadableWithoutAnIcon() {
        assertReadable(dark)
        assertReadable(light)
    }

    @Test
    fun dialog_handlesMatchingAccentAndSurfaceColors() {
        for (scheme in listOf(dark, light)) {
            for (color in listOf(Color.Black, Color.Gray, Color.White, Color.Yellow, Color.Blue)) {
                assertReadable(scheme.copy(surfaceContainerHigh = color, primary = color))
            }
        }
    }

    @Test
    fun dialog_keepsAnAlreadyReadablePalette() {
        val dialog = dark.dialogColorScheme()
        assertEquals(dark.surfaceContainerHigh, dialog.surfaceContainerHigh)
        assertEquals(dark.primary, dialog.primary)
        assertEquals(dark.onSurface, dialog.onSurface)
        assertEquals(dark.onSurfaceVariant, dialog.onSurfaceVariant)
    }

    @Test
    fun dialog_isReadableWhileTheIconPaletteAnimates() {
        for (step in 0..20) {
            val progress = step / 20f
            assertReadable(
                dark.copy(
                    surfaceContainerHigh = lerp(dark.surfaceContainerHigh, postHaste.surfaceContainerHigh, progress),
                    primary = lerp(dark.primary, postHaste.primary, progress),
                ),
            )
        }
    }

    private fun assertReadable(scheme: ColorScheme) {
        val dialog = scheme.dialogColorScheme()
        val background = dialog.surfaceContainerHigh.luminance()
        val ratios = mapOf(
            "title" to dialog.onSurface,
            "body" to dialog.onSurfaceVariant,
            "action" to dialog.primary,
            "error" to dialog.error,
        ).mapValues { (_, color) ->
            val foreground = color.luminance()
            (maxOf(background, foreground) + 0.05f) / (minOf(background, foreground) + 0.05f)
        }
        assertTrue(ratios.values.all { it >= 4.5f }, "Dialog contrast: $ratios")
    }
}
