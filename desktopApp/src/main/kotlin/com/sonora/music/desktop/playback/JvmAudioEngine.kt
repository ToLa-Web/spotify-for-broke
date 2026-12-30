package com.sonora.music.desktop.playback

import com.sonora.music.core.model.AudioFormat
import org.jflac.FLACDecoder
import org.jflac.PCMProcessor
import org.jflac.metadata.StreamInfo
import org.jflac.util.ByteData
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.sound.sampled.AudioFormat as JvmAudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import kotlin.math.roundToInt

/**
 * Pure-JVM multi-format audio playback engine for Windows Desktop.
 * Supports WAV (native), MP3 (mp3spi), FLAC (jflac-codec), OGG Vorbis (vorbisspi),
 * authenticated HTTP Range streaming, millisecond seeking, pause/resume, and smooth volume scaling.
 */
class JvmAudioEngine(
    private val onPositionUpdate: (positionMs: Long, durationMs: Long) -> Unit,
    private val onPlayingChanged: (Boolean) -> Unit,
    private val onBufferingChanged: (Boolean) -> Unit,
    private val onTrackCompleted: () -> Unit,
    private val onError: (String) -> Unit,
) {
    private val sessionGeneration = AtomicInteger(0)
    private val isPaused = AtomicBoolean(false)
    private val isStopped = AtomicBoolean(true)
    private val volumeBits = AtomicInteger(java.lang.Float.floatToIntBits(0.85f))
    private val currentPositionMs = AtomicLong(0L)
    private val currentDurationMs = AtomicLong(0L)
    private val activeLine = AtomicReference<SourceDataLine?>(null)

    @Volatile
    private var playbackThread: Thread? = null

    @Volatile
    private var activeSourceFile: File? = null

    @Volatile
    private var activeTempFile: File? = null

    @Volatile
    private var activeFormat: AudioFormat = AudioFormat.MP3

    private val pauseLock = Object()

    fun setVolume(volume: Float) {
        volumeBits.set(java.lang.Float.floatToIntBits(volume.coerceIn(0f, 1f)))
    }

    fun getVolume(): Float = java.lang.Float.intBitsToFloat(volumeBits.get())

    fun load(
        localPath: String?,
        streamUrl: String?,
        authToken: String?,
        format: AudioFormat,
        knownDurationMs: Long,
        startPositionMs: Long,
        autoPlay: Boolean,
    ) {
        val gen = sessionGeneration.incrementAndGet()
        stopInternal(cleanupTemp = true)
        activeFormat = format
        currentDurationMs.set(knownDurationMs.coerceAtLeast(0L))
        currentPositionMs.set(startPositionMs.coerceAtLeast(0L))
        isPaused.set(!autoPlay)
        isStopped.set(false)

        val thread = Thread(
            {
                try {
                    onBufferingChanged(true)
                    val playableFile = resolveToPlayableFile(localPath, streamUrl, authToken, format, gen)
                    if (gen != sessionGeneration.get() || playableFile == null) {
                        onBufferingChanged(false)
                        return@Thread
                    }
                    activeSourceFile = playableFile
                    onBufferingChanged(false)
                    if (autoPlay) {
                        onPlayingChanged(true)
                    } else {
                        onPlayingChanged(false)
                        waitWhilePaused(gen)
                        if (gen != sessionGeneration.get() || isStopped.get()) return@Thread
                        onPlayingChanged(true)
                    }
                    playFileFromPosition(playableFile, format, startPositionMs.coerceAtLeast(0L), gen)
                } catch (e: Exception) {
                    if (gen == sessionGeneration.get() && !isStopped.get()) {
                        onBufferingChanged(false)
                        onPlayingChanged(false)
                        onError("Playback error: ${e.message ?: e::class.simpleName}")
                    }
                }
            },
            "sonora-audio-$gen",
        ).apply {
            isDaemon = true
            start()
        }
        playbackThread = thread
    }

    fun play() {
        if (isStopped.get()) {
            val file = activeSourceFile ?: return
            val pos = currentPositionMs.get()
            val dur = currentDurationMs.get()
            load(file.absolutePath, null, null, activeFormat, dur, pos, autoPlay = true)
            return
        }
        if (isPaused.compareAndSet(true, false)) {
            activeLine.get()?.start()
            synchronized(pauseLock) { pauseLock.notifyAll() }
            onPlayingChanged(true)
        }
    }

    fun pause() {
        if (isPaused.compareAndSet(false, true)) {
            activeLine.get()?.stop()
            onPlayingChanged(false)
        }
    }

    fun seekTo(positionMs: Long) {
        val file = activeSourceFile ?: run {
            currentPositionMs.set(positionMs.coerceAtLeast(0L))
            return
        }
        val wasPlaying = !isPaused.get() && !isStopped.get()
        val gen = sessionGeneration.incrementAndGet()
        stopInternal(cleanupTemp = false)
        isStopped.set(false)
        isPaused.set(!wasPlaying)
        currentPositionMs.set(positionMs.coerceAtLeast(0L))

        val thread = Thread(
            {
                try {
                    if (!wasPlaying) {
                        onPositionUpdate(positionMs.coerceAtLeast(0L), currentDurationMs.get())
                        waitWhilePaused(gen)
                        if (gen != sessionGeneration.get() || isStopped.get()) return@Thread
                        onPlayingChanged(true)
                    }
                    playFileFromPosition(file, activeFormat, positionMs.coerceAtLeast(0L), gen)
                } catch (e: Exception) {
                    if (gen == sessionGeneration.get() && !isStopped.get()) {
                        onPlayingChanged(false)
                        onError("Seek error: ${e.message ?: e::class.simpleName}")
                    }
                }
            },
            "sonora-seek-$gen",
        ).apply {
            isDaemon = true
            start()
        }
        playbackThread = thread
    }

    fun stop() {
        sessionGeneration.incrementAndGet()
        stopInternal(cleanupTemp = true)
        onPlayingChanged(false)
    }

    fun release() {
        stop()
    }

    private fun stopInternal(cleanupTemp: Boolean) {
        isStopped.set(true)
        isPaused.set(false)
        synchronized(pauseLock) { pauseLock.notifyAll() }
        activeLine.getAndSet(null)?.let { line ->
            runCatching {
                line.stop()
                line.flush()
                line.close()
            }
        }
        playbackThread?.interrupt()
        if (cleanupTemp) {
            activeTempFile?.let { runCatching { it.delete() } }
            activeTempFile = null
        }
    }

    private fun resolveToPlayableFile(
        localPath: String?,
        streamUrl: String?,
        authToken: String?,
        format: AudioFormat,
        gen: Int,
    ): File? {
        if (!localPath.isNullOrBlank()) {
            val cleaned = if (localPath.startsWith("file://")) URI(localPath).path else localPath
            val f = File(cleaned)
            if (f.exists() && f.isFile) return f
        }
        if (streamUrl.isNullOrBlank()) {
            onError("No local file or stream URL available for this track")
            return null
        }

        val ext = format.name.lowercase().takeIf { it != "unknown" } ?: "audio"
        val temp = File.createTempFile("sonora_stream_", ".$ext").apply { deleteOnExit() }
        activeTempFile = temp

        val conn = (URI(streamUrl).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            if (!authToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $authToken")
            }
            setRequestProperty("Range", "bytes=0-")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            onError("Streaming server returned HTTP $code")
            return null
        }
        conn.inputStream.use { input ->
            FileOutputStream(temp).use { output ->
                val buf = ByteArray(65_536)
                while (gen == sessionGeneration.get() && !isStopped.get()) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
            }
        }
        conn.disconnect()
        return if (gen == sessionGeneration.get() && !isStopped.get()) temp else null
    }

    private fun playFileFromPosition(
        file: File,
        format: AudioFormat,
        startPositionMs: Long,
        gen: Int,
    ) {
        val ext = file.extension.lowercase()
        val effectiveFormat = if (format != AudioFormat.UNKNOWN) format else AudioFormat.fromExtension(ext)
        val completedNaturally = if (effectiveFormat == AudioFormat.FLAC || ext == "flac") {
            playFlacFile(file, startPositionMs, gen)
        } else {
            playJavaSoundFile(file, startPositionMs, gen)
        }

        if (completedNaturally && gen == sessionGeneration.get() && !isStopped.get()) {
            onPlayingChanged(false)
            onTrackCompleted()
        }
    }

    private fun playJavaSoundFile(file: File, startPositionMs: Long, gen: Int): Boolean {
        val rawStream: AudioInputStream = BufferedInputStream(FileInputStream(file), 65_536).let { bis ->
            AudioSystem.getAudioInputStream(bis)
        }
        val baseFormat = rawStream.format
        val sampleRate = if (baseFormat.sampleRate > 0f) baseFormat.sampleRate else 44100f
        val channels = if (baseFormat.channels > 0) baseFormat.channels else 2
        val targetFormat = JvmAudioFormat(
            JvmAudioFormat.Encoding.PCM_SIGNED,
            sampleRate,
            16,
            channels,
            channels * 2,
            sampleRate,
            false,
        )
        val decodedStream = AudioSystem.getAudioInputStream(targetFormat, rawStream)
        val bytesPerSecond = (sampleRate * channels * 2).toLong().coerceAtLeast(1L)

        // Update duration if WAV/PCM frameLength is known and currentDurationMs is 0
        if (currentDurationMs.get() == 0L && rawStream.frameLength > 0 && sampleRate > 0) {
            currentDurationMs.set(((rawStream.frameLength.toDouble() / sampleRate) * 1000.0).toLong())
        }

        val info = DataLine.Info(SourceDataLine::class.java, targetFormat)
        val line = AudioSystem.getLine(info) as SourceDataLine
        line.open(targetFormat, 32_768)
        activeLine.set(line)

        try {
            // Skip ahead for seeking
            val bytesToSkip = ((startPositionMs / 1000.0) * bytesPerSecond).toLong()
            var skippedTotal = 0L
            val skipBuf = ByteArray(16_384)
            while (skippedTotal < bytesToSkip && gen == sessionGeneration.get() && !isStopped.get()) {
                val want = minOf(skipBuf.size.toLong(), bytesToSkip - skippedTotal).toInt()
                val read = decodedStream.read(skipBuf, 0, want)
                if (read <= 0) break
                skippedTotal += read
            }

            line.start()
            val pcmBuffer = ByteArray(8_192)
            var bytesWritten = skippedTotal
            var lastReportMs = System.currentTimeMillis()

            while (gen == sessionGeneration.get() && !isStopped.get()) {
                if (isPaused.get()) {
                    waitWhilePaused(gen)
                    if (gen != sessionGeneration.get() || isStopped.get()) return false
                    line.start()
                }
                val read = decodedStream.read(pcmBuffer, 0, pcmBuffer.size)
                if (read <= 0) break

                applyPcm16Volume(pcmBuffer, read, getVolume())
                line.write(pcmBuffer, 0, read)
                bytesWritten += read

                val now = System.currentTimeMillis()
                if (now - lastReportMs >= 250L) {
                    lastReportMs = now
                    val posMs = (bytesWritten * 1000L) / bytesPerSecond
                    currentPositionMs.set(posMs)
                    val dur = maxOf(currentDurationMs.get(), posMs)
                    onPositionUpdate(posMs, dur)
                }
            }

            if (gen == sessionGeneration.get() && !isStopped.get()) {
                line.drain()
                val finalPos = (bytesWritten * 1000L) / bytesPerSecond
                currentPositionMs.set(finalPos)
                onPositionUpdate(finalPos, maxOf(currentDurationMs.get(), finalPos))
                return true
            }
            return false
        } finally {
            activeLine.compareAndSet(line, null)
            runCatching { line.stop() }
            runCatching { line.close() }
            runCatching { decodedStream.close() }
            runCatching { rawStream.close() }
        }
    }

    private fun playFlacFile(file: File, startPositionMs: Long, gen: Int): Boolean {
        var line: SourceDataLine? = null
        var sampleRate = 44100
        var channels = 2
        var bitsPerSample = 16
        var bytesPerSecond = 176_400L
        var targetSkipBytes = 0L
        var processedBytes = 0L
        var lastReportMs = System.currentTimeMillis()
        var aborted = false

        FileInputStream(file).buffered(65_536).use { fis ->
            val decoder = FLACDecoder(fis)
            decoder.addPCMProcessor(
                object : PCMProcessor {
                    override fun processStreamInfo(streamInfo: StreamInfo) {
                        sampleRate = streamInfo.sampleRate.takeIf { it > 0 } ?: 44100
                        channels = streamInfo.channels.takeIf { it > 0 } ?: 2
                        bitsPerSample = streamInfo.bitsPerSample.takeIf { it > 0 } ?: 16
                        val totalSamples = streamInfo.totalSamples
                        if (totalSamples > 0 && sampleRate > 0) {
                            currentDurationMs.set((totalSamples * 1000L) / sampleRate)
                        }
                        val outBits = if (bitsPerSample == 24) 16 else bitsPerSample
                        val fmt = JvmAudioFormat(
                            JvmAudioFormat.Encoding.PCM_SIGNED,
                            sampleRate.toFloat(),
                            outBits,
                            channels,
                            channels * (outBits / 8),
                            sampleRate.toFloat(),
                            false,
                        )
                        bytesPerSecond = (sampleRate.toLong() * channels * (outBits / 8)).coerceAtLeast(1L)
                        targetSkipBytes = ((startPositionMs / 1000.0) * bytesPerSecond).toLong()
                        val info = DataLine.Info(SourceDataLine::class.java, fmt)
                        val opened = AudioSystem.getLine(info) as SourceDataLine
                        opened.open(fmt, 32_768)
                        opened.start()
                        line = opened
                        activeLine.set(opened)
                    }

                    override fun processPCM(pcm: ByteData) {
                        if (gen != sessionGeneration.get() || isStopped.get()) {
                            aborted = true
                            throw FlacAbortException()
                        }
                        if (isPaused.get()) {
                            waitWhilePaused(gen)
                            if (gen != sessionGeneration.get() || isStopped.get()) {
                                aborted = true
                                throw FlacAbortException()
                            }
                            line?.start()
                        }

                        val rawLen = pcm.len
                        val outBytes: ByteArray
                        val outLen: Int
                        if (bitsPerSample == 24) {
                            // Downconvert 24-bit signed LE to 16-bit signed LE cleanly
                            val samples = rawLen / 3
                            outBytes = ByteArray(samples * 2)
                            var inIdx = 0
                            var outIdx = 0
                            while (inIdx + 2 < rawLen) {
                                outBytes[outIdx++] = pcm.data[inIdx + 1]
                                outBytes[outIdx++] = pcm.data[inIdx + 2]
                                inIdx += 3
                            }
                            outLen = outIdx
                        } else {
                            outBytes = pcm.data.copyOf(rawLen)
                            outLen = rawLen
                        }

                        if (processedBytes + outLen <= targetSkipBytes) {
                            processedBytes += outLen
                            return
                        }
                        val offset = if (processedBytes < targetSkipBytes) {
                            val diff = (targetSkipBytes - processedBytes).toInt()
                            diff - (diff % (channels * 2))
                        } else {
                            0
                        }
                        val writeLen = (outLen - offset).coerceAtLeast(0)
                        if (writeLen > 0) {
                            val slice = if (offset > 0) outBytes.copyOfRange(offset, outLen) else outBytes
                            applyPcm16Volume(slice, writeLen, getVolume())
                            line?.write(slice, 0, writeLen)
                        }
                        processedBytes += outLen

                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 250L) {
                            lastReportMs = now
                            val posMs = (processedBytes * 1000L) / bytesPerSecond
                            currentPositionMs.set(posMs)
                            onPositionUpdate(posMs, maxOf(currentDurationMs.get(), posMs))
                        }
                    }
                },
            )

            try {
                decoder.decode()
            } catch (_: FlacAbortException) {
                aborted = true
            } finally {
                line?.let { l ->
                    if (!aborted && gen == sessionGeneration.get() && !isStopped.get()) {
                        runCatching { l.drain() }
                    }
                    activeLine.compareAndSet(l, null)
                    runCatching { l.stop() }
                    runCatching { l.close() }
                }
            }
        }
        return !aborted && gen == sessionGeneration.get() && !isStopped.get()
    }

    private fun waitWhilePaused(gen: Int) {
        synchronized(pauseLock) {
            while (isPaused.get() && !isStopped.get() && gen == sessionGeneration.get()) {
                try {
                    pauseLock.wait(200L)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    private class FlacAbortException : RuntimeException()

    companion object {
        /**
         * Applies perceptual volume scaling in-place to 16-bit signed little-endian PCM bytes.
         */
        fun applyPcm16Volume(buffer: ByteArray, length: Int, volume: Float) {
            val v = volume.coerceIn(0f, 1f)
            if (v >= 0.999f) return
            val gain = v * v
            var i = 0
            while (i + 1 < length) {
                val lo = buffer[i].toInt() and 0xFF
                val hi = buffer[i + 1].toInt()
                val sample = (hi shl 8) or lo
                val scaled = (sample * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                buffer[i] = (scaled and 0xFF).toByte()
                buffer[i + 1] = ((scaled shr 8) and 0xFF).toByte()
                i += 2
            }
        }
    }
}
