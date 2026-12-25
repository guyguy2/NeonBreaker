package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max

class MenuUiControllerTest {
    private fun tapCenter(
        controller: MenuUiController,
        state: GameState,
        rect: RectF,
        highScore: Int = 0,
        bestCombo: Int = 0,
    ): MenuAction = controller.handleTap(state, rect.centerX, rect.centerY, highScore, bestCombo)

    @Test
    fun titleMenuButtonsAndStrictOverlayIsolation() {
        val controller = MenuUiController()
        assertEquals(OverlayScreen.NONE, controller.overlay)
        assertTrue(controller.isModalBlockingGameplay(GameState.READY))

        // Tapping outside buttons on Title must NOT start gameplay
        assertEquals(MenuAction.None, controller.handleTap(GameState.READY, 10f, 10f, 0))
        assertEquals(MenuAction.None, controller.handleTap(GameState.READY, 270f, 690f, 0))
        assertEquals(OverlayScreen.NONE, controller.overlay)

        // Play button starts gameplay
        assertEquals(
            MenuAction.StartPlay,
            tapCenter(controller, GameState.READY, MenuUiController.titlePlayBtn),
        )

        // Settings button opens Settings overlay
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.titleSettingsBtn),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)

        // Close Settings back to Title
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.settingsDoneBtn),
        )
        assertEquals(OverlayScreen.NONE, controller.overlay)

        // About button from Title opens About and closes back to Title (NONE)
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.titleAboutBtn),
        )
        assertEquals(OverlayScreen.ABOUT, controller.overlay)
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.aboutCloseBtn),
        )
        assertEquals(OverlayScreen.NONE, controller.overlay)
    }

    @Test
    fun settingsToggleResetConfirmationAndAboutReturnStack() {
        val controller = MenuUiController()

        // Open Settings from Title
        tapCenter(controller, GameState.READY, MenuUiController.titleSettingsBtn)
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)

        // Toggle sound and haptics
        assertEquals(
            MenuAction.ToggleSound,
            tapCenter(controller, GameState.READY, MenuUiController.settingsSoundBtn),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)
        assertEquals(
            MenuAction.ToggleHaptics,
            tapCenter(controller, GameState.READY, MenuUiController.settingsHapticsBtn),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)

        // Toggle reduced motion
        assertEquals(
            MenuAction.ToggleReducedMotion,
            tapCenter(controller, GameState.READY, MenuUiController.settingsReducedMotionBtn, highScore = 0),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)

        // Reset records when highScore == 0 and bestCombo == 0 is a no-op
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.settingsResetScoreBtn, highScore = 0, bestCombo = 0),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)

        // Reset records when bestCombo > 0 (even if highScore == 0) opens confirmation modal
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.settingsResetScoreBtn, highScore = 0, bestCombo = 3),
        )
        assertEquals(OverlayScreen.CONFIRM_RESET_SCORE, controller.overlay)
        tapCenter(controller, GameState.READY, MenuUiController.confirmCancelBtn, highScore = 0, bestCombo = 3)
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)

        // Reset high score when highScore > 0 opens confirmation modal
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.settingsResetScoreBtn, highScore = 1200),
        )
        assertEquals(OverlayScreen.CONFIRM_RESET_SCORE, controller.overlay)

        // Cancel returns safely to Settings without resetting
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.confirmCancelBtn, highScore = 1200),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)

        // Open confirmation again and confirm Reset
        tapCenter(controller, GameState.READY, MenuUiController.settingsResetScoreBtn, highScore = 1200)
        assertEquals(OverlayScreen.CONFIRM_RESET_SCORE, controller.overlay)
        assertEquals(
            MenuAction.ResetHighScore,
            tapCenter(controller, GameState.READY, MenuUiController.confirmResetBtn, highScore = 1200),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)

        // Open About from Settings -> closing returns to Settings
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.settingsAboutBtn, highScore = 0),
        )
        assertEquals(OverlayScreen.ABOUT, controller.overlay)
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.READY, MenuUiController.aboutCloseBtn, highScore = 0),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)

        // Re-open About from Settings and test Back key return to Settings
        tapCenter(controller, GameState.READY, MenuUiController.settingsAboutBtn)
        assertEquals(OverlayScreen.ABOUT, controller.overlay)
        assertEquals(BackKeyResult(consumed = true), controller.handleBackKey(GameState.READY))
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)
    }

    @Test
    fun aboutOverlayTriggersRateSharePrivacyAndClose() {
        val controller = MenuUiController()
        tapCenter(controller, GameState.READY, MenuUiController.titleAboutBtn)
        assertEquals(OverlayScreen.ABOUT, controller.overlay)

        assertEquals(
            MenuAction.RateApp,
            tapCenter(controller, GameState.READY, MenuUiController.aboutRateBtn),
        )
        assertEquals(OverlayScreen.ABOUT, controller.overlay)

        assertEquals(
            MenuAction.ShareApp,
            tapCenter(controller, GameState.READY, MenuUiController.aboutShareBtn),
        )
        assertEquals(OverlayScreen.ABOUT, controller.overlay)

        assertEquals(
            MenuAction.OpenPrivacyPolicy,
            tapCenter(controller, GameState.READY, MenuUiController.aboutPrivacyBtn),
        )
        assertEquals(OverlayScreen.ABOUT, controller.overlay)

        // Tapping outside card closes About back to Title
        assertEquals(MenuAction.None, controller.handleTap(GameState.READY, 10f, 10f, 0))
        assertEquals(OverlayScreen.NONE, controller.overlay)
    }

    @Test
    fun playingPauseAndGameOverActions() {
        val controller = MenuUiController()
        assertFalse(controller.isModalBlockingGameplay(GameState.PLAYING))

        // Playing: HUD pause button pauses, arena tap returns None
        assertEquals(
            MenuAction.TogglePause,
            tapCenter(controller, GameState.PLAYING, MenuUiController.pauseBtnRect),
        )
        assertEquals(MenuAction.None, controller.handleTap(GameState.PLAYING, 270f, 300f, 0))

        // Paused: HUD pause button and Resume button both resume
        assertTrue(controller.isModalBlockingGameplay(GameState.PAUSED))
        assertEquals(
            MenuAction.ResumePlay,
            tapCenter(controller, GameState.PAUSED, MenuUiController.pauseBtnRect),
        )
        assertEquals(
            MenuAction.ResumePlay,
            tapCenter(controller, GameState.PAUSED, MenuUiController.pauseResumeBtn),
        )
        assertEquals(
            MenuAction.RestartGame,
            tapCenter(controller, GameState.PAUSED, MenuUiController.pauseRestartBtn),
        )
        assertEquals(
            MenuAction.ReturnToTitle,
            tapCenter(controller, GameState.PAUSED, MenuUiController.pauseMainMenuBtn),
        )

        // Paused -> Settings -> Done returns to Paused overlay (NONE)
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.PAUSED, MenuUiController.pauseSettingsBtn),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)
        assertEquals(
            MenuAction.None,
            tapCenter(controller, GameState.PAUSED, MenuUiController.settingsDoneBtn),
        )
        assertEquals(OverlayScreen.NONE, controller.overlay)

        // Game Over: Play Again and Main Menu
        assertTrue(controller.isModalBlockingGameplay(GameState.GAME_OVER))
        assertEquals(
            MenuAction.RestartGame,
            tapCenter(controller, GameState.GAME_OVER, MenuUiController.gameOverPlayAgainBtn),
        )
        assertEquals(
            MenuAction.ReturnToTitle,
            tapCenter(controller, GameState.GAME_OVER, MenuUiController.gameOverMainMenuBtn),
        )
    }

    @Test
    fun backKeyNavigationAcrossAllScreens() {
        val controller = MenuUiController()

        // Title with no overlay -> not consumed (allows app exit)
        assertEquals(BackKeyResult(consumed = false), controller.handleBackKey(GameState.READY))

        // Playing -> pauses
        assertEquals(
            BackKeyResult(consumed = true, action = MenuAction.TogglePause),
            controller.handleBackKey(GameState.PLAYING),
        )

        // Paused -> resumes
        assertEquals(
            BackKeyResult(consumed = true, action = MenuAction.ResumePlay),
            controller.handleBackKey(GameState.PAUSED),
        )

        // Game Over -> returns to Title
        assertEquals(
            BackKeyResult(consumed = true, action = MenuAction.ReturnToTitle),
            controller.handleBackKey(GameState.GAME_OVER),
        )

        // Confirm Reset -> Settings -> NONE
        tapCenter(controller, GameState.READY, MenuUiController.titleSettingsBtn)
        tapCenter(controller, GameState.READY, MenuUiController.settingsResetScoreBtn, highScore = 500)
        assertEquals(OverlayScreen.CONFIRM_RESET_SCORE, controller.overlay)
        assertEquals(BackKeyResult(consumed = true), controller.handleBackKey(GameState.READY))
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)
        assertEquals(BackKeyResult(consumed = true), controller.handleBackKey(GameState.READY))
        assertEquals(OverlayScreen.NONE, controller.overlay)

        // About opened from Title -> Back returns to NONE
        tapCenter(controller, GameState.READY, MenuUiController.titleAboutBtn)
        assertEquals(OverlayScreen.ABOUT, controller.overlay)
        assertEquals(BackKeyResult(consumed = true), controller.handleBackKey(GameState.READY))
        assertEquals(OverlayScreen.NONE, controller.overlay)
    }

    @Test
    fun allInteractiveTargetsMeetTouchSizeWorldBoundsAndModalSpacingInvariants() {
        val rects = MenuUiController.allInteractiveRects()
        assertEquals(24, rects.size)
        for (rect in rects) {
            assertTrue(
                "Target width ${rect.w} < ${MenuUiController.MIN_TOUCH_TARGET_WORLD}: $rect",
                rect.w >= MenuUiController.MIN_TOUCH_TARGET_WORLD,
            )
            assertTrue(
                "Target height ${rect.h} < ${MenuUiController.MIN_TOUCH_TARGET_WORLD}: $rect",
                rect.h >= MenuUiController.MIN_TOUCH_TARGET_WORLD,
            )
            assertTrue("Target x out of bounds: $rect", rect.x >= 0f && rect.right <= NeonBreakerEngine.WORLD_W)
            assertTrue("Target y out of bounds: $rect", rect.y >= 0f && rect.top <= NeonBreakerEngine.WORLD_H)
        }

        val modalGroups = listOf(
            MenuUiController.titleCardRect to listOf(
                MenuUiController.titlePlayBtn,
                MenuUiController.titleSettingsBtn,
                MenuUiController.titleAboutBtn,
            ),
            MenuUiController.settingsCardRect to listOf(
                MenuUiController.settingsCloseXBtn,
                MenuUiController.settingsSoundBtn,
                MenuUiController.settingsHapticsBtn,
                MenuUiController.settingsReducedMotionBtn,
                MenuUiController.settingsResetScoreBtn,
                MenuUiController.settingsAboutBtn,
                MenuUiController.settingsDoneBtn,
            ),
            MenuUiController.confirmResetCardRect to listOf(
                MenuUiController.confirmCancelBtn,
                MenuUiController.confirmResetBtn,
            ),
            MenuUiController.aboutCardRect to listOf(
                MenuUiController.aboutCloseXBtn,
                MenuUiController.aboutRateBtn,
                MenuUiController.aboutShareBtn,
                MenuUiController.aboutPrivacyBtn,
                MenuUiController.aboutCloseBtn,
            ),
            MenuUiController.pauseCardRect to listOf(
                MenuUiController.pauseResumeBtn,
                MenuUiController.pauseRestartBtn,
                MenuUiController.pauseSettingsBtn,
                MenuUiController.pauseMainMenuBtn,
            ),
            MenuUiController.gameOverCardRect to listOf(
                MenuUiController.gameOverPlayAgainBtn,
                MenuUiController.gameOverMainMenuBtn,
            ),
        )

        for ((card, buttons) in modalGroups) {
            for (btn in buttons) {
                assertTrue("Button $btn must lie inside card $card", isInside(btn, card))
            }
            for (i in buttons.indices) {
                for (j in i + 1 until buttons.size) {
                    val a = buttons[i]
                    val b = buttons[j]
                    val gapX = max(a.x - b.right, b.x - a.right)
                    val gapY = max(a.y - b.top, b.y - a.top)
                    val separatedGap = max(gapX, gapY)
                    assertTrue(
                        "Buttons $a and $b overlap or violate >= ${MenuUiController.MIN_BUTTON_SPACING_WORLD} spacing (gap=$separatedGap)",
                        separatedGap >= MenuUiController.MIN_BUTTON_SPACING_WORLD,
                    )
                }
            }
        }
        assertTrue(
            "Hit slop must stay strictly below half minimum button spacing so siblings never overlap",
            MenuUiController.MAX_HIT_SLOP_WORLD * 2f < MenuUiController.MIN_BUTTON_SPACING_WORLD,
        )
    }

    @Test
    fun expandedHitSlopReaches48DpOnLargestDisplayWithoutStealingSiblingTap() {
        val controller = MenuUiController()
        // On a 320dp-wide screen, 48dp == 81 world units -> requires 4.5 world units padding on a 72u button.
        val minHit320dp = 81f
        val justBelowSettings = MenuUiController.titleSettingsBtn.y - 4f
        assertEquals(
            MenuAction.None,
            controller.handleTap(
                GameState.READY,
                MenuUiController.titleSettingsBtn.centerX,
                justBelowSettings,
                highScore = 0,
                minHitSizeWorld = minHit320dp,
            ),
        )
        assertEquals(OverlayScreen.SETTINGS, controller.overlay)
    }

    private fun isInside(inner: RectF, outer: RectF): Boolean =
        inner.x >= outer.x && inner.right <= outer.right && inner.y >= outer.y && inner.top <= outer.top
}
