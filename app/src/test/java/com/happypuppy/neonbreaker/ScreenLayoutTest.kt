package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenLayoutTest {
    @Test
    fun tallPixel10DisplayFillsFullScreenAndClearsCutoutAndNavInsets() {
        // Pixel_10: 1080x2424 with top punch-hole cutout (128px) and bottom gesture bar (63px).
        val insets = SafeInsetsPx(left = 0, top = 128, right = 0, bottom = 63)
        val layout = ScreenLayoutCalculator.calculate(
            screenWidth = 1080,
            screenHeight = 2424,
            insets = insets,
        )

        // Full logical 540x960 world must lie strictly within visible bounds.
        assertTrue(layout.visibleLeft <= 0.001f)
        assertTrue(layout.visibleRight >= NeonBreakerEngine.WORLD_W - 0.001f)
        assertTrue("Tall screen must extend below y=0", layout.visibleBottom < 0f)
        assertTrue("Tall screen must extend above y=960", layout.visibleTop > NeonBreakerEngine.WORLD_H)

        // Logical HUD top (y=960) must clear the top display cutout in screen Y-down pixels.
        val hudTopPx = layout.worldToScreenY(NeonBreakerEngine.WORLD_H)
        assertTrue("HUD top ($hudTopPx) must be >= top inset (${insets.top})", hudTopPx >= insets.top - 0.5f)

        // Logical world bottom (y=0) must clear the bottom gesture bar.
        val worldBottomPx = layout.worldToScreenY(0f)
        assertTrue(
            "World bottom ($worldBottomPx) must be <= screenH - bottomInset (${2424 - insets.bottom})",
            worldBottomPx <= (2424 - insets.bottom) + 0.5f,
        )

        // Round-trip screen <-> world conversion at corners and center.
        for ((wx, wy) in listOf(0f to 0f, 270f to 480f, 540f to 960f, 16f to 92f)) {
            val sx = layout.worldToScreenX(wx)
            val sy = layout.worldToScreenY(wy)
            assertEquals(wx, layout.screenToWorldX(sx), 0.01f)
            assertEquals(wy, layout.screenToWorldY(sy), 0.01f)
        }
    }

    @Test
    fun wideTabletOrSplitScreenExtendsHorizontallyWithoutClippingWorld() {
        val layout = ScreenLayoutCalculator.calculate(
            screenWidth = 1600,
            screenHeight = 1200,
            insets = SafeInsetsPx(left = 0, top = 48, right = 0, bottom = 48),
        )
        assertTrue("Wide display must extend left of 0", layout.visibleLeft < 0f)
        assertTrue("Wide display must extend right of 540", layout.visibleRight > NeonBreakerEngine.WORLD_W)
        assertTrue(layout.visibleBottom <= 0.001f)
        assertTrue(layout.visibleTop >= NeonBreakerEngine.WORLD_H - 0.001f)
    }

    @Test
    fun paddleGestureExclusionRectsRespectAndroid200DpLimitAndEdgeBounds() {
        val density = 2.625f
        val layout = ScreenLayoutCalculator.calculate(
            screenWidth = 1080,
            screenHeight = 2424,
            insets = SafeInsetsPx(top = 128, bottom = 63),
        )
        val rects = ScreenLayoutCalculator.paddleGestureExclusionRects(layout, density)
        assertEquals(2, rects.size)
        val left = rects[0]
        val right = rects[1]

        assertEquals(0, left.left)
        assertEquals(1080, right.right)
        assertTrue(left.right > 0 && left.right < 540)
        assertTrue(right.left > 540 && right.left < 1080)

        val maxAllowedHeightPx = (ScreenLayoutCalculator.MAX_GESTURE_EXCLUSION_DP * density).toInt() + 1
        assertTrue("Left exclusion height ${left.height} exceeds 200dp limit", left.height <= maxAllowedHeightPx)
        assertTrue("Right exclusion height ${right.height} exceeds 200dp limit", right.height <= maxAllowedHeightPx)
        assertTrue("Exclusion must clear bottom gesture bar", left.bottom <= 2424 - 63)

        // Paddle Y must sit inside the excluded vertical band so edge drags work cleanly.
        val paddleScreenY = layout.worldToScreenY(NeonBreakerEngine.PADDLE_Y)
        assertTrue(
            "Paddle Y ($paddleScreenY) should lie inside exclusion band [${left.top}, ${left.bottom}]",
            paddleScreenY >= left.top && paddleScreenY <= left.bottom,
        )
    }

    @Test
    fun extendedBackdropStarsCoverTopBottomAndSideExtensionsDeterministically() {
        val a = ScreenLayoutCalculator.generateExtendedBackdropStars()
        val b = ScreenLayoutCalculator.generateExtendedBackdropStars()
        assertEquals(a, b)
        assertTrue(a.size >= 80)
        assertTrue("Expected stars above PLAY_TOP/HUD", a.any { it.y > NeonBreakerEngine.WORLD_H })
        assertTrue("Expected stars below PLAY_BOTTOM", a.any { it.y < 0f })
        assertTrue("Expected stars left of world for wide displays", a.any { it.x < 0f })
        assertTrue("Expected stars right of world for wide displays", a.any { it.x > NeonBreakerEngine.WORLD_W })
    }

    @Test
    fun buttonsMeet48DpEquivalentAtDefaultAndLargerDisplaySizes() {
        // Pixel_10 default (412dp wide: 1080px @ density 2.625)
        val defaultLayout = ScreenLayoutCalculator.calculate(1080, 2424, SafeInsetsPx(top = 128, bottom = 63))
        val defaultMinDp = defaultLayout.dpForWorldUnits(MenuUiController.MIN_TOUCH_TARGET_WORLD, 2.625f)
        assertTrue("Default Pixel_10 button height $defaultMinDp dp < 48dp", defaultMinDp >= 48f)

        // Larger display size (360dp wide: 1080px @ density 3.0)
        val largerLayout = ScreenLayoutCalculator.calculate(1080, 2424, SafeInsetsPx(top = 144, bottom = 72))
        val largerMinDp = largerLayout.dpForWorldUnits(MenuUiController.MIN_TOUCH_TARGET_WORLD, 3.0f)
        assertTrue("Larger display size (360dp) button height $largerMinDp dp < 48dp", largerMinDp >= 48f)

        // Largest display size (320dp wide: 1080px @ density 3.375) with safe hit slop
        val largestLayout = ScreenLayoutCalculator.calculate(1080, 2424, SafeInsetsPx(top = 160, bottom = 80))
        val effectiveHitWorld = MenuUiController.MIN_TOUCH_TARGET_WORLD + MenuUiController.MAX_HIT_SLOP_WORLD * 2f
        val largestHitDp = largestLayout.dpForWorldUnits(effectiveHitWorld, 3.375f)
        assertTrue("Largest display size (320dp) hit target $largestHitDp dp < 48dp", largestHitDp >= 48f)
    }
}
