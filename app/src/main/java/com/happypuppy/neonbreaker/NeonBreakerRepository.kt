package com.happypuppy.neonbreaker

import com.badlogic.gdx.Gdx

/**
 * Thin libGDX Preferences persistence wrapper backed by [NeonBreakerSaveCodec].
 * Never throws on corrupt or unreadable preferences so gameplay is never interrupted.
 */
class NeonBreakerRepository {
    companion object {
        const val PREFS_NAME = "neon_breaker_prefs"
        const val KEY_SAVE_DATA = "save_v1"
        const val LEGACY_HIGH_SCORE = "high_score"
        const val LEGACY_REDUCED_MOTION = "reduced_motion"
    }

    fun loadProgress(): NeonBreakerProgress {
        return try {
            val prefs = Gdx.app.getPreferences(PREFS_NAME)
            val raw = prefs.getString(KEY_SAVE_DATA, "")
            if (!raw.isNullOrBlank()) {
                NeonBreakerSaveCodec.decode(raw)
            } else if (prefs.contains(LEGACY_HIGH_SCORE) || prefs.contains(LEGACY_REDUCED_MOTION)) {
                val legacyHighScore = prefs.getInteger(LEGACY_HIGH_SCORE, 0)
                val legacyReducedMotion = prefs.getBoolean(LEGACY_REDUCED_MOTION, false)
                NeonBreakerSaveCodec.migrateLegacy(
                    legacyHighScore = legacyHighScore,
                    legacyReducedMotion = legacyReducedMotion,
                )
            } else {
                NeonBreakerProgress()
            }
        } catch (_: Exception) {
            NeonBreakerProgress()
        }
    }

    fun saveProgress(progress: NeonBreakerProgress) {
        try {
            val prefs = Gdx.app.getPreferences(PREFS_NAME)
            prefs.putString(KEY_SAVE_DATA, NeonBreakerSaveCodec.encode(progress))
            prefs.flush()
        } catch (_: Exception) {
            // Ignore persistence failures so gameplay is never interrupted.
        }
    }
}
