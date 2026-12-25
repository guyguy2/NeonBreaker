package com.happypuppy.neonbreaker

enum class OverlayScreen {
    NONE,
    SETTINGS,
    ABOUT,
    CONFIRM_RESET_SCORE,
}

sealed class MenuAction {
    data object None : MenuAction()
    data object StartPlay : MenuAction()
    data object TogglePause : MenuAction()
    data object ResumePlay : MenuAction()
    data object RestartGame : MenuAction()
    data object ReturnToTitle : MenuAction()
    data object ToggleSound : MenuAction()
    data object ToggleHaptics : MenuAction()
    data object ToggleReducedMotion : MenuAction()
    data object ResetHighScore : MenuAction()
    data object RateApp : MenuAction()
    data object ShareApp : MenuAction()
    data object OpenPrivacyPolicy : MenuAction()
}

data class BackKeyResult(
    val consumed: Boolean,
    val action: MenuAction = MenuAction.None,
)

/**
 * Pure-Kotlin typography scale tokens calibrated for the 36px `arcade_ui.fnt` atlas in a
 * 540x960 logical portrait world (`eqSp ~= 27.47 * scale` on a 412dp phone). Every scale stays
 * `<= 1.00f` so all glyphs render via crisp downsampling rather than upscaling.
 */
object UiTypography {
    /** Nominal font em-size (`size=36`) of `arcade_ui.fnt` in atlas pixels. */
    const val ARCADE_FONT_EM_SIZE = 36f

    /** `arcade_ui.fnt` capital ink height (`capHeight`) in atlas pixels. */
    const val ARCADE_FONT_CAP_HEIGHT = 27f

    /** `arcade_ui.fnt` descender depth below the cap baseline (`-descent`) in atlas pixels. */
    const val ARCADE_FONT_DESCENT = 8f

    /** Maximum allowed scale factor so glyphs always downsample crisply from the 36px atlas. */
    const val MAX_SCALE = 1.00f

    // Titles & banners (0.68 - 0.84 -> 18.7 - 23.0 sp)
    const val SPLASH_TITLE = 0.84f
    const val WAVE_BANNER = 0.84f
    const val TITLE_HEADER = 0.80f
    const val MODAL_TITLE_LARGE = 0.78f
    const val SETTINGS_TITLE = 0.74f
    const val ABOUT_APP_TITLE = 0.72f
    const val MODAL_TITLE_COMPACT = 0.68f

    // Primary CTAs (0.56 - 0.62 -> 15.4 - 17.0 sp)
    const val PRIMARY_CTA_HERO = 0.62f
    const val PRIMARY_CTA_RESUME = 0.60f
    const val PRIMARY_CTA = 0.58f

    // Settings & Menu buttons (0.50 - 0.54 -> 13.7 - 14.8 sp)
    const val MENU_BUTTON = 0.52f
    const val SETTINGS_TOGGLE_BUTTON = 0.50f

    // Subtitles, body, section headers, trust pill, URL, hints (0.42 - 0.46 -> 11.5 - 12.6 sp)
    const val SPLASH_SUBTITLE = 0.46f
    const val SPLASH_HINT = 0.44f
    const val BODY_EMPHASIS = 0.46f
    const val BODY_SUBTITLE = 0.44f
    const val BODY_COMPACT = 0.42f

    // Active gameplay HUD (0.40 - 0.54 -> 11.0 - 14.8 sp)
    const val HUD_SCORE = 0.54f
    const val HUD_PAUSE_BUTTON = 0.50f
    const val HUD_META = 0.46f
    const val HUD_BUFF_CHIP = 0.42f

    // Playfield diegetic badges & floating popups
    const val POPUP_TEXT = 0.46f
    const val BRICK_BADGE_SHORT = 0.44f
    const val BRICK_BADGE_WIDE = 0.38f
    const val CAPSULE_BADGE_SHORT = 0.40f
    const val CAPSULE_BADGE_SHIELD = 0.36f
    const val CAPSULE_BADGE_WIDE = 0.34f

