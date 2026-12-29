package com.commit451.drebin451.ui

import drebin451.app.shared.generated.resources.Res
import drebin451.app.shared.generated.resources.allDrawableResources
import drebin451.app.shared.generated.resources.project_other
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppIconTest {
    @Test
    fun everyInitialHasItsOwnDrawableRegardlessOfCase() {
        for (letter in 'a'..'z') {
            val icon = Res.allDrawableResources.getValue("project_$letter")
            assertEquals(icon, projectIconFallback("", "${letter}ab"))
            assertEquals(icon, projectIconFallback("  ", "  ${letter.uppercaseChar()}ab"))
        }
    }

    @Test
    fun nonLettersAndNonAsciiInitialsUseTheFolderWithoutScanningAhead() {
        for (name in listOf("", "   ", "451 Labs", " #nightly", "🎮 Arcade", "Écho", "東京", "ıstanbul")) {
            assertEquals(Res.drawable.project_other, projectIconFallback("", name), name)
        }
    }

    @Test
    fun existingImagesAlwaysTakePrecedence() {
        assertNull(projectIconFallback("https://example.com/icon", "Arcade"))
        assertNull(projectIconFallback("https://example.com/icon", "451 Labs"))
    }
}
