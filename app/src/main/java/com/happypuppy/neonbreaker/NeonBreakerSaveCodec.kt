package com.happypuppy.neonbreaker

data class NeonBreakerSettings(
    val soundEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val reducedMotion: Boolean = false,
)

data class NeonBreakerProgress(
    val highScore: Int = 0,
    val bestCombo: Int = 0,
    val settings: NeonBreakerSettings = NeonBreakerSettings(),
)

/**
 * Corruption-safe pure-Kotlin save codec for Neon Breaker progress and settings.
 * Zero android.* or com.badlogic.gdx.* imports so JVM unit tests run directly.
 */
object NeonBreakerSaveCodec {
    const val FORMAT_VERSION = 1

    fun encode(progress: NeonBreakerProgress): String {
        val sb = StringBuilder(128)
        sb.append("v=").append(FORMAT_VERSION).append('\n')
        sb.append("high_score=").append(progress.highScore.coerceAtLeast(0)).append('\n')
        sb.append("best_combo=").append(progress.bestCombo.coerceAtLeast(0)).append('\n')
        val s = progress.settings
        sb.append("sound=").append(s.soundEnabled).append('\n')
        sb.append("haptics=").append(s.hapticsEnabled).append('\n')
        sb.append("reduced_motion=").append(s.reducedMotion).append('\n')
        return sb.toString()
    }

    fun decode(raw: String?): NeonBreakerProgress {
        if (raw.isNullOrBlank()) return NeonBreakerProgress()
        return try {
            val map = HashMap<String, String>(8)
            for (line in raw.lineSequence()) {
                val eq = line.indexOf('=')
                if (eq > 0 && eq < line.length - 1) {
                    val key = line.substring(0, eq).trim()
                    val value = line.substring(eq + 1).trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) {
                        map[key] = value
                    }
                }
            }
            if (map.isEmpty()) return NeonBreakerProgress()

            val highScore = (map["high_score"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
            val bestCombo = (map["best_combo"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
            val settings = NeonBreakerSettings(
                soundEnabled = parseBool(map["sound"], true),
                hapticsEnabled = parseBool(map["haptics"], true),
                reducedMotion = parseBool(map["reduced_motion"], false),
            )

            NeonBreakerProgress(
                highScore = highScore,
                bestCombo = bestCombo,
                settings = settings,
            )
        } catch (_: Exception) {
            NeonBreakerProgress()
        }
    }

    fun migrateLegacy(
        legacyHighScore: Int,
        legacyReducedMotion: Boolean,
    ): NeonBreakerProgress = NeonBreakerProgress(
        highScore = legacyHighScore.coerceAtLeast(0),
        bestCombo = 0,
        settings = NeonBreakerSettings(
            soundEnabled = true,
            hapticsEnabled = true,
            reducedMotion = legacyReducedMotion,
        ),
    )

    private fun parseBool(value: String?, default: Boolean): Boolean = when (value?.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> default
    }
}
