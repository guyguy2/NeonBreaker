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
    ): MenuAction {
        return when (overlay) {
            OverlayScreen.CONFIRM_RESET_SCORE -> handleConfirmResetTap(x, y)
            OverlayScreen.ABOUT -> handleAboutTap(x, y)
            OverlayScreen.SETTINGS -> handleSettingsTap(x, y, highScore, bestCombo)
            OverlayScreen.NONE -> handleBaseScreenTap(gameState, x, y)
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

    private fun handleConfirmResetTap(x: Float, y: Float): MenuAction {
        if (contains(confirmResetBtn, x, y)) {
            overlay = OverlayScreen.SETTINGS
            return MenuAction.ResetHighScore
        }
        if (contains(confirmCancelBtn, x, y) || !contains(confirmResetCardRect, x, y)) {
            overlay = OverlayScreen.SETTINGS
            return MenuAction.None
        }
        return MenuAction.None
    }

    private fun handleAboutTap(x: Float, y: Float): MenuAction {
        if (contains(aboutRateBtn, x, y)) return MenuAction.RateApp
        if (contains(aboutShareBtn, x, y)) return MenuAction.ShareApp
        if (contains(aboutPrivacyBtn, x, y)) return MenuAction.OpenPrivacyPolicy
        if (contains(aboutCloseBtn, x, y) || !contains(aboutCardRect, x, y)) {
            overlay = aboutReturnTarget
            return MenuAction.None
        }
        return MenuAction.None
    }

    private fun handleSettingsTap(x: Float, y: Float, highScore: Int, bestCombo: Int): MenuAction {
        if (contains(settingsSoundBtn, x, y)) return MenuAction.ToggleSound
        if (contains(settingsHapticsBtn, x, y)) return MenuAction.ToggleHaptics
        if (contains(settingsReducedMotionBtn, x, y)) return MenuAction.ToggleReducedMotion
        if (contains(settingsResetScoreBtn, x, y)) {
            val hasSavedRecords = highScore > 0 || bestCombo > 0
            if (hasSavedRecords) {
                overlay = OverlayScreen.CONFIRM_RESET_SCORE
            }
            return MenuAction.None
        }
        if (contains(settingsAboutBtn, x, y)) {
            aboutReturnTarget = OverlayScreen.SETTINGS
            overlay = OverlayScreen.ABOUT
            return MenuAction.None
        }
        if (contains(settingsDoneBtn, x, y) || !contains(settingsCardRect, x, y)) {
            overlay = OverlayScreen.NONE
            return MenuAction.None
        }
        return MenuAction.None
    }

    private fun handleBaseScreenTap(gameState: GameState, x: Float, y: Float): MenuAction {
        return when (gameState) {
            GameState.PLAYING -> {
                if (contains(pauseBtnRect, x, y)) MenuAction.TogglePause else MenuAction.None
            }
            GameState.PAUSED -> when {
                contains(pauseBtnRect, x, y) -> MenuAction.ResumePlay
                contains(pauseResumeBtn, x, y) -> MenuAction.ResumePlay
                contains(pauseRestartBtn, x, y) -> MenuAction.RestartGame
                contains(pauseSettingsBtn, x, y) -> {
                    overlay = OverlayScreen.SETTINGS
                    MenuAction.None
                }
                contains(pauseMainMenuBtn, x, y) -> MenuAction.ReturnToTitle
                else -> MenuAction.None
            }
            GameState.READY -> when {
                contains(titlePlayBtn, x, y) -> MenuAction.StartPlay
                contains(titleSettingsBtn, x, y) -> {
                    overlay = OverlayScreen.SETTINGS
                    MenuAction.None
                }
                contains(titleAboutBtn, x, y) -> {
                    aboutReturnTarget = OverlayScreen.NONE
                    overlay = OverlayScreen.ABOUT
                    MenuAction.None
                }
                else -> MenuAction.None
            }
            GameState.GAME_OVER -> when {
                contains(gameOverPlayAgainBtn, x, y) -> MenuAction.RestartGame
                contains(gameOverMainMenuBtn, x, y) -> MenuAction.ReturnToTitle
                else -> MenuAction.None
            }
        }
    }

    companion object {
        const val MIN_TOUCH_TARGET_WORLD = 64f
        const val MIN_BUTTON_SPACING_WORLD = 12f

        // HUD Pause button (active during PLAYING / PAUSED when overlay == NONE)
        val pauseBtnRect = RectF(416f, 844f, 108f, 64f)

        // Title Menu card (READY, NONE)
        val titleCardRect = RectF(46f, 230f, 448f, 500f)
        val titlePlayBtn = RectF(70f, 444f, 400f, 68f)
        val titleSettingsBtn = RectF(70f, 360f, 192f, 64f)
        val titleAboutBtn = RectF(278f, 360f, 192f, 64f)

        // Settings modal (SETTINGS)
        val settingsCardRect = RectF(46f, 198f, 448f, 608f)
        val settingsSoundBtn = RectF(70f, 642f, 192f, 64f)
        val settingsHapticsBtn = RectF(278f, 642f, 192f, 64f)
        val settingsReducedMotionBtn = RectF(70f, 526f, 400f, 68f)
        val settingsResetScoreBtn = RectF(70f, 412f, 400f, 64f)
        val settingsAboutBtn = RectF(70f, 332f, 400f, 64f)
        val settingsDoneBtn = RectF(130f, 232f, 280f, 68f)

        // Confirm Reset modal (CONFIRM_RESET_SCORE)
        val confirmResetCardRect = RectF(46f, 310f, 448f, 320f)
        val confirmCancelBtn = RectF(70f, 352f, 192f, 68f)
        val confirmResetBtn = RectF(278f, 352f, 192f, 68f)

        // About modal (ABOUT)
        val aboutCardRect = RectF(46f, 108f, 448f, 744f)
        val aboutTrustPillRect = RectF(74f, 514f, 392f, 38f)
        val aboutRateBtn = RectF(70f, 382f, 192f, 64f)
        val aboutShareBtn = RectF(278f, 382f, 192f, 64f)
        val aboutPrivacyBtn = RectF(70f, 302f, 400f, 64f)
        val aboutCloseBtn = RectF(130f, 148f, 280f, 68f)

        // Pause overlay (PAUSED, NONE)
        val pauseCardRect = RectF(46f, 210f, 448f, 446f)
        val pauseResumeBtn = RectF(70f, 464f, 400f, 68f)
        val pauseRestartBtn = RectF(70f, 380f, 192f, 64f)
        val pauseSettingsBtn = RectF(278f, 380f, 192f, 64f)
        val pauseMainMenuBtn = RectF(70f, 296f, 400f, 64f)

        // Game Over overlay (GAME_OVER, NONE)
        val gameOverCardRect = RectF(46f, 236f, 448f, 470f)
        val gameOverBadgeRect = RectF(94f, 598f, 352f, 36f)
        val gameOverStatsRect = RectF(70f, 452f, 400f, 132f)
        val gameOverPlayAgainBtn = RectF(70f, 356f, 400f, 68f)
        val gameOverMainMenuBtn = RectF(70f, 268f, 400f, 64f)

        fun contains(r: RectF, x: Float, y: Float): Boolean =
            x >= r.x && x <= r.right && y >= r.y && y <= r.top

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
