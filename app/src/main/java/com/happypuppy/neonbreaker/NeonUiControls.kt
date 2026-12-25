package com.happypuppy.neonbreaker

/**
 * Pure-Kotlin icon control registry for Neon Breaker (zero libGDX / Android imports).
 * Aligns with games/common_ui/STANDARDS.md Section 2.4 for JVM touch-target and tier verification.
 */
enum class ControlPresentationTier {
    ICON_ONLY,
    ICON_AND_LABEL,
}

data class IconControlSpec(
    val id: String,
    val contentDescription: String,
    val tier: ControlPresentationTier,
    val minSize: Float = MenuUiController.MIN_TOUCH_TARGET_WORLD,
)

object NeonUiControls {
    const val MIN_TOUCH_TARGET: Float = MenuUiController.MIN_TOUCH_TARGET_WORLD
    const val MIN_CONTROL_GAP: Float = MenuUiController.MIN_BUTTON_SPACING_WORLD

    val HUD_PAUSE = IconControlSpec("hud_pause", "Pause or resume game", ControlPresentationTier.ICON_ONLY)

    val TITLE_SETTINGS = IconControlSpec("title_settings", "Open settings", ControlPresentationTier.ICON_AND_LABEL)
    val TITLE_ABOUT = IconControlSpec("title_about", "About Neon Breaker", ControlPresentationTier.ICON_AND_LABEL)

    val PAUSE_RESTART = IconControlSpec("pause_restart", "Restart game", ControlPresentationTier.ICON_AND_LABEL)
    val PAUSE_SETTINGS = IconControlSpec("pause_settings", "Open settings", ControlPresentationTier.ICON_AND_LABEL)
    val PAUSE_MAIN_MENU = IconControlSpec("pause_main_menu", "Return to main menu", ControlPresentationTier.ICON_AND_LABEL)

    val GAME_OVER_MAIN_MENU = IconControlSpec("game_over_main_menu", "Return to main menu", ControlPresentationTier.ICON_AND_LABEL)

    val SETTINGS_CLOSE = IconControlSpec("settings_close", "Close settings", ControlPresentationTier.ICON_ONLY)
    val SETTINGS_SOUND = IconControlSpec("settings_sound", "Toggle sound effects", ControlPresentationTier.ICON_AND_LABEL)
    val SETTINGS_HAPTICS = IconControlSpec("settings_haptics", "Toggle haptics", ControlPresentationTier.ICON_AND_LABEL)
    val SETTINGS_MOTION = IconControlSpec("settings_motion", "Toggle reduced motion", ControlPresentationTier.ICON_AND_LABEL)
    val SETTINGS_ABOUT = IconControlSpec("settings_about", "About and links", ControlPresentationTier.ICON_AND_LABEL)

    val ABOUT_CLOSE = IconControlSpec("about_close", "Close about", ControlPresentationTier.ICON_ONLY)

    val ALL: List<IconControlSpec> = listOf(
        HUD_PAUSE,
        TITLE_SETTINGS,
        TITLE_ABOUT,
        PAUSE_RESTART,
        PAUSE_SETTINGS,
        PAUSE_MAIN_MENU,
        GAME_OVER_MAIN_MENU,
        SETTINGS_CLOSE,
        SETTINGS_SOUND,
        SETTINGS_HAPTICS,
        SETTINGS_MOTION,
        SETTINGS_ABOUT,
        ABOUT_CLOSE,
    )
}
