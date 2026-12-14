package com.happypuppy.neonbreaker

import kotlin.random.Random

/**
 * Backend abstraction so [NeonBreakerAudioController] (SFX routing, cooldowns, stereo pan,
 * combo pitch scaling, music lifecycle, and haptics gating) is 100% pure Kotlin and
 * unit-testable on the JVM without Android or libGDX runtime dependencies.
 */
interface NeonBreakerAudioBackend {
    fun loadSound(name: String, path: String): Boolean
    fun playSound(name: String, volume: Float, pitch: Float, pan: Float)
    fun stopAllSounds()
    fun loadMusic(path: String, volume: Float): Boolean
    fun playMusic()
    fun pauseMusic()
    fun stopMusic()
    fun vibrate(ms: Int, amplitude: Int)
    fun nowMs(): Long
    fun dispose()
}

private enum class MusicPlaybackState {
    STOPPED,
    PLAYING,
    PAUSED,
}

/**
 * Pure-Kotlin audio and haptics controller for Neon Breaker.
 * Zero android.* or com.badlogic.gdx.* imports so JVM unit tests run directly.
 */
class NeonBreakerAudioController(
    private val backend: NeonBreakerAudioBackend,
    private val rng: Random = Random(42),
) {
    private val loadedSounds = HashSet<String>(24)
    private val lastPlayedMs = HashMap<String, Long>(24)
    private var lastBrickHapticMs: Long = Long.MIN_VALUE / 4
    private var lastSpecialHapticMs: Long = Long.MIN_VALUE / 4

    private var musicLoaded: Boolean = false
    private var musicState: MusicPlaybackState = MusicPlaybackState.STOPPED
    private var appPaused: Boolean = false
    private var forceMusicSync: Boolean = false

    var soundEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                backend.stopAllSounds()
                if (musicState == MusicPlaybackState.PLAYING) {
                    backend.pauseMusic()
                    musicState = MusicPlaybackState.PAUSED
                }
            }
        }

    var hapticsEnabled: Boolean = true

    fun load() {
        loadedSounds.clear()
        lastPlayedMs.clear()
        for (name in REQUIRED_SFX_NAMES) {
            if (backend.loadSound(name, "sfx/$name.wav")) {
                loadedSounds.add(name)
            }
        }
        musicLoaded = backend.loadMusic(BGM_ASSET_PATH, BGM_VOLUME)
        musicState = MusicPlaybackState.STOPPED
    }

    fun applySettings(settings: NeonBreakerSettings) {
        soundEnabled = settings.soundEnabled
        hapticsEnabled = settings.hapticsEnabled
    }

    fun updateMusicState(
        gameState: GameState,
        modalOpen: Boolean,
        splashActive: Boolean,
    ) {
        if (!musicLoaded) return
        val desired = when {
            appPaused -> if (musicState == MusicPlaybackState.PLAYING) MusicPlaybackState.PAUSED else musicState
            splashActive || gameState == GameState.READY || gameState == GameState.GAME_OVER ->
                MusicPlaybackState.STOPPED
            !soundEnabled || gameState == GameState.PAUSED || modalOpen ->
                if (musicState == MusicPlaybackState.STOPPED) MusicPlaybackState.STOPPED else MusicPlaybackState.PAUSED
            gameState == GameState.PLAYING -> MusicPlaybackState.PLAYING
            else -> MusicPlaybackState.STOPPED
        }
        transitionMusic(desired)
    }

    fun onAppPause() {
        appPaused = true
        backend.stopAllSounds()
        if (musicLoaded) {
            backend.pauseMusic()
            if (musicState == MusicPlaybackState.PLAYING) {
                musicState = MusicPlaybackState.PAUSED
            }
        }
    }

    fun onAppResume() {
        appPaused = false
        forceMusicSync = true
    }

    fun handleEvents(events: List<NeonBreakerEvent>) {
        for (i in 0 until events.size) {
            when (val ev = events[i]) {
                is NeonBreakerEvent.PaddleHit -> {
                    val basePitch = 1.0f + ev.relativeOffset.coerceIn(-1f, 1f) * 0.08f
                    play(
                        name = SFX_PADDLE_HIT,
                        volume = 0.88f,
                        cooldownMs = 35L,
                        basePitch = basePitch,
                        pitchJitter = 0.03f,
                        pan = worldXToPan(ev.x),
                    )
                }
                is NeonBreakerEvent.BrickHit -> {
                    play(
                        name = SFX_BRICK_HIT,
                        volume = 0.64f,
                        cooldownMs = 35L,
                        basePitch = comboToPitch(ev.combo),
                        pitchJitter = 0.02f,
                        pan = worldXToPan(ev.x),
                    )
                }
                is NeonBreakerEvent.ArmoredBrickHit -> {
                    play(
                        name = SFX_ARMORED_BRICK_HIT,
                        volume = 0.90f,
                        cooldownMs = 40L,
                        basePitch = 1.0f,
                        pitchJitter = 0.05f,
                        pan = worldXToPan(ev.x),
                    )
                }
                is NeonBreakerEvent.BrickBroken -> {
                    val isInstantSpecial =
                        ev.brickType == BrickType.MULTIBALL || ev.brickType == BrickType.EXPLOSIVE
                    play(
                        name = SFX_BRICK_BREAK,
                        volume = if (isInstantSpecial) 0.72f else 0.76f,
                        cooldownMs = 40L,
                        basePitch = 1.0f + (ev.combo.coerceIn(1, 6) - 1) * 0.03f,
                        pitchJitter = 0.05f,
                        pan = worldXToPan(ev.x),
                    )
                    vibrateBrickBreak()
                }
                is NeonBreakerEvent.MultiballTriggered -> {
                    play(
                        name = SFX_MULTIBALL,
                        volume = 0.95f,
                        cooldownMs = 100L,
                        basePitch = 1.0f,
                        pitchJitter = 0f,
                        pan = worldXToPan(ev.x),
                    )
                }
                is NeonBreakerEvent.ExplosionTriggered -> {
                    play(
                        name = SFX_EXPLOSION,
                        volume = 0.96f,
                        cooldownMs = 70L,
                        basePitch = (1.0f + ev.chainDepth * 0.06f).coerceAtMost(1.30f),
                        pitchJitter = 0.03f,
                        pan = worldXToPan(ev.x),
                    )
                    vibrateSpecial(HAPTIC_EXPLOSION_MS, HAPTIC_EXPLOSION_AMPLITUDE)
                }
                is NeonBreakerEvent.LaserFired -> {
                    play(
                        name = SFX_LASER_FIRE,
                        volume = 0.62f,
                        cooldownMs = 80L,
                        basePitch = 1.0f,
                        pitchJitter = 0.04f,
                        pan = worldXToPan(ev.x),
                    )
                }
                is NeonBreakerEvent.PowerUpCollected -> {
                    if (ev.type == PowerUpType.EXTRA_LIFE) {
                        play(
                            name = SFX_EXTRA_LIFE,
                            volume = 0.95f,
                            cooldownMs = 120L,
                            basePitch = 1.0f,
                            pitchJitter = 0f,
                            pan = worldXToPan(ev.x),
                        )
                    } else {
                        play(
                            name = SFX_POWERUP_PICKUP,
                            volume = 0.92f,
                            cooldownMs = 60L,
                            basePitch = 1.0f,
                            pitchJitter = 0.02f,
                            pan = worldXToPan(ev.x),
                        )
                    }
                    vibrateSpecial(HAPTIC_POWERUP_MS, HAPTIC_POWERUP_AMPLITUDE)
                }
                is NeonBreakerEvent.ShieldBounce -> {
                    play(
                        name = SFX_SHIELD_BOUNCE,
                        volume = 0.90f,
                        cooldownMs = 60L,
                        basePitch = if (ev.remainingCharges == 0) 0.92f else 1.04f,
                        pitchJitter = 0.02f,
                        pan = worldXToPan(ev.x),
                    )
                    vibrateSpecial(HAPTIC_POWERUP_MS, HAPTIC_POWERUP_AMPLITUDE)
                }
                is NeonBreakerEvent.WaveCleared -> {
                    play(
                        name = SFX_WAVE_CLEAR,
                        volume = 0.96f,
                        cooldownMs = 150L,
                        basePitch = 1.0f,
                        pitchJitter = 0f,
                        pan = 0f,
                    )
                }
                is NeonBreakerEvent.LifeLost -> {
                    vibrateLifeLost()
                    if (ev.remainingLives > 0) {
                        play(
                            name = SFX_LIFE_LOST,
                            volume = 0.94f,
                            cooldownMs = 120L,
                            basePitch = 1.0f,
                            pitchJitter = 0.02f,
                            pan = 0f,
                        )
                    }
                }
                NeonBreakerEvent.GameOver -> {
                    transitionMusic(MusicPlaybackState.STOPPED)
                    play(
                        name = SFX_GAME_OVER,
                        volume = 0.96f,
                        cooldownMs = 150L,
                        basePitch = 1.0f,
                        pitchJitter = 0f,
                        pan = 0f,
                    )
                }
            }
        }
    }

    fun playUiTap() {
        play(
            name = SFX_UI_TAP,
            volume = 0.75f,
            cooldownMs = 35L,
            basePitch = 1.0f,
            pitchJitter = 0.02f,
            pan = 0f,
        )
    }

    fun playPaddleLaunch(worldX: Float) {
        play(
            name = SFX_PADDLE_HIT,
            volume = 0.84f,
            cooldownMs = 35L,
            basePitch = 1.04f,
            pitchJitter = 0.02f,
            pan = worldXToPan(worldX),
        )
    }

    fun dispose() {
        loadedSounds.clear()
        lastPlayedMs.clear()
        musicLoaded = false
        musicState = MusicPlaybackState.STOPPED
        backend.dispose()
    }

    private fun transitionMusic(target: MusicPlaybackState) {
        if (!musicLoaded) return
        if (target == musicState && !forceMusicSync) return
        forceMusicSync = false
        when (target) {
            MusicPlaybackState.PLAYING -> backend.playMusic()
            MusicPlaybackState.PAUSED -> backend.pauseMusic()
            MusicPlaybackState.STOPPED -> backend.stopMusic()
        }
        musicState = target
    }

    private fun play(
        name: String,
        volume: Float,
        cooldownMs: Long,
        basePitch: Float,
        pitchJitter: Float,
        pan: Float,
    ) {
        if (!soundEnabled || appPaused) return
        if (name !in loadedSounds) return
        val now = backend.nowMs()
        val prev = lastPlayedMs[name]
        if (prev != null && now - prev < cooldownMs) return
        lastPlayedMs[name] = now
        val jitter = if (pitchJitter > 0f) (rng.nextFloat() * 2f - 1f) * pitchJitter else 0f
        val pitch = (basePitch + jitter).coerceIn(0.5f, 2.0f)
        backend.playSound(name, volume.coerceIn(0f, 1f), pitch, pan.coerceIn(-1f, 1f))
    }

    private fun vibrateBrickBreak() {
        if (!hapticsEnabled || appPaused) return
        val now = backend.nowMs()
        if (now - lastBrickHapticMs < HAPTIC_BRICK_BREAK_COOLDOWN_MS) return
        lastBrickHapticMs = now
        backend.vibrate(HAPTIC_BRICK_BREAK_MS, HAPTIC_BRICK_BREAK_AMPLITUDE)
    }

    private fun vibrateSpecial(ms: Int, amplitude: Int) {
        if (!hapticsEnabled || appPaused) return
        val now = backend.nowMs()
        if (now - lastSpecialHapticMs < HAPTIC_SPECIAL_COOLDOWN_MS) return
        lastSpecialHapticMs = now
        backend.vibrate(ms, amplitude)
    }

    private fun vibrateLifeLost() {
        if (!hapticsEnabled || appPaused) return
        backend.vibrate(HAPTIC_LIFE_LOST_MS, HAPTIC_LIFE_LOST_AMPLITUDE)
    }

    companion object {
        const val SFX_PADDLE_HIT = "paddle_hit"
        const val SFX_BRICK_HIT = "brick_hit"
        const val SFX_ARMORED_BRICK_HIT = "armored_brick_hit"
        const val SFX_BRICK_BREAK = "brick_break"
        const val SFX_MULTIBALL = "multiball"
        const val SFX_EXPLOSION = "explosion"
        const val SFX_LASER_FIRE = "laser_fire"
        const val SFX_POWERUP_PICKUP = "powerup_pickup"
        const val SFX_SHIELD_BOUNCE = "shield_bounce"
        const val SFX_EXTRA_LIFE = "extra_life"
        const val SFX_LIFE_LOST = "life_lost"
        const val SFX_WAVE_CLEAR = "wave_clear"
        const val SFX_GAME_OVER = "game_over"
        const val SFX_UI_TAP = "ui_tap"

        val REQUIRED_SFX_NAMES: List<String> = listOf(
            SFX_PADDLE_HIT,
            SFX_BRICK_HIT,
            SFX_ARMORED_BRICK_HIT,
            SFX_BRICK_BREAK,
            SFX_MULTIBALL,
            SFX_EXPLOSION,
            SFX_LASER_FIRE,
            SFX_POWERUP_PICKUP,
            SFX_SHIELD_BOUNCE,
            SFX_EXTRA_LIFE,
            SFX_LIFE_LOST,
            SFX_WAVE_CLEAR,
            SFX_GAME_OVER,
            SFX_UI_TAP,
        )

        const val BGM_ASSET_PATH = "music/neon_pulse.wav"
        const val BGM_VOLUME = 0.42f

        const val HAPTIC_BRICK_BREAK_MS = 14
        const val HAPTIC_BRICK_BREAK_AMPLITUDE = 72
        const val HAPTIC_BRICK_BREAK_COOLDOWN_MS = 45L

        const val HAPTIC_POWERUP_MS = 18
        const val HAPTIC_POWERUP_AMPLITUDE = 96
        const val HAPTIC_EXPLOSION_MS = 24
        const val HAPTIC_EXPLOSION_AMPLITUDE = 115
        const val HAPTIC_SPECIAL_COOLDOWN_MS = 50L

        const val HAPTIC_LIFE_LOST_MS = 38
        const val HAPTIC_LIFE_LOST_AMPLITUDE = 145

        fun worldXToPan(worldX: Float): Float =
            ((worldX / NeonBreakerEngine.WORLD_W).coerceIn(0f, 1f) * 2f - 1f) * 0.45f

        fun comboToPitch(combo: Int): Float =
            (1.0f + (combo.coerceIn(1, 6) - 1) * 0.08f).coerceIn(0.5f, 2.0f)
    }
}
