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

        // Special brick & power-up badge labels (dark ink on bright neon fills)
        assertTextContrast("TEXT_ON_BRIGHT_BADGE on BRICK_EXPLOSIVE", NeonBreakerPalette.TEXT_ON_BRIGHT_BADGE, NeonBreakerPalette.BRICK_EXPLOSIVE, minRatio = 7.0)
        assertTextContrast("TEXT_ON_BRIGHT_BADGE on POWERUP_EXPAND", NeonBreakerPalette.TEXT_ON_BRIGHT_BADGE, NeonBreakerPalette.POWERUP_EXPAND, minRatio = 7.0)
        assertTextContrast("TEXT_ON_BRIGHT_BADGE on POWERUP_LASER", NeonBreakerPalette.TEXT_ON_BRIGHT_BADGE, NeonBreakerPalette.POWERUP_LASER, minRatio = 7.0)
        assertTextContrast("TEXT_ON_BRIGHT_BADGE on POWERUP_PIERCE", NeonBreakerPalette.TEXT_ON_BRIGHT_BADGE, NeonBreakerPalette.POWERUP_PIERCE, minRatio = 7.0)
        assertTextContrast("TEXT_ON_BRIGHT_BADGE on POWERUP_SHIELD", NeonBreakerPalette.TEXT_ON_BRIGHT_BADGE, NeonBreakerPalette.POWERUP_SHIELD, minRatio = 7.0)
        assertTextContrast("TEXT_ON_BRIGHT_BADGE on POWERUP_EXTRA_LIFE", NeonBreakerPalette.TEXT_ON_BRIGHT_BADGE, NeonBreakerPalette.POWERUP_EXTRA_LIFE, minRatio = 7.0)

        // Active buff HUD chip text on elevated HUD chip fill
        assertTextContrast("POWERUP_EXPAND on SURFACE_ELEVATED", NeonBreakerPalette.POWERUP_EXPAND, NeonBreakerPalette.SURFACE_ELEVATED)
        assertTextContrast("POWERUP_LASER on SURFACE_ELEVATED", NeonBreakerPalette.POWERUP_LASER, NeonBreakerPalette.SURFACE_ELEVATED)
        assertTextContrast("POWERUP_PIERCE on SURFACE_ELEVATED", NeonBreakerPalette.POWERUP_PIERCE, NeonBreakerPalette.SURFACE_ELEVATED)
        assertTextContrast("POWERUP_SHIELD on SURFACE_ELEVATED", NeonBreakerPalette.POWERUP_SHIELD, NeonBreakerPalette.SURFACE_ELEVATED)
        assertTextContrast("POWERUP_EXTRA_LIFE on SURFACE_HUD", NeonBreakerPalette.POWERUP_EXTRA_LIFE, NeonBreakerPalette.SURFACE_HUD)
        assertTextContrast("BRICK_EXPLOSIVE on BG_CANVAS", NeonBreakerPalette.BRICK_EXPLOSIVE, NeonBreakerPalette.BG_CANVAS)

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
        assertUiContrast("BRICK_EXPLOSIVE on BG_CANVAS", NeonBreakerPalette.BRICK_EXPLOSIVE, NeonBreakerPalette.BG_CANVAS)
        assertUiContrast("POWERUP_EXPAND on BG_CANVAS", NeonBreakerPalette.POWERUP_EXPAND, NeonBreakerPalette.BG_CANVAS)
        assertUiContrast("POWERUP_LASER on BG_CANVAS", NeonBreakerPalette.POWERUP_LASER, NeonBreakerPalette.BG_CANVAS)
        assertUiContrast("POWERUP_PIERCE on BG_CANVAS", NeonBreakerPalette.POWERUP_PIERCE, NeonBreakerPalette.BG_CANVAS)
        assertUiContrast("POWERUP_SHIELD on BG_CANVAS", NeonBreakerPalette.POWERUP_SHIELD, NeonBreakerPalette.BG_CANVAS)
        assertUiContrast("POWERUP_EXTRA_LIFE on BG_CANVAS", NeonBreakerPalette.POWERUP_EXTRA_LIFE, NeonBreakerPalette.BG_CANVAS)
    }
}
