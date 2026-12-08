package com.happypuppy.neonbreaker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

class AudioAssetsTest {
    private data class WavMetrics(
        val channels: Int,
        val sampleRate: Int,
        val bitsPerSample: Int,
        val sampleCount: Int,
        val peakDb: Double,
        val rmsDb: Double,
        val firstSample: Double,
        val lastSample: Double,
    )

    private fun resolveAssetsDir(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate assets directory from ${System.getProperty("user.dir")}")
    }

    private fun parseWav(file: File): WavMetrics {
        assertTrue("Missing audio asset: ${file.path}", file.isFile)
        val bytes = file.readBytes()
        assertTrue("${file.name} too small (${bytes.size} bytes)", bytes.size >= 64)

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))

        var offset = 12
        var audioFormat = -1
        var channels = -1
        var sampleRate = -1
        var bitsPerSample = -1
        var dataOffset = -1
        var dataSize = -1

        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            val bodyStart = offset + 8
            if (chunkId == "fmt " && bodyStart + 16 <= bytes.size) {
                audioFormat = buf.getShort(bodyStart).toInt() and 0xFFFF
                channels = buf.getShort(bodyStart + 2).toInt() and 0xFFFF
                sampleRate = buf.getInt(bodyStart + 4)
                bitsPerSample = buf.getShort(bodyStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = bodyStart
                dataSize = chunkSize
                break
            }
            offset = bodyStart + chunkSize + (chunkSize and 1)
        }

        assertEquals("${file.name} must be PCM (1)", 1, audioFormat)
        assertTrue("${file.name} missing data chunk", dataOffset > 0 && dataSize >= 2)
        assertTrue("${file.name} truncated data chunk", dataOffset + dataSize <= bytes.size)

        val sampleCount = dataSize / 2
        var maxAbs = 0.0
        var sumSq = 0.0
        var firstSample = 0.0
        var lastSample = 0.0
        for (i in 0 until sampleCount) {
            val sample = buf.getShort(dataOffset + i * 2).toDouble() / 32768.0
            if (i == 0) firstSample = sample
            if (i == sampleCount - 1) lastSample = sample
            val a = abs(sample)
            if (a > maxAbs) maxAbs = a
            sumSq += sample * sample
        }
        val rms = sqrt(sumSq / sampleCount)
        val peakDb = 20.0 * log10(maxAbs.coerceAtLeast(1e-9))
        val rmsDb = 20.0 * log10(rms.coerceAtLeast(1e-9))

        return WavMetrics(
            channels = channels,
            sampleRate = sampleRate,
            bitsPerSample = bitsPerSample,
            sampleCount = sampleCount,
            peakDb = peakDb,
            rmsDb = rmsDb,
            firstSample = firstSample,
            lastSample = lastSample,
        )
    }

    @Test
    fun allRequiredSfxAre22050HzMono16BitPcmAndPeakNormalized() {
        val sfxDir = File(resolveAssetsDir(), "sfx")
        for (name in NeonBreakerAudioController.REQUIRED_SFX_NAMES) {
            val file = File(sfxDir, "$name.wav")
            val metrics = parseWav(file)
            assertEquals("${file.name} must be mono", 1, metrics.channels)
            assertEquals("${file.name} must be 22050 Hz", 22050, metrics.sampleRate)
            assertEquals("${file.name} must be 16-bit", 16, metrics.bitsPerSample)
            assertTrue(
                "${file.name} size ${file.length()} outside SoundPool-safe bounds [1024, 128000]",
                file.length() in 1_024L..128_000L,
            )
            assertTrue(
                "${file.name} peak ${"%.2f".format(metrics.peakDb)} dB outside [-2.0, -0.2] dB",
                metrics.peakDb in -2.0..-0.2,
            )
            assertTrue(
                "${file.name} RMS ${"%.2f".format(metrics.rmsDb)} dB too quiet (<= -28 dB)",
                metrics.rmsDb > -28.0,
            )
        }
    }

    @Test
    fun loopingBgmIs22050HzMono16BitPcmNormalizedAtMinus6DbWithCleanLoopSeam() {
        val bgmFile = File(resolveAssetsDir(), NeonBreakerAudioController.BGM_ASSET_PATH)
        val metrics = parseWav(bgmFile)
        assertEquals("BGM must be mono", 1, metrics.channels)
        assertEquals("BGM must be 22050 Hz", 22050, metrics.sampleRate)
        assertEquals("BGM must be 16-bit", 16, metrics.bitsPerSample)
        assertTrue("BGM should be at least 6 seconds long", metrics.sampleCount >= 22050 * 6)
        assertTrue(
            "BGM peak ${"%.2f".format(metrics.peakDb)} dB outside [-6.8, -5.2] dB",
            metrics.peakDb in -6.8..-5.2,
        )
        assertTrue(
            "BGM RMS ${"%.2f".format(metrics.rmsDb)} dB outside [-22.0, -10.0] dB",
            metrics.rmsDb in -22.0..-10.0,
        )
        val seamDelta = abs(metrics.firstSample - metrics.lastSample)
        assertTrue(
            "BGM loop seam jump $seamDelta too large (expected < 0.05 for click-free loop)",
            seamDelta < 0.05,
        )
    }
}
