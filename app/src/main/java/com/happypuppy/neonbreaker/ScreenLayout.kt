package com.happypuppy.neonbreaker

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Physical pixel insets reported by Android WindowInsets (cutouts + navigation/gesture bars).
 * Pure Kotlin so layout geometry and gesture exclusion zones are JVM-testable.
 */
data class SafeInsetsPx(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
) {
    fun clamped(): SafeInsetsPx = SafeInsetsPx(
        left = left.coerceAtLeast(0),
        top = top.coerceAtLeast(0),
        right = right.coerceAtLeast(0),
        bottom = bottom.coerceAtLeast(0),
    )
}

/**
 * Integer pixel rectangle in Android View Y-down coordinates (left, top, right, bottom).
 */
data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

/**
 * Edge-to-edge full-screen camera and coordinate mapping for the 540x960 logical playfield.
 *
 * The 540x960 logical world fits completely inside the inset-adjusted safe area, while the
 * OpenGL viewport spans the entire physical display (zero letterbox clipping). Extended regions
 * outside 0..540 x 0..960 remain in the same world coordinate system for seamless full-screen
 * starfield, backdrop grid, and modal scrim rendering.
 */
data class ScreenLayoutMetrics(
    val screenWidth: Int,
    val screenHeight: Int,
    val insets: SafeInsetsPx,
    val scale: Float,
    val originX: Float,
    val originY: Float,
    val visibleLeft: Float,
    val visibleRight: Float,
    val visibleBottom: Float,
    val visibleTop: Float,
) {
    val visibleWidth: Float get() = visibleRight - visibleLeft
    val visibleHeight: Float get() = visibleTop - visibleBottom
    val cameraCenterX: Float get() = (visibleLeft + visibleRight) * 0.5f
    val cameraCenterY: Float get() = (visibleBottom + visibleTop) * 0.5f

    /** Convert Android/libGDX screen X (left-to-right px) into logical world X. */
    fun screenToWorldX(screenX: Float): Float = (screenX - originX) / scale

    /** Convert Android/libGDX screen Y (top-to-bottom Y-down px) into logical Y-up world Y. */
    fun screenToWorldY(screenY: Float): Float = ((screenHeight - screenY) - originY) / scale

    /** Convert logical world X into Android View X pixel. */
    fun worldToScreenX(worldX: Float): Float = originX + worldX * scale

    /** Convert logical Y-up world Y into Android View Y-down pixel. */
    fun worldToScreenY(worldY: Float): Float = screenHeight - (originY + worldY * scale)

    /**
     * Returns how many world units correspond to [dp] logical density-independent pixels
     * at the given screen [density] (Android DisplayMetrics.density).
     */
    fun worldUnitsForDp(dp: Float, density: Float): Float {
        if (density <= 0f || scale <= 0f) return 0f
        return (dp * density) / scale
    }

    /**
     * Returns how many Android dp correspond to [worldUnits] on the current screen.
     */
    fun dpForWorldUnits(worldUnits: Float, density: Float): Float {
        if (density <= 0f || scale <= 0f) return 0f
        return (worldUnits * scale) / density
    }
}

object ScreenLayoutCalculator {
    const val MIN_TOUCH_TARGET_DP = 48f
    const val MAX_GESTURE_EXCLUSION_DP = 200f
    const val GESTURE_EXCLUSION_EDGE_WIDTH_DP = 44f
    const val PADDLE_DRAG_EXCLUSION_TOP_WORLD = 220f

    fun calculate(
        screenWidth: Int,
        screenHeight: Int,
        insets: SafeInsetsPx = SafeInsetsPx(),
        worldW: Float = NeonBreakerEngine.WORLD_W,
        worldH: Float = NeonBreakerEngine.WORLD_H,
    ): ScreenLayoutMetrics {
        val sw = screenWidth.coerceAtLeast(1)
        val sh = screenHeight.coerceAtLeast(1)
        val clamped = insets.clamped()

        // Guard against pathological insets exceeding screen size.
        val maxHorizontalInset = (sw * 0.35f).toInt()
        val maxVerticalInset = (sh * 0.35f).toInt()
        val insetLeft = clamped.left.coerceAtMost(maxHorizontalInset)
        val insetRight = clamped.right.coerceAtMost(maxHorizontalInset)
        val insetTop = clamped.top.coerceAtMost(maxVerticalInset)
        val insetBottom = clamped.bottom.coerceAtMost(maxVerticalInset)

        val safeW = max(1f, (sw - insetLeft - insetRight).toFloat())
        val safeH = max(1f, (sh - insetTop - insetBottom).toFloat())
        val scale = min(safeW / worldW, safeH / worldH)

        val worldPxW = worldW * scale
        val worldPxH = worldH * scale

        // Y-up pixel origin of logical (0, 0), centered inside the safe area.
        val originX = insetLeft + (safeW - worldPxW) * 0.5f
        val originY = insetBottom + (safeH - worldPxH) * 0.5f

        val visibleLeft = -originX / scale
        val visibleRight = (sw - originX) / scale
        val visibleBottom = -originY / scale
        val visibleTop = (sh - originY) / scale

        return ScreenLayoutMetrics(
            screenWidth = sw,
            screenHeight = sh,
            insets = SafeInsetsPx(insetLeft, insetTop, insetRight, insetBottom),
            scale = scale,
            originX = originX,
            originY = originY,
            visibleLeft = visibleLeft,
            visibleRight = visibleRight,
            visibleBottom = visibleBottom,
            visibleTop = visibleTop,
        )
    }

