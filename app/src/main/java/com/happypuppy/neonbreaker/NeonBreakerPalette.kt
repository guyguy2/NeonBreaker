package com.happypuppy.neonbreaker

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Single source of truth for Neon Breaker Option A dark-first palette tokens and WCAG contrast math.
 * Pure Kotlin (zero android.* or com.badlogic.gdx.* imports) so contrast guards run on the JVM.
 */
object NeonBreakerPalette {
    // Surface & backdrop tokens
    const val BG_CANVAS = 0x0B1020
    const val SURFACE_HUD = 0x11182C
    const val SURFACE_ELEVATED = 0x18223D
    const val SURFACE_DISABLED = 0x141C30
    const val SCRIM = 0x070B16

    // Borders
    const val BORDER_SUBTLE = 0x2B3A5C
    const val BORDER_INTERACTIVE = 0x58709E

    // Text
    const val TEXT_PRIMARY = 0xF8FAFC
    const val TEXT_SECONDARY = 0x94A3B8
    const val TEXT_ON_PRIMARY_BUTTON = 0xFFFFFF
    const val TEXT_ON_GOLD_BRICK = 0x0B1020
    const val TEXT_ON_BRIGHT_BADGE = 0x0B1020

    // Accents & interactive fills
    const val ACCENT_PRIMARY = 0x22D3EE
    const val BUTTON_PRIMARY = 0x0E7490 // >= 5.3:1 contrast with white label (WCAG AA)
    const val ACCENT_SUCCESS = 0x34D399
    const val ACCENT_DANGER = 0xFB7185
    const val BUTTON_DANGER_FILL = 0x4C1D2D
    const val ACCENT_GOLD = 0xFDE047

    // Special bricks & power-up capsules (>= 7:1 contrast with TEXT_ON_BRIGHT_BADGE, >= 5.8:1 on HUD surfaces)
    const val BRICK_EXPLOSIVE = 0xFB923C
    const val POWERUP_EXPAND = 0x34D399
    const val POWERUP_LASER = 0xFB7185
    const val POWERUP_PIERCE = 0xE879F9
    const val POWERUP_SHIELD = 0x67E8F9
    const val POWERUP_EXTRA_LIFE = 0xA3E635

    // Splash progress track
    const val SPLASH_TRACK = 0x1C2947

    fun relativeLuminance(rgb: Int): Double {
        val r = linearizeChannel(((rgb shr 16) and 0xFF) / 255.0)
        val g = linearizeChannel(((rgb shr 8) and 0xFF) / 255.0)
        val b = linearizeChannel((rgb and 0xFF) / 255.0)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun contrastRatio(foregroundRgb: Int, backgroundRgb: Int): Double {
        val l1 = relativeLuminance(foregroundRgb)
        val l2 = relativeLuminance(backgroundRgb)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun linearizeChannel(channel: Double): Double =
        if (channel <= 0.03928) {
            channel / 12.92
        } else {
            ((channel + 0.055) / 1.055).pow(2.4)
        }
}
