package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeonBreakerSaveCodecTest {
    @Test
    fun encodeAndDecodeRoundTripPreservesAllFields() {
        val original = NeonBreakerProgress(
            highScore = 12450,
            bestCombo = 9,
            settings = NeonBreakerSettings(
                soundEnabled = false,
                hapticsEnabled = true,
                reducedMotion = true,
            ),
        )
        val encoded = NeonBreakerSaveCodec.encode(original)
        assertTrue(encoded.contains("v=${NeonBreakerSaveCodec.FORMAT_VERSION}"))
        assertEquals(original, NeonBreakerSaveCodec.decode(encoded))
    }

    @Test
    fun decodeNullBlankAndGarbageReturnsDefaultsWithoutThrowing() {
        val defaults = NeonBreakerProgress()
        assertEquals(defaults, NeonBreakerSaveCodec.decode(null))
        assertEquals(defaults, NeonBreakerSaveCodec.decode(""))
        assertEquals(defaults, NeonBreakerSaveCodec.decode("   \n\t  "))
        assertEquals(defaults, NeonBreakerSaveCodec.decode("not valid data at all\n===bad\n"))
        assertEquals(defaults, NeonBreakerSaveCodec.decode("key_without_value=\n=value_without_key"))
    }

    @Test
    fun encodeAndDecodeClampNegativeAndNonNumericValues() {
        val negativeEncoded = NeonBreakerSaveCodec.encode(
            NeonBreakerProgress(highScore = -500, bestCombo = -12),
        )
        val decodedEncoded = NeonBreakerSaveCodec.decode(negativeEncoded)
        assertEquals(0, decodedEncoded.highScore)
        assertEquals(0, decodedEncoded.bestCombo)

        val corruptRaw = """
            v=1
            high_score=-999
            best_combo=not_a_number
            sound=invalid_token
            haptics=maybe
            reduced_motion=???
            malformed_line_without_equals
        """.trimIndent()
        val decodedCorrupt = NeonBreakerSaveCodec.decode(corruptRaw)
        assertEquals(0, decodedCorrupt.highScore)
        assertEquals(0, decodedCorrupt.bestCombo)
        assertTrue(decodedCorrupt.settings.soundEnabled)
        assertTrue(decodedCorrupt.settings.hapticsEnabled)
        assertFalse(decodedCorrupt.settings.reducedMotion)
    }

    @Test
    fun decodeParsesBooleanTokensCaseInsensitively() {
        val rawNumericAndCaps = """
            high_score=420
            best_combo=4
            sound=0
            haptics=FALSE
            reduced_motion=1
        """.trimIndent()
        val parsed = NeonBreakerSaveCodec.decode(rawNumericAndCaps)
        assertEquals(420, parsed.highScore)
        assertEquals(4, parsed.bestCombo)
        assertFalse(parsed.settings.soundEnabled)
        assertFalse(parsed.settings.hapticsEnabled)
        assertTrue(parsed.settings.reducedMotion)

        val rawTrueTokens = """
            sound=TRUE
            haptics=1
            reduced_motion=False
        """.trimIndent()
        val parsedTrue = NeonBreakerSaveCodec.decode(rawTrueTokens)
        assertTrue(parsedTrue.settings.soundEnabled)
        assertTrue(parsedTrue.settings.hapticsEnabled)
        assertFalse(parsedTrue.settings.reducedMotion)
    }

    @Test
    fun migrateLegacyClampsNegativeScoreAndPreservesReducedMotion() {
        val migrated = NeonBreakerSaveCodec.migrateLegacy(
            legacyHighScore = 3200,
            legacyReducedMotion = true,
        )
        assertEquals(3200, migrated.highScore)
        assertEquals(0, migrated.bestCombo)
        assertTrue(migrated.settings.soundEnabled)
        assertTrue(migrated.settings.hapticsEnabled)
        assertTrue(migrated.settings.reducedMotion)

        val clamped = NeonBreakerSaveCodec.migrateLegacy(
            legacyHighScore = -50,
            legacyReducedMotion = false,
        )
        assertEquals(0, clamped.highScore)
        assertEquals(0, clamped.bestCombo)
        assertTrue(clamped.settings.soundEnabled)
        assertTrue(clamped.settings.hapticsEnabled)
        assertFalse(clamped.settings.reducedMotion)
    }
}