    fun allScales(): Map<String, Float> = mapOf(
        "SPLASH_TITLE" to SPLASH_TITLE,
        "WAVE_BANNER" to WAVE_BANNER,
        "TITLE_HEADER" to TITLE_HEADER,
        "MODAL_TITLE_LARGE" to MODAL_TITLE_LARGE,
        "SETTINGS_TITLE" to SETTINGS_TITLE,
        "ABOUT_APP_TITLE" to ABOUT_APP_TITLE,
        "MODAL_TITLE_COMPACT" to MODAL_TITLE_COMPACT,
        "PRIMARY_CTA_HERO" to PRIMARY_CTA_HERO,
        "PRIMARY_CTA_RESUME" to PRIMARY_CTA_RESUME,
        "PRIMARY_CTA" to PRIMARY_CTA,
        "MENU_BUTTON" to MENU_BUTTON,
        "SETTINGS_TOGGLE_BUTTON" to SETTINGS_TOGGLE_BUTTON,
        "SPLASH_SUBTITLE" to SPLASH_SUBTITLE,
        "SPLASH_HINT" to SPLASH_HINT,
        "BODY_EMPHASIS" to BODY_EMPHASIS,
        "BODY_SUBTITLE" to BODY_SUBTITLE,
        "BODY_COMPACT" to BODY_COMPACT,
        "HUD_SCORE" to HUD_SCORE,
        "HUD_PAUSE_BUTTON" to HUD_PAUSE_BUTTON,
        "HUD_META" to HUD_META,
        "HUD_BUFF_CHIP" to HUD_BUFF_CHIP,
        "POPUP_TEXT" to POPUP_TEXT,
        "BRICK_BADGE_SHORT" to BRICK_BADGE_SHORT,
        "BRICK_BADGE_WIDE" to BRICK_BADGE_WIDE,
        "CAPSULE_BADGE_SHORT" to CAPSULE_BADGE_SHORT,
        "CAPSULE_BADGE_SHIELD" to CAPSULE_BADGE_SHIELD,
        "CAPSULE_BADGE_WIDE" to CAPSULE_BADGE_WIDE,
    )
}

/**
 * Pure-Kotlin menu/modal layout geometry and navigation controller in 540x960 Y-up world coords.
 * Zero Android or libGDX imports so all navigation and hit-target invariants run on the JVM.
 */
class MenuUiController {
    var overlay: OverlayScreen = OverlayScreen.NONE
        private set

    private var aboutReturnTarget: OverlayScreen = OverlayScreen.NONE

    fun isModalBlockingGameplay(gameState: GameState): Boolean =
        overlay != OverlayScreen.NONE || gameState != GameState.PLAYING

    fun closeAllOverlays() {
        overlay = OverlayScreen.NONE
        aboutReturnTarget = OverlayScreen.NONE
    }

    fun handleTap(
        gameState: GameState,
        x: Float,
        y: Float,
        highScore: Int,
        bestCombo: Int = 0,
        minHitSizeWorld: Float = MIN_TOUCH_TARGET_WORLD,
    ): MenuAction {
        return when (overlay) {
            OverlayScreen.CONFIRM_RESET_SCORE -> handleConfirmResetTap(x, y, minHitSizeWorld)
            OverlayScreen.ABOUT -> handleAboutTap(x, y, minHitSizeWorld)
            OverlayScreen.SETTINGS -> handleSettingsTap(x, y, highScore, bestCombo, minHitSizeWorld)
            OverlayScreen.NONE -> handleBaseScreenTap(gameState, x, y, minHitSizeWorld)
        }
    }

    fun handleBackKey(gameState: GameState): BackKeyResult {
        return when (overlay) {
            OverlayScreen.CONFIRM_RESET_SCORE -> {
                overlay = OverlayScreen.SETTINGS
                BackKeyResult(consumed = true)
            }
            OverlayScreen.ABOUT -> {
                overlay = aboutReturnTarget
                BackKeyResult(consumed = true)
            }
            OverlayScreen.SETTINGS -> {
                overlay = OverlayScreen.NONE
                BackKeyResult(consumed = true)
            }
            OverlayScreen.NONE -> when (gameState) {
                GameState.PLAYING -> BackKeyResult(consumed = true, action = MenuAction.TogglePause)
                GameState.PAUSED -> BackKeyResult(consumed = true, action = MenuAction.ResumePlay)
                GameState.GAME_OVER -> BackKeyResult(consumed = true, action = MenuAction.ReturnToTitle)
                GameState.READY -> BackKeyResult(consumed = false, action = MenuAction.None)
            }
        }
    }

    private fun handleConfirmResetTap(x: Float, y: Float, minHit: Float): MenuAction {
        if (containsTarget(confirmResetBtn, x, y, minHit)) {
            overlay = OverlayScreen.SETTINGS
            return MenuAction.ResetHighScore
        }
        if (containsTarget(confirmCancelBtn, x, y, minHit) || !contains(confirmResetCardRect, x, y)) {
            overlay = OverlayScreen.SETTINGS
            return MenuAction.None
        }
        return MenuAction.None
    }

