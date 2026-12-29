package com.commit451.drebin451.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertSame

class IconPaletteSourceTest {
    private val url = "https://example.com/apps/project/icon?v=2"
    private val displayed = ColorPainter(Color.Blue)

    @Test
    fun ignoresOldVersionsAndOtherProjectsDuringNavigation() {
        val source = IconPaletteSource(url)
        source.onLoaded("https://example.com/apps/project/icon?v=1", displayed)
        source.onLoaded("https://example.com/apps/other/icon?v=2", displayed)
        assertNull(source.painter)
    }

    @Test
    fun sharesTheFirstDisplayedPainterAcrossScreensForTheSameVersion() {
        val source = IconPaletteSource(url)
        source.onLoaded(url, displayed)
        source.onLoaded(url, ColorPainter(Color.Red))
        assertSame(displayed, source.painter)
    }
}
