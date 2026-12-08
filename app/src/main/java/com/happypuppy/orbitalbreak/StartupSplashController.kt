package com.happypuppy.orbitalbreak

/**
 * Pure-Kotlin startup splash timing and transition controller (zero Android or libGDX imports).
 */
class StartupSplashController(
    private val fadeInDuration: Float = DEFAULT_FADE_IN_SECONDS,
    private val holdDuration: Float = DEFAULT_HOLD_SECONDS,
    private val fadeOutDuration: Float = DEFAULT_FADE_OUT_SECONDS,
    private val reducedMotionHoldDuration: Float = DEFAULT_REDUCED_MOTION_HOLD_SECONDS,
) {
    private var elapsed: Float = 0f
    private var skipped: Boolean = false
    private var lastReducedMotion: Boolean = false

    val totalDuration: Float
        get() = fadeInDuration + holdDuration + fadeOutDuration

    val isActive: Boolean
        get() {
            if (skipped) return false
            val targetDuration = if (lastReducedMotion) reducedMotionHoldDuration else totalDuration
            return elapsed < targetDuration
        }

    val isRevealingUnderlying: Boolean
        get() {
            if (!isActive || lastReducedMotion || fadeOutDuration <= 0f) return false
            val contentOutEnd = fadeInDuration + holdDuration + fadeOutDuration * 0.5f
            return elapsed >= contentOutEnd
        }

    val contentAlpha: Float
        get() {
            if (!isActive) return 0f
            if (lastReducedMotion) return 1f
            val holdEnd = fadeInDuration + holdDuration
            val contentOutDuration = fadeOutDuration * 0.5f
            return when {
                elapsed < fadeInDuration && fadeInDuration > 0f ->
                    (elapsed / fadeInDuration).coerceIn(0f, 1f)
                elapsed < holdEnd -> 1f
                contentOutDuration > 0f -> {
                    val outElapsed = elapsed - holdEnd
                    (1f - outElapsed / contentOutDuration).coerceIn(0f, 1f)
                }
                else -> 0f
            }
        }

    val backdropAlpha: Float
        get() {
            if (!isActive) return 0f
            if (lastReducedMotion) return 1f
            val backdropOutStart = fadeInDuration + holdDuration + fadeOutDuration * 0.5f
            val backdropOutDuration = fadeOutDuration * 0.5f
            return when {
                elapsed < backdropOutStart -> 1f
                backdropOutDuration > 0f -> {
                    val outElapsed = elapsed - backdropOutStart
                    (1f - outElapsed / backdropOutDuration).coerceIn(0f, 1f)
                }
                else -> 0f
            }
        }

    val contentScale: Float
        get() {
            if (!isActive || lastReducedMotion) return 1f
            if (fadeInDuration <= 0f || elapsed >= fadeInDuration) return 1f
            val t = (elapsed / fadeInDuration).coerceIn(0f, 1f)
            val eased = 1f - (1f - t) * (1f - t) * (1f - t)
            return MIN_CONTENT_SCALE + (1f - MIN_CONTENT_SCALE) * eased
        }

    val progress: Float
        get() {
            if (skipped) return 1f
            val visibleDuration = if (lastReducedMotion) {
                reducedMotionHoldDuration
            } else {
                fadeInDuration + holdDuration
            }
            if (visibleDuration <= 0f) return 1f
            return (elapsed / visibleDuration).coerceIn(0f, 1f)
        }

    fun step(rawDt: Float, reducedMotion: Boolean = false) {
        lastReducedMotion = reducedMotion
        if (!isActive) return
        val dt = rawDt.coerceIn(0f, MAX_STEP_DT)
        elapsed += dt
    }

    fun skip(): Boolean {
        if (!isActive) return false
        skipped = true
        return true
    }

    companion object {
        const val DEFAULT_FADE_IN_SECONDS = 0.22f
        const val DEFAULT_HOLD_SECONDS = 0.90f
        const val DEFAULT_FADE_OUT_SECONDS = 0.28f
        const val DEFAULT_REDUCED_MOTION_HOLD_SECONDS = 0.95f
        const val MAX_STEP_DT = 0.05f
        const val MIN_CONTENT_SCALE = 0.94f
        const val DEFAULT_SYSTEM_SPLASH_MAX_HOLD_MS = 1_200L

        fun shouldHoldSystemSplash(
            firstFrameRendered: Boolean,
            elapsedMs: Long,
            maxHoldMs: Long = DEFAULT_SYSTEM_SPLASH_MAX_HOLD_MS,
        ): Boolean {
            if (firstFrameRendered) return false
            if (maxHoldMs <= 0L) return false
            return elapsedMs.coerceAtLeast(0L) < maxHoldMs
        }
    }
}