    private fun handleAboutTap(x: Float, y: Float, minHit: Float): MenuAction {
        if (containsTarget(aboutRateBtn, x, y, minHit)) return MenuAction.RateApp
        if (containsTarget(aboutShareBtn, x, y, minHit)) return MenuAction.ShareApp
        if (containsTarget(aboutPrivacyBtn, x, y, minHit)) return MenuAction.OpenPrivacyPolicy
        if (containsTarget(aboutCloseXBtn, x, y, minHit) || containsTarget(aboutCloseBtn, x, y, minHit) || !contains(aboutCardRect, x, y)) {
            overlay = aboutReturnTarget
            return MenuAction.None
        }
        return MenuAction.None
    }

    private fun handleSettingsTap(
        x: Float,
        y: Float,
        highScore: Int,
        bestCombo: Int,
        minHit: Float,
    ): MenuAction {
        if (containsTarget(settingsSoundBtn, x, y, minHit)) return MenuAction.ToggleSound
        if (containsTarget(settingsHapticsBtn, x, y, minHit)) return MenuAction.ToggleHaptics
        if (containsTarget(settingsReducedMotionBtn, x, y, minHit)) return MenuAction.ToggleReducedMotion
        if (containsTarget(settingsResetScoreBtn, x, y, minHit)) {
            val hasSavedRecords = highScore > 0 || bestCombo > 0
            if (hasSavedRecords) {
                overlay = OverlayScreen.CONFIRM_RESET_SCORE
            }
            return MenuAction.None
        }
        if (containsTarget(settingsAboutBtn, x, y, minHit)) {
            aboutReturnTarget = OverlayScreen.SETTINGS
            overlay = OverlayScreen.ABOUT
            return MenuAction.None
        }
        if (containsTarget(settingsCloseXBtn, x, y, minHit) || containsTarget(settingsDoneBtn, x, y, minHit) || !contains(settingsCardRect, x, y)) {
            overlay = OverlayScreen.NONE
            return MenuAction.None
        }
        return MenuAction.None
    }

    private fun handleBaseScreenTap(gameState: GameState, x: Float, y: Float, minHit: Float): MenuAction {
        return when (gameState) {
            GameState.PLAYING -> {
                if (containsTarget(pauseBtnRect, x, y, minHit)) MenuAction.TogglePause else MenuAction.None
            }
            GameState.PAUSED -> when {
                containsTarget(pauseBtnRect, x, y, minHit) -> MenuAction.ResumePlay
                containsTarget(pauseResumeBtn, x, y, minHit) -> MenuAction.ResumePlay
                containsTarget(pauseRestartBtn, x, y, minHit) -> MenuAction.RestartGame
                containsTarget(pauseSettingsBtn, x, y, minHit) -> {
                    overlay = OverlayScreen.SETTINGS
                    MenuAction.None
                }
                containsTarget(pauseMainMenuBtn, x, y, minHit) -> MenuAction.ReturnToTitle
                else -> MenuAction.None
            }
            GameState.READY -> when {
                containsTarget(titlePlayBtn, x, y, minHit) -> MenuAction.StartPlay
                containsTarget(titleSettingsBtn, x, y, minHit) -> {
                    overlay = OverlayScreen.SETTINGS
                    MenuAction.None
                }
                containsTarget(titleAboutBtn, x, y, minHit) -> {
                    aboutReturnTarget = OverlayScreen.NONE
                    overlay = OverlayScreen.ABOUT
                    MenuAction.None
                }
                else -> MenuAction.None
            }
            GameState.GAME_OVER -> when {
                containsTarget(gameOverPlayAgainBtn, x, y, minHit) -> MenuAction.RestartGame
                containsTarget(gameOverMainMenuBtn, x, y, minHit) -> MenuAction.ReturnToTitle
                else -> MenuAction.None
            }
        }
    }

