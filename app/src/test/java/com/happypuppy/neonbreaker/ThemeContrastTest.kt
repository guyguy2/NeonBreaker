package com.happypuppy.neonbreaker

import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    private fun assertTextContrast(name: String, fg: Int, bg: Int, minRatio: Double = 4.5) {
        val ratio = NeonBreakerPalette.contrastRatio(fg, bg)
        assertTrue(
            "$name contrast ratio %.2f:1 is below WCAG AA %.1f:1 (fg=#%06X, bg=#%06X)"
                .format(ratio, minRatio, fg, bg),
            ratio >= minRatio,
        )
    }

    private fun assertUiContrast(name: String, fg: Int, bg: Int, minRatio: Double = 3.0) {
        val ratio = NeonBreakerPalette.contrastRatio(fg, bg)
        assertTrue(
            "$name UI contrast ratio %.2f:1 is below WCAG %.1f:1 (fg=#%06X, bg=#%06X)"
                .format(ratio, minRatio, fg, bg),
            ratio >= minRatio,
        )
    }

    @Test
    fun allTextPairsMeetWcagAaMinimum() {
        // Primary & secondary text on HUD / modal card surface
        assertTextContrast("TEXT_PRIMARY on SURFACE_HUD", NeonBreakerPalette.TEXT_PRIMARY, NeonBreakerPalette.SURFACE_HUD)
        assertTextContrast("TEXT_SECONDARY on SURFACE_HUD", NeonBreakerPalette.TEXT_SECONDARY, NeonBreakerPalette.SURFACE_HUD)

        // Text on elevated buttons & stats cards
        assertTextContrast("TEXT_PRIMARY on SURFACE_ELEVATED", NeonBreakerPalette.TEXT_PRIMARY, NeonBreakerPalette.SURFACE_ELEVATED)
        assertTextContrast("TEXT_SECONDARY on SURFACE_ELEVATED", NeonBreakerPalette.TEXT_SECONDARY, NeonBreakerPalette.SURFACE_ELEVATED)

        // Disabled button label
        assertTextContrast("TEXT_SECONDARY on SURFACE_DISABLED", NeonBreakerPalette.TEXT_SECONDARY, NeonBreakerPalette.SURFACE_DISABLED)

        // Primary CTA button (white text on cyan CTA fill)
        assertTextContrast("TEXT_ON_PRIMARY_BUTTON on BUTTON_PRIMARY", NeonBreakerPalette.TEXT_ON_PRIMARY_BUTTON, NeonBreakerPalette.BUTTON_PRIMARY)

        // Destructive Reset button
        assertTextContrast("TEXT_PRIMARY on BUTTON_DANGER_FILL", NeonBreakerPalette.TEXT_PRIMARY, NeonBreakerPalette.BUTTON_DANGER_FILL)

        // Semantic HUD & overlay accents on HUD / elevated surfaces
        assertTextContrast("ACCENT_PRIMARY on SURFACE_HUD", NeonBreakerPalette.ACCENT_PRIMARY, NeonBreakerPalette.SURFACE_HUD)
        assertTextContrast("ACCENT_SUCCESS on SURFACE_HUD", NeonBreakerPalette.ACCENT_SUCCESS, NeonBreakerPalette.SURFACE_HUD)
        assertTextContrast("ACCENT_SUCCESS on SURFACE_ELEVATED", NeonBreakerPalette.ACCENT_SUCCESS, NeonBreakerPalette.SURFACE_ELEVATED)
        assertTextContrast("ACCENT_DANGER on SURFACE_HUD", NeonBreakerPalette.ACCENT_DANGER, NeonBreakerPalette.SURFACE_HUD)
        assertTextContrast("ACCENT_GOLD on SURFACE_ELEVATED", NeonBreakerPalette.ACCENT_GOLD, NeonBreakerPalette.SURFACE_ELEVATED)

        // Multiball "+2" label on golden brick fill
        assertTextContrast("TEXT_ON_GOLD_BRICK on ACCENT_GOLD", NeonBreakerPalette.TEXT_ON_GOLD_BRICK, NeonBreakerPalette.ACCENT_GOLD, minRatio = 7.0)

        // Startup intro text on canvas background
        assertTextContrast("TEXT_PRIMARY on BG_CANVAS", NeonBreakerPalette.TEXT_PRIMARY, NeonBreakerPalette.BG_CANVAS)
        assertTextContrast("TEXT_SECONDARY on BG_CANVAS", NeonBreakerPalette.TEXT_SECONDARY, NeonBreakerPalette.BG_CANVAS)
        assertTextContrast("ACCENT_PRIMARY on BG_CANVAS", NeonBreakerPalette.ACCENT_PRIMARY, NeonBreakerPalette.BG_CANVAS)
    }

    @Test
    fun interactiveBordersAndAccentsMeetWcagNonTextContrast() {
        assertUiContrast("BORDER_INTERACTIVE on SURFACE_HUD", NeonBreakerPalette.BORDER_INTERACTIVE, NeonBreakerPalette.SURFACE_HUD)
        assertUiContrast("ACCENT_PRIMARY on SURFACE_HUD", NeonBreakerPalette.ACCENT_PRIMARY, NeonBreakerPalette.SURFACE_HUD)
        assertUiContrast("ACCENT_DANGER on SURFACE_HUD", NeonBreakerPalette.ACCENT_DANGER, NeonBreakerPalette.SURFACE_HUD)
        assertUiContrast("ACCENT_SUCCESS on SURFACE_HUD", NeonBreakerPalette.ACCENT_SUCCESS, NeonBreakerPalette.SURFACE_HUD)
        assertUiContrast("ACCENT_PRIMARY on BG_CANVAS", NeonBreakerPalette.ACCENT_PRIMARY, NeonBreakerPalette.BG_CANVAS)
    }
}
