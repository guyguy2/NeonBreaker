package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NeonBreakerAudioControllerTest {
    private data class PlayedCall(
        val name: String,
        val volume: Float,
        val pitch: Float,
        val pan: Float,
    )

    private data class VibrationCall(
        val ms: Int,
        val amplitude: Int,
    )

    private class FakeAudioBackend : NeonBreakerAudioBackend {
        val loadedSounds = mutableListOf<Pair<String, String>>()
        val loadedMusic = mutableListOf<Pair<String, Float>>()
        val played = mutableListOf<PlayedCall>()
        val vibrations = mutableListOf<VibrationCall>()
        var musicPlayCount = 0
        var musicPauseCount = 0
        var musicStopCount = 0
        var isMusicPlaying = false
        var stopAllSoundsCount = 0
        var disposeCount = 0
        var nowMillis = 1_000L

        override fun loadSound(name: String, path: String): Boolean {
            loadedSounds += name to path
            return true
        }

        override fun playSound(name: String, volume: Float, pitch: Float, pan: Float) {
            played += PlayedCall(name, volume, pitch, pan)
        }

        override fun stopAllSounds() {
            stopAllSoundsCount++
        }

        override fun loadMusic(path: String, volume: Float): Boolean {
            loadedMusic += path to volume
            return true
        }

        override fun playMusic() {
            musicPlayCount++
            isMusicPlaying = true
        }

        override fun pauseMusic() {
            musicPauseCount++
            isMusicPlaying = false
        }

        override fun stopMusic() {
            musicStopCount++
            isMusicPlaying = false
        }

        override fun vibrate(ms: Int, amplitude: Int) {
            vibrations += VibrationCall(ms, amplitude)
        }

        override fun nowMs(): Long = nowMillis

        override fun dispose() {
            disposeCount++
            isMusicPlaying = false
        }
    }

    private fun newController(seed: Int = 7): Pair<NeonBreakerAudioController, FakeAudioBackend> {
        val backend = FakeAudioBackend()
        val controller = NeonBreakerAudioController(backend, Random(seed)).apply {
            load()
        }
        return controller to backend
    }

    @Test
    fun loadsAllRequiredSfxAndLoopingBgm() {
        val (_, backend) = newController()
        val expected = NeonBreakerAudioController.REQUIRED_SFX_NAMES.map { it to "sfx/$it.wav" }
        assertEquals(expected, backend.loadedSounds)
        assertEquals(
            listOf(NeonBreakerAudioController.BGM_ASSET_PATH to NeonBreakerAudioController.BGM_VOLUME),
            backend.loadedMusic,
        )
    }

    @Test
    fun routesAllGameplayAndUiEventsToExpectedSfxAndHaptics() {
        val (controller, backend) = newController()
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        assertTrue(backend.isMusicPlaying)

        controller.playUiTap()
        backend.nowMillis += 200L
        controller.handleEvents(
            listOf(
                NeonBreakerEvent.PaddleHit(x = 270f, relativeOffset = 0f),
                NeonBreakerEvent.ArmoredBrickHit(x = 135f, combo = 1),
                NeonBreakerEvent.BrickHit(x = 405f, combo = 2),
                NeonBreakerEvent.BrickBroken(x = 405f, combo = 2, brickType = BrickType.NORMAL),
                NeonBreakerEvent.MultiballTriggered(x = 270f),
                NeonBreakerEvent.WaveCleared(newWave = 2),
                NeonBreakerEvent.LifeLost(remainingLives = 2),
            )
        )

        assertEquals(
            listOf(
                NeonBreakerAudioController.SFX_UI_TAP,
                NeonBreakerAudioController.SFX_PADDLE_HIT,
                NeonBreakerAudioController.SFX_ARMORED_BRICK_HIT,
                NeonBreakerAudioController.SFX_BRICK_HIT,
                NeonBreakerAudioController.SFX_BRICK_BREAK,
                NeonBreakerAudioController.SFX_MULTIBALL,
                NeonBreakerAudioController.SFX_WAVE_CLEAR,
                NeonBreakerAudioController.SFX_LIFE_LOST,
            ),
            backend.played.map { it.name },
        )

        // Only BrickBroken and LifeLost vibrate
        assertEquals(
            listOf(
                VibrationCall(
                    NeonBreakerAudioController.HAPTIC_BRICK_BREAK_MS,
                    NeonBreakerAudioController.HAPTIC_BRICK_BREAK_AMPLITUDE,
                ),
                VibrationCall(
                    NeonBreakerAudioController.HAPTIC_LIFE_LOST_MS,
                    NeonBreakerAudioController.HAPTIC_LIFE_LOST_AMPLITUDE,
                ),
            ),
            backend.vibrations,
        )
    }

    @Test
    fun finalLifeLostWithGameOverPlaysGameOverStopsMusicAndVibratesWithoutOverlap() {
        val (controller, backend) = newController()
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        assertTrue(backend.isMusicPlaying)

        controller.handleEvents(
            listOf(
                NeonBreakerEvent.LifeLost(remainingLives = 0),
                NeonBreakerEvent.GameOver,
            )
        )

        assertEquals(listOf(NeonBreakerAudioController.SFX_GAME_OVER), backend.played.map { it.name })
        assertEquals(1, backend.vibrations.size)
        assertEquals(NeonBreakerAudioController.HAPTIC_LIFE_LOST_MS, backend.vibrations.single().ms)
        assertFalse(backend.isMusicPlaying)
        assertEquals(1, backend.musicStopCount)
    }

    @Test
    fun settingsTogglesGateAudioAndHapticsIndependently() {
        val (controller, backend) = newController()
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        assertTrue(backend.isMusicPlaying)

        // Disable sound while keeping haptics enabled
        controller.applySettings(NeonBreakerSettings(soundEnabled = false, hapticsEnabled = true))
        assertFalse(backend.isMusicPlaying)
        assertEquals(1, backend.stopAllSoundsCount)

        controller.playUiTap()
        controller.handleEvents(
            listOf(
                NeonBreakerEvent.BrickHit(x = 270f, combo = 1),
                NeonBreakerEvent.BrickBroken(x = 270f, combo = 1, brickType = BrickType.NORMAL),
            )
        )
        assertTrue("Sound off must suppress all SFX", backend.played.isEmpty())
        assertEquals("Haptics on must still vibrate on brick break", 1, backend.vibrations.size)

        // Re-enable sound and disable haptics
        backend.nowMillis += 200L
        controller.applySettings(NeonBreakerSettings(soundEnabled = true, hapticsEnabled = false))
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        assertTrue(backend.isMusicPlaying)

        controller.handleEvents(
            listOf(
                NeonBreakerEvent.BrickBroken(x = 270f, combo = 1, brickType = BrickType.NORMAL),
                NeonBreakerEvent.LifeLost(remainingLives = 1),
            )
        )
        assertEquals(
            listOf(NeonBreakerAudioController.SFX_BRICK_BREAK, NeonBreakerAudioController.SFX_LIFE_LOST),
            backend.played.map { it.name },
        )
        assertEquals("Haptics off must suppress vibrations", 1, backend.vibrations.size)
    }

    @Test
    fun musicLifecycleRespectsSplashPauseModalsAndAppPauseResume() {
        val (controller, backend) = newController()

        // Splash and title stay silent
        controller.updateMusicState(GameState.READY, modalOpen = false, splashActive = true)
        controller.updateMusicState(GameState.READY, modalOpen = false, splashActive = false)
        assertFalse(backend.isMusicPlaying)
        assertEquals(0, backend.musicPlayCount)

        // Playing starts BGM once (repeated frame calls are no-ops)
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        assertTrue(backend.isMusicPlaying)
        assertEquals(1, backend.musicPlayCount)

        // Pause pauses BGM
        controller.updateMusicState(GameState.PAUSED, modalOpen = false, splashActive = false)
        assertFalse(backend.isMusicPlaying)
        assertEquals(1, backend.musicPauseCount)

        // Resume resumes BGM
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        assertTrue(backend.isMusicPlaying)
        assertEquals(2, backend.musicPlayCount)

        // Modal open during play pauses BGM
        controller.updateMusicState(GameState.PLAYING, modalOpen = true, splashActive = false)
        assertFalse(backend.isMusicPlaying)
        assertEquals(2, backend.musicPauseCount)

        // Resume play, then Android onPause() stops SFX and pauses BGM
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        assertTrue(backend.isMusicPlaying)
        controller.onAppPause()
        assertFalse(backend.isMusicPlaying)
        assertEquals(3, backend.musicPauseCount)
        assertEquals(1, backend.stopAllSoundsCount)

        // While appPaused, updateMusicState must not restart music
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        assertFalse(backend.isMusicPlaying)

        // Android onResume() while engine auto-paused keeps music paused until user resumes
        controller.onAppResume()
        controller.updateMusicState(GameState.PAUSED, modalOpen = false, splashActive = false)
        assertFalse(backend.isMusicPlaying)

        // Returning to Title stops music cleanly
        controller.updateMusicState(GameState.READY, modalOpen = false, splashActive = false)
        assertEquals(1, backend.musicStopCount)
    }

    @Test
    fun appResumeReconcilesMusicWhenPlatformAutoResumesWhileGameIsPaused() {
        val (controller, backend) = newController()
        controller.updateMusicState(GameState.PLAYING, modalOpen = false, splashActive = false)
        assertTrue(backend.isMusicPlaying)

        controller.onAppPause()
        assertFalse(backend.isMusicPlaying)

        // Simulate libGDX DefaultAndroidAudio.resume() automatically restarting MediaPlayer
        // on Android onResume() before our game's resume() reconciles music state.
        backend.isMusicPlaying = true
        controller.onAppResume()
        controller.updateMusicState(GameState.PAUSED, modalOpen = false, splashActive = false)

        assertFalse(
            "Music must be re-paused on app resume when game is auto-paused",
            backend.isMusicPlaying,
        )
    }

    @Test
    fun stereoPanComboPitchCooldownsAndDisposeBehaveCorrectly() {
        assertEquals(-0.45f, NeonBreakerAudioController.worldXToPan(0f), 0.0001f)
        assertEquals(0.0f, NeonBreakerAudioController.worldXToPan(NeonBreakerEngine.WORLD_W * 0.5f), 0.0001f)
        assertEquals(0.45f, NeonBreakerAudioController.worldXToPan(NeonBreakerEngine.WORLD_W), 0.0001f)

        assertTrue(
            NeonBreakerAudioController.comboToPitch(6) > NeonBreakerAudioController.comboToPitch(1),
        )
        assertEquals(
            NeonBreakerAudioController.comboToPitch(6),
            NeonBreakerAudioController.comboToPitch(12),
            0.0001f,
        )

        val (controller, backend) = newController()
        // Rapid consecutive brick breaks within cooldown throttle both SFX and haptics
        controller.handleEvents(
            listOf(
                NeonBreakerEvent.BrickBroken(x = 100f, combo = 1, brickType = BrickType.NORMAL),
                NeonBreakerEvent.BrickBroken(x = 120f, combo = 2, brickType = BrickType.NORMAL),
            )
        )
        assertEquals(1, backend.played.size)
        assertEquals(1, backend.vibrations.size)

        // After cooldown elapses, subsequent break fires normally
        backend.nowMillis += 60L
        controller.handleEvents(
            listOf(NeonBreakerEvent.BrickBroken(x = 440f, combo = 3, brickType = BrickType.NORMAL))
        )
        assertEquals(2, backend.played.size)
        assertEquals(2, backend.vibrations.size)

        // Dispose delegates and silences subsequent playback
        controller.dispose()
        assertEquals(1, backend.disposeCount)
        backend.nowMillis += 200L
        controller.playUiTap()
        assertEquals(2, backend.played.size)
    }

    @Test
    fun routesSpecialBrickAndPowerUpEventsToMatchingSfxAndHaptics() {
        val (controller, backend) = newController()
        controller.handleEvents(
            listOf(
                NeonBreakerEvent.LaserFired(x = 180f),
                NeonBreakerEvent.ExplosionTriggered(x = 270f, chainDepth = 1),
            )
        )
        backend.nowMillis += 100L
        controller.handleEvents(
            listOf(
                NeonBreakerEvent.PowerUpCollected(x = 320f, type = PowerUpType.EXPAND),
                NeonBreakerEvent.ShieldBounce(x = 270f, remainingCharges = 1),
            )
        )
        backend.nowMillis += 100L
        controller.handleEvents(
            listOf(
                NeonBreakerEvent.PowerUpCollected(x = 270f, type = PowerUpType.EXTRA_LIFE),
            )
        )

        assertEquals(
            listOf(
                NeonBreakerAudioController.SFX_LASER_FIRE,
                NeonBreakerAudioController.SFX_EXPLOSION,
                NeonBreakerAudioController.SFX_POWERUP_PICKUP,
                NeonBreakerAudioController.SFX_SHIELD_BOUNCE,
                NeonBreakerAudioController.SFX_EXTRA_LIFE,
            ),
            backend.played.map { it.name },
        )
        // Explosion (t=1000), PowerUpCollected (t=1100; ShieldBounce shares cooldown window at t=1100), ExtraLife (t=1200)
        assertEquals(3, backend.vibrations.size)
        assertEquals(NeonBreakerAudioController.HAPTIC_EXPLOSION_MS, backend.vibrations[0].ms)
        assertEquals(NeonBreakerAudioController.HAPTIC_POWERUP_MS, backend.vibrations[1].ms)
        assertEquals(NeonBreakerAudioController.HAPTIC_POWERUP_MS, backend.vibrations[2].ms)
    }
}