    /**
     * Computes left and right system-gesture exclusion rectangles in Android View Y-down pixels
     * covering the lower paddle drag zone. Respects Android's 200dp vertical exclusion cap per edge
     * so system back-swipe remains available along the upper portion of the screen.
     */
    fun paddleGestureExclusionRects(
        layout: ScreenLayoutMetrics,
        density: Float,
    ): List<PixelRect> {
        if (layout.screenWidth <= 0 || layout.screenHeight <= 0 || density <= 0f) return emptyList()
        val maxHeightPx = (MAX_GESTURE_EXCLUSION_DP * density).roundToInt()
            .coerceIn(1, layout.screenHeight)
        val edgeWidthPx = (GESTURE_EXCLUSION_EDGE_WIDTH_DP * density).roundToInt()
            .coerceIn(1, layout.screenWidth / 3)

        val bottomLimit = (layout.screenHeight - layout.insets.bottom).coerceIn(1, layout.screenHeight)
        val desiredTop = floor(layout.worldToScreenY(PADDLE_DRAG_EXCLUSION_TOP_WORLD)).toInt()
            .coerceIn(0, bottomLimit - 1)
        val top = max(desiredTop, bottomLimit - maxHeightPx).coerceIn(0, bottomLimit - 1)
        val bottom = min(bottomLimit, top + maxHeightPx)
        if (bottom <= top) return emptyList()

        return listOf(
            PixelRect(left = 0, top = top, right = edgeWidthPx, bottom = bottom),
            PixelRect(
                left = (layout.screenWidth - edgeWidthPx).coerceAtLeast(0),
                top = top,
                right = layout.screenWidth,
                bottom = bottom,
            ),
        )
    }

    /**
     * Generates deterministic ambient stars across extended margins outside the 540x960 core
     * world so tall displays (20:9+) and wide displays (tablets/split-screen) are seamlessly
     * filled with starfield instead of flat letterbox bands.
     */
    fun generateExtendedBackdropStars(
        seed: Long = 0x4E454F4EL,
        minX: Float = -420f,
        maxX: Float = NeonBreakerEngine.WORLD_W + 420f,
        minY: Float = -380f,
        maxY: Float = NeonBreakerEngine.WORLD_H + 380f,
    ): List<StarEntity> {
        val rng = Random(seed)
        val out = ArrayList<StarEntity>(96)
        val targetCount = 96
        var attempts = 0
        while (out.size < targetCount && attempts < targetCount * 6) {
            attempts++
            val x = minX + rng.nextFloat() * (maxX - minX)
            val y = minY + rng.nextFloat() * (maxY - minY)
            // Engine already populates 0..WORLD_W x 0..PLAY_TOP; fill everywhere else (top HUD
            // extension, bottom extension, and side extensions on wide screens).
            val inCorePlayfield = x >= 0f && x <= NeonBreakerEngine.WORLD_W &&
                y >= 0f && y <= NeonBreakerEngine.PLAY_TOP
            if (inCorePlayfield) continue
            out.add(
                StarEntity(
                    x = x,
                    y = y,
                    r = 1.0f + rng.nextFloat() * 1.3f,
                    phase = rng.nextFloat() * (PI.toFloat() * 2f),
                ),
            )
        }
        return out
    }

    /**
     * Helper to snap a grid start coordinate to a multiple of [step] offset from [anchor],
     * covering [minCoord] seamlessly for edge-to-edge subtle background grid lines.
     */
    fun firstGridCoordinate(minCoord: Float, anchor: Float, step: Float): Float {
        if (step <= 0f) return anchor
        val k = ceil((minCoord - anchor) / step)
        return anchor + k * step
    }
}
