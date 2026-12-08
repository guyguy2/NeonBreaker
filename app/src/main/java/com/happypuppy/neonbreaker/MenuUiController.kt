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
        if (containsTarget(aboutCloseBtn, x, y, minHit) || !contains(aboutCardRect, x, y)) {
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
        if (containsTarget(settingsDoneBtn, x, y, minHit) || !contains(settingsCardRect, x, y)) {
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

        // HUD Pause button (active during PLAYING / PAUSED when overlay == NONE)
        val pauseBtnRect = RectF(402f, 850f, 122f, 72f)

        // Title Menu card (READY, NONE)
        val titleCardRect = RectF(42f, 206f, 456f, 544f)
        val titlePlayBtn = RectF(66f, 452f, 408f, 76f)
        val titleSettingsBtn = RectF(66f, 362f, 196f, 72f)
        val titleAboutBtn = RectF(278f, 362f, 196f, 72f)

        // Settings modal (SETTINGS)
        val settingsCardRect = RectF(42f, 166f, 456f, 662f)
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
        val aboutTrustPillRect = RectF(70f, 530f, 400f, 40f)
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
            settingsSoundBtn,
            settingsHapticsBtn,
            settingsReducedMotionBtn,
            settingsResetScoreBtn,
            settingsAboutBtn,
            settingsDoneBtn,
            confirmCancelBtn,
            confirmResetBtn,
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
