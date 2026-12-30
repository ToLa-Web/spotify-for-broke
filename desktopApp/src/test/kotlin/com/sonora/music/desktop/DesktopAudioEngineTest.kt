package com.sonora.music.desktop

import com.sonora.music.core.model.AudioFormat
import com.sonora.music.desktop.playback.JvmAudioEngine
import com.sonora.music.desktop.scanner.DesktopLocalAudioImporter
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesktopAudioEngineTest {

    @Test
    fun pcm16VolumeScalingAttenuatesSamplesAccurately() {
        val pcm = ByteArray(4)
        // Sample 0 = 10000, Sample 1 = -10000 (little-endian)
        pcm[0] = (10000 and 0xFF).toByte()
        pcm[1] = ((10000 shr 8) and 0xFF).toByte()
        pcm[2] = (-10000 and 0xFF).toByte()
        pcm[3] = ((-10000 shr 8) and 0xFF).toByte()

        // volume = 0.5 -> perceptual gain = 0.25 -> 2500 / -2500
        JvmAudioEngine.applyPcm16Volume(pcm, pcm.size, 0.5f)
        val s0 = ((pcm[1].toInt() shl 8) or (pcm[0].toInt() and 0xFF)).toShort().toInt()
        val s1 = ((pcm[3].toInt() shl 8) or (pcm[2].toInt() and 0xFF)).toShort().toInt()
        assertEquals(2500, s0)
        assertEquals(-2500, s1)

        // volume = 0.0 -> silence
        JvmAudioEngine.applyPcm16Volume(pcm, pcm.size, 0.0f)
        assertTrue(pcm.all { it == 0.toByte() })
    }

    @Test
    fun desktopImporterExtractsWavMetadataAndHash() {
        val tempWav = File.createTempFile("sonora_test_tone_", ".wav")
        try {
            tempWav.writeBytes(generateSineWav(durationSeconds = 1, sampleRate = 44100))
            val importer = DesktopLocalAudioImporter(
                coverCacheDir = File(tempWav.parentFile, "sonora_test_covers").apply { mkdirs() },
            )
            val track = importer.readTrackMetadata(tempWav)
            assertNotNull(track)
            assertEquals(AudioFormat.WAV, track.format)
            assertTrue(track.durationMs in 900L..1100L, "Expected ~1000ms WAV duration, got ${track.durationMs}")
            assertEquals(44100, track.sampleRateHz)
            assertNotNull(track.contentHash)
            assertEquals(tempWav.absolutePath, track.localUri)
        } finally {
            tempWav.delete()
        }
    }

    private fun generateSineWav(durationSeconds: Int, sampleRate: Int): ByteArray {
        val channels = 2
        val bitsPerSample = 16
        val numSamples = durationSeconds * sampleRate
        val dataSize = numSamples * channels * (bitsPerSample / 8)
        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataSize)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * channels * (bitsPerSample / 8))
            putShort((channels * (bitsPerSample / 8)).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray())
            putInt(dataSize)
        }
        out.write(header.array())
        val pcm = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until numSamples) {
            val sample = (sin(2.0 * PI * 440.0 * i / sampleRate) * 12000).toInt().toShort()
            pcm.putShort(sample)
            pcm.putShort(sample)
        }
        out.write(pcm.array())
        return out.toByteArray()
    }
}
