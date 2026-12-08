package com.happypuppy.neonbreaker

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.audio.Music
import com.badlogic.gdx.audio.Sound
import com.badlogic.gdx.utils.TimeUtils

/**
 * Thin libGDX implementation of [NeonBreakerAudioBackend].
 * Disposes every loaded [Sound] and [Music] instance in [dispose].
 */
class GdxAudioBackend : NeonBreakerAudioBackend {
    private val sounds = HashMap<String, Sound>(16)
    private var bgm: Music? = null

    override fun loadSound(name: String, path: String): Boolean {
        return try {
            val file = Gdx.files.internal(path)
            if (!file.exists()) return false
            sounds.remove(name)?.dispose()
            sounds[name] = Gdx.audio.newSound(file)
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun playSound(name: String, volume: Float, pitch: Float, pan: Float) {
        val sound = sounds[name] ?: return
        try {
            sound.play(volume, pitch.coerceIn(0.5f, 2.0f), pan.coerceIn(-1f, 1f))
        } catch (_: Exception) {
            // Ignore audio playback errors on headless or constrained devices.
        }
    }

    override fun stopAllSounds() {
        for (sound in sounds.values) {
            try {
                sound.stop()
            } catch (_: Exception) {
                // Ignore stop failures during teardown or backgrounding.
            }
        }
    }

    override fun loadMusic(path: String, volume: Float): Boolean {
        return try {
            val file = Gdx.files.internal(path)
            if (!file.exists()) return false
            bgm?.dispose()
            bgm = Gdx.audio.newMusic(file).apply {
                isLooping = true
                this.volume = volume.coerceIn(0f, 1f)
            }
            true
        } catch (_: Exception) {
            bgm = null
            false
        }
    }

    override fun playMusic() {
        val music = bgm ?: return
        try {
            if (!music.isPlaying) {
                music.play()
            }
        } catch (_: Exception) {
            // Ignore music playback errors on devices without audio output.
        }
    }

    override fun pauseMusic() {
        val music = bgm ?: return
        try {
            // Always invoke pause() even if !isPlaying so AndroidMusic clears its internal
            // wasPlaying flag and DefaultAndroidAudio.resume() does not auto-restart BGM.
            music.pause()
        } catch (_: Exception) {
            // Ignore pause errors during lifecycle transitions.
        }
    }

    override fun stopMusic() {
        val music = bgm ?: return
        try {
            music.stop()
        } catch (_: Exception) {
            // Ignore stop errors during teardown.
        }
    }

    override fun vibrate(ms: Int, amplitude: Int) {
        if (ms <= 0) return
        try {
            Gdx.input.vibrate(ms, amplitude.coerceIn(1, 255), true)
        } catch (_: Exception) {
            // Emulator or device without vibrator support.
        }
    }

    override fun nowMs(): Long = TimeUtils.millis()

    override fun dispose() {
        for (sound in sounds.values) {
            try {
                sound.dispose()
            } catch (_: Exception) {
                // Continue disposing remaining resources.
            }
        }
        sounds.clear()
        try {
            bgm?.dispose()
        } catch (_: Exception) {
            // Continue teardown cleanly.
        }
        bgm = null
    }
}