    companion object {
        // 72 world units == 48dp at 360dp compact / Larger display width (54.9dp at 412dp Pixel_10).
        const val MIN_TOUCH_TARGET_WORLD = 72f
        const val MIN_BUTTON_SPACING_WORLD = 14f
        const val MAX_HIT_SLOP_WORLD = 6.5f

        // HUD Pause button (active during PLAYING / PAUSED when overlay == NONE; icon-only 72x72)
        val pauseBtnRect = RectF(452f, 850f, 72f, 72f)

        // Title Menu card (READY, NONE)
        val titleCardRect = RectF(42f, 206f, 456f, 544f)
        val titlePlayBtn = RectF(66f, 452f, 408f, 76f)
        val titleSettingsBtn = RectF(66f, 362f, 196f, 72f)
        val titleAboutBtn = RectF(278f, 362f, 196f, 72f)

        // Settings modal (SETTINGS)
        val settingsCardRect = RectF(42f, 166f, 456f, 662f)
        val settingsCloseXBtn = RectF(416f, 746f, 72f, 72f)
        val settingsSoundBtn = RectF(66f, 650f, 196f, 72f)
        val settingsHapticsBtn = RectF(278f, 650f, 196f, 72f)
        val settingsReducedMotionBtn = RectF(66f, 526f, 408f, 72f)
        val settingsResetScoreBtn = RectF(66f, 406f, 408f, 72f)
        val settingsAboutBtn = RectF(66f, 316f, 408f, 72f)
        val settingsDoneBtn = RectF(126f, 200f, 288f, 76f)

        // Confirm Reset modal (CONFIRM_RESET_SCORE)
        val confirmResetCardRect = RectF(42f, 298f, 456f, 342f)
        val confirmCancelBtn = RectF(66f, 338f, 196f, 76f)
        val confirmResetBtn = RectF(278f, 338f, 196f, 76f)

        // About modal (ABOUT)
        val aboutCardRect = RectF(42f, 88f, 456f, 784f)
        val aboutCloseXBtn = RectF(416f, 790f, 72f, 72f)
        val aboutTrustPillRect = RectF(62f, 530f, 416f, 40f)
        val aboutRateBtn = RectF(66f, 396f, 196f, 72f)
        val aboutShareBtn = RectF(278f, 396f, 196f, 72f)
        val aboutPrivacyBtn = RectF(66f, 306f, 408f, 72f)
        val aboutCloseBtn = RectF(126f, 132f, 288f, 76f)

        // Pause overlay (PAUSED, NONE)
        val pauseCardRect = RectF(42f, 188f, 456f, 488f)
        val pauseResumeBtn = RectF(66f, 470f, 408f, 76f)
        val pauseRestartBtn = RectF(66f, 380f, 196f, 72f)
        val pauseSettingsBtn = RectF(278f, 380f, 196f, 72f)
        val pauseMainMenuBtn = RectF(66f, 290f, 408f, 72f)

        // Game Over overlay (GAME_OVER, NONE)
        val gameOverCardRect = RectF(42f, 212f, 456f, 510f)
        val gameOverBadgeRect = RectF(90f, 610f, 360f, 38f)
        val gameOverStatsRect = RectF(66f, 460f, 408f, 134f)
        val gameOverPlayAgainBtn = RectF(66f, 356f, 408f, 76f)
        val gameOverMainMenuBtn = RectF(66f, 266f, 408f, 72f)

        fun contains(r: RectF, x: Float, y: Float): Boolean =
            x >= r.x && x <= r.right && y >= r.y && y <= r.top

        fun containsTarget(
            r: RectF,
            x: Float,
            y: Float,
            minHitSizeWorld: Float = MIN_TOUCH_TARGET_WORLD,
        ): Boolean {
            val padX = ((minHitSizeWorld - r.w) * 0.5f).coerceIn(0f, MAX_HIT_SLOP_WORLD)
            val padY = ((minHitSizeWorld - r.h) * 0.5f).coerceIn(0f, MAX_HIT_SLOP_WORLD)
            return x >= r.x - padX && x <= r.right + padX && y >= r.y - padY && y <= r.top + padY
        }

        fun allInteractiveRects(): List<RectF> = listOf(
            pauseBtnRect,
            titlePlayBtn,
            titleSettingsBtn,
            titleAboutBtn,
            settingsCloseXBtn,
            settingsSoundBtn,
            settingsHapticsBtn,
            settingsReducedMotionBtn,
            settingsResetScoreBtn,
            settingsAboutBtn,
            settingsDoneBtn,
            confirmCancelBtn,
            confirmResetBtn,
            aboutCloseXBtn,
            aboutRateBtn,
            aboutShareBtn,
            aboutPrivacyBtn,
            aboutCloseBtn,
            pauseResumeBtn,
            pauseRestartBtn,
            pauseSettingsBtn,
            pauseMainMenuBtn,
            gameOverPlayAgainBtn,
            gameOverMainMenuBtn,
        )
    }
}
