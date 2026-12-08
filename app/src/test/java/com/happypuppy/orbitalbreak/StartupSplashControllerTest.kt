package com.happypuppy.orbitalbreak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupSplashControllerTest {
    @Test
    fun fadeInRampsContentAlphaAndScaleWhileBackdropStaysOpaque() {
        val controller = StartupSplashController()
        assertTrue(controller.isActive)
        assertFalse(controller.isRevealingUnderlying)
        assertEquals(0f, controller.contentAlpha, 1e-4f)
        assertEquals(1f, controller.backdropAlpha, 1e-4f)
        assertEquals(StartupSplashController.MIN_CONTENT_SCALE, controller.contentScale, 1e-4f)
        assertEquals(0f, controller.progress, 1e-4f)

        // Advance half way through fade-in (0.11s in steps <= MAX_STEP_DT)
        controller.step(0.05f)
        controller.step(0.05f)
        controller.step(0.01f)

        assertTrue(controller.isActive)
        assertFalse(controller.isRevealingUnderlying)
        assertEquals(0.5f, controller.contentAlpha, 1e-3f)
        assertEquals(1f, controller.backdropAlpha, 1e-4f)
        assertTrue(controller.contentScale > StartupSplashController.MIN_CONTENT_SCALE)
        assertTrue(controller.contentScale < 1f)
    }

    @Test
    fun holdPhaseKeepsContentAndBackdropOpaqueAtFullScale() {
        val controller = StartupSplashController()
        // Advance to 0.60s (inside hold window 0.22..1.12)
        repeat(12) { controller.step(0.05f) }

        assertTrue(controller.isActive)
        assertFalse(controller.isRevealingUnderlying)
        assertEquals(1f, controller.contentAlpha, 1e-4f)
        assertEquals(1f, controller.backdropAlpha, 1e-4f)
        assertEquals(1f, controller.contentScale, 1e-4f)
        assertTrue(controller.progress > 0.4f && controller.progress < 1f)
    }

    @Test
    fun twoPhaseFadeOutHidesContentBeforeRevealingUnderlying() {
        val controller = StartupSplashController()
        // Advance to 1.19s: halfway through first half of fade-out (1.12..1.26)
        repeat(23) { controller.step(0.05f) } // 1.15s
        controller.step(0.04f) // 1.19s

        assertTrue(controller.isActive)
        assertFalse(controller.isRevealingUnderlying)
        assertEquals(0.5f, controller.contentAlpha, 1e-2f)
        assertEquals(1f, controller.backdropAlpha, 1e-4f)
        assertEquals(1f, controller.progress, 1e-4f)

        // Advance to 1.33s: halfway through second half of fade-out (1.26..1.40)
        controller.step(0.05f) // 1.24s
        controller.step(0.05f) // 1.29s
        controller.step(0.04f) // 1.33s

        assertTrue(controller.isActive)
        assertTrue(controller.isRevealingUnderlying)
        assertEquals(0f, controller.contentAlpha, 1e-4f)
        assertEquals(0.5f, controller.backdropAlpha, 1e-2f)
    }

    @Test
    fun completesCleanlyAtTotalDuration() {
        val controller = StartupSplashController()
        repeat(30) { controller.step(0.05f) } // 1.50s > 1.40s

        assertFalse(controller.isActive)
        assertFalse(controller.isRevealingUnderlying)
        assertEquals(0f, controller.contentAlpha, 1e-4f)
        assertEquals(0f, controller.backdropAlpha, 1e-4f)
        assertEquals(1f, controller.contentScale, 1e-4f)
        assertEquals(1f, controller.progress, 1e-4f)
    }

    @Test
    fun stepClampsLargeAndNegativeDeltas() {
        val controller = StartupSplashController()
        controller.step(-1.0f)
        assertEquals(0f, controller.contentAlpha, 1e-4f)
        assertEquals(0f, controller.progress, 1e-4f)

        // Huge frame hitch (e.g. 5.0s) must clamp to MAX_STEP_DT (0.05s)
        controller.step(5.0f)
        assertTrue(controller.isActive)
        val expectedAlpha = StartupSplashController.MAX_STEP_DT / StartupSplashController.DEFAULT_FADE_IN_SECONDS
        assertEquals(expectedAlpha, controller.contentAlpha, 1e-4f)
    }

    @Test
    fun skipIsIdempotentAndReturnsFalseAfterCompletion() {
        val controller = StartupSplashController()
        assertTrue(controller.skip())
        assertFalse(controller.isActive)
        assertEquals(0f, controller.contentAlpha, 1e-4f)
        assertEquals(0f, controller.backdropAlpha, 1e-4f)
        assertEquals(1f, controller.progress, 1e-4f)
        assertFalse(controller.skip())

        // Stepping after skip remains inactive
        controller.step(0.05f)
        assertFalse(controller.isActive)

        val finished = StartupSplashController()
        repeat(30) { finished.step(0.05f) }
        assertFalse(finished.isActive)
        assertFalse(finished.skip())
    }

    @Test
    fun reducedMotionSkipsFadeAndScaleAnimations() {
        val controller = StartupSplashController()
        controller.step(0.01f, reducedMotion = true)

        assertTrue(controller.isActive)
        assertFalse(controller.isRevealingUnderlying)
        assertEquals(1f, controller.contentAlpha, 1e-4f)
        assertEquals(1f, controller.backdropAlpha, 1e-4f)
        assertEquals(1f, controller.contentScale, 1e-4f)

        // Advance past reducedMotionHoldDuration (0.95s)
        repeat(20) { controller.step(0.05f, reducedMotion = true) }
        assertFalse(controller.isActive)
        assertEquals(0f, controller.contentAlpha, 1e-4f)
        assertEquals(0f, controller.backdropAlpha, 1e-4f)
        assertEquals(1f, controller.progress, 1e-4f)
    }

    @Test
    fun systemSplashHoldRespectsFirstFrameAndTimeout() {
        assertTrue(
            StartupSplashController.shouldHoldSystemSplash(
                firstFrameRendered = false,
                elapsedMs = 0L,
            ),
        )
        assertTrue(
            StartupSplashController.shouldHoldSystemSplash(
                firstFrameRendered = false,
                elapsedMs = StartupSplashController.DEFAULT_SYSTEM_SPLASH_MAX_HOLD_MS - 1L,
            ),
        )
        assertFalse(
            StartupSplashController.shouldHoldSystemSplash(
                firstFrameRendered = true,
                elapsedMs = 10L,
            ),
        )
        assertFalse(
            StartupSplashController.shouldHoldSystemSplash(
                firstFrameRendered = false,
                elapsedMs = StartupSplashController.DEFAULT_SYSTEM_SPLASH_MAX_HOLD_MS,
            ),
        )
        assertFalse(
            StartupSplashController.shouldHoldSystemSplash(
                firstFrameRendered = false,
                elapsedMs = 5_000L,
            ),
        )
        assertFalse(
            StartupSplashController.shouldHoldSystemSplash(
                firstFrameRendered = false,
                elapsedMs = 0L,
                maxHoldMs = 0L,
            ),
        )
    }
}
