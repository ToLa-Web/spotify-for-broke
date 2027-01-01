package com.sonora.music.desktop.playback

import com.sonora.music.core.catalog.CatalogRepository
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.network.BackendOriginMatcher
import org.jflac.FLACDecoder
import org.jflac.PCMProcessor
import org.jflac.metadata.StreamInfo
import org.jflac.util.ByteData
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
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

internal data class OpenedHttpStream(
    val connection: HttpURLConnection,
    val finalUrl: String,
    val contentLength: Long,
    val contentType: String?,
)

/**
 * Resolves HTTP redirects manually (supporting HTTP <-> HTTPS cross-protocol redirects
 * and relative Location headers) while strictly scoping the Sonora JWT Authorization header
 * ONLY to hops whose origin matches [backendServerUrl].
 */
internal object HttpAudioStreamOpener {
    const val MAX_REDIRECTS = 8
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val USER_AGENT = "Sonora/1.0 (Windows Desktop)"

    private val REDIRECT_CODES = setOf(
        HttpURLConnection.HTTP_MOVED_PERM, // 301
        HttpURLConnection.HTTP_MOVED_TEMP, // 302
        HttpURLConnection.HTTP_SEE_OTHER,  // 303
        307,                               // Temporary Redirect
        308,                               // Permanent Redirect
    )

    fun openWithRedirects(
        initialUrl: String,
        backendServerUrl: String?,
        authToken: String?,
        requestHeaders: Map<String, String> = emptyMap(),
        isCancelled: () -> Boolean = { false },
    ): OpenedHttpStream {
        val sanitizedExtraHeaders = CatalogRepository.sanitizeExternalStreamHeaders(requestHeaders)
        var currentUrl = initialUrl
        var redirects = 0

        while (true) {
            if (isCancelled()) {
                throw IOException("Stream open cancelled")
            }

            val parsedUri = URI(currentUrl)
            val scheme = parsedUri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                throw IOException("Unsupported stream URL scheme: $scheme")
            }

            val conn = (parsedUri.toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                val scopedToken = BackendOriginMatcher.resolveBackendAuthToken(
                    targetUrl = currentUrl,
                    backendServerUrl = backendServerUrl,
                    accessToken = authToken,
                )
                if (scopedToken != null) {
                    setRequestProperty("Authorization", "Bearer $scopedToken")
                } else if (
                    sanitizedExtraHeaders.isNotEmpty() &&
                    BackendOriginMatcher.isSameBackendOrigin(currentUrl, initialUrl)
                ) {
                    for ((name, value) in sanitizedExtraHeaders) {
                        setRequestProperty(name, value)
                    }
                }
            }

            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }

            if (code in REDIRECT_CODES) {
                val location = conn.getHeaderField("Location")?.trim()
                conn.disconnect()
                if (location.isNullOrEmpty()) {
                    throw IOException("HTTP $code redirect missing Location header")
                }
                if (redirects >= MAX_REDIRECTS) {
                    throw IOException("Too many HTTP redirects (exceeded $MAX_REDIRECTS)")
                }
                currentUrl = parsedUri.resolve(location).toString()
                redirects++
                continue
            }

            if (code !in 200..299) {
                conn.disconnect()
                throw IOException("Streaming server returned HTTP $code")
            }

            val rawContentType = conn.contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
            if (rawContentType.startsWith("text/html") ||
                rawContentType.startsWith("application/json") ||
                rawContentType.startsWith("text/plain") ||
                rawContentType.startsWith("application/xml") ||
                rawContentType.startsWith("image/")
            ) {
                conn.disconnect()
                throw IOException("Stream URL returned non-audio content ($rawContentType)")
            }

            return OpenedHttpStream(
                connection = conn,
                finalUrl = currentUrl,
                contentLength = conn.contentLengthLong,
                contentType = conn.contentType,
            )
        }
    }
}

/**
 * Progressive HTTP-to-disk cache session that starts audio playback as soon as an initial
 * buffer is available instead of waiting for large remote audio files to finish downloading.
 */
internal class ProgressiveStreamSession(
    val cacheFile: File,
    val finalUrl: String,
    val contentType: String?,
    val contentLength: Long,
    private val connection: HttpURLConnection,
    private val generation: Int,
) {
    private val lock = Object()
    private val openReaders = mutableSetOf<GrowingFileInputStream>()

    @Volatile
    var bytesDownloaded: Long = 0L
        private set

    @Volatile
    var isDownloadComplete: Boolean = false
        private set

    @Volatile
    var isCancelled: Boolean = false
        private set

    @Volatile
    var downloadError: Throwable? = null
        private set

    @Volatile
    private var deleteOnCleanup: Boolean = false

    @Volatile
    private var downloadThread: Thread? = null

    fun startDownloading() {
        val thread = Thread(
            {
                try {
                    connection.inputStream.use { input ->
                        FileOutputStream(cacheFile).use { output ->
                            val buffer = ByteArray(32_768)
                            while (!isCancelled) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                output.flush()
                                synchronized(lock) {
                                    bytesDownloaded += read
                                    lock.notifyAll()
                                }
                            }
                        }
                    }
                    synchronized(lock) {
                        isDownloadComplete = true
                        lock.notifyAll()
                    }
                } catch (e: Throwable) {
                    synchronized(lock) {
                        if (!isCancelled) {
                            downloadError = e
                        }
                        isDownloadComplete = true
                        lock.notifyAll()
                    }
                } finally {
                    runCatching { connection.disconnect() }
                    if (deleteOnCleanup) {
                        tryDeleteCacheFile()
                    }
                }
            },
            "sonora-download-$generation",
        ).apply {
            isDaemon = true
            start()
        }
        downloadThread = thread
    }

    /**
     * Blocks only until [minBytes] have been buffered, the stream completes, an error occurs,
     * or the session is cancelled.
     */
    fun awaitInitialBuffer(minBytes: Long = DEFAULT_PREBUFFER_BYTES): Boolean {
        synchronized(lock) {
            while (!isCancelled && !isDownloadComplete && bytesDownloaded < minBytes && downloadError == null) {
                try {
                    lock.wait(100L)
                } catch (_: InterruptedException) {
                    return false
                }
            }
            val err = downloadError
            if (err != null && bytesDownloaded == 0L) {
                throw IOException("Stream download failed: ${err.message}", err)
            }
            return !isCancelled && bytesDownloaded > 0L
        }
    }

    fun openInputStream(): InputStream {
        val reader = GrowingFileInputStream()
        synchronized(lock) { openReaders.add(reader) }
        return reader
    }

    fun cancel(deleteFile: Boolean = true) {
        val readersToClose: List<GrowingFileInputStream>
        synchronized(lock) {
            isCancelled = true
            if (deleteFile) deleteOnCleanup = true
            readersToClose = openReaders.toList()
            lock.notifyAll()
        }
        runCatching { connection.disconnect() }
        val dt = downloadThread
        dt?.interrupt()
        readersToClose.forEach { runCatching { it.closeHandleOnly() } }
        if (dt != null && dt !== Thread.currentThread()) {
            runCatching { dt.join(500L) }
        }
        if (deleteFile) {
            tryDeleteCacheFile()
        }
    }

    private fun tryDeleteCacheFile() {
        synchronized(lock) {
            if (cacheFile.exists()) {
                runCatching { cacheFile.delete() }
            }
        }
    }

    private inner class GrowingFileInputStream : InputStream() {
        private val raf = RandomAccessFile(cacheFile, "r")
        private var position = 0L

        @Volatile
        private var closed = false

        override fun read(): Int {
            val one = ByteArray(1)
            val count = read(one, 0, 1)
            return if (count == -1) -1 else (one[0].toInt() and 0xFF)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (closed || isCancelled) return -1
            while (true) {
                val availableNow: Long
                val completeNow: Boolean
                synchronized(lock) {
                    while (!closed && !isCancelled && !isDownloadComplete && position >= bytesDownloaded) {
                        try {
                            lock.wait(100L)
                        } catch (_: InterruptedException) {
                            return -1
                        }
                    }
                    if (closed || isCancelled) return -1
                    availableNow = bytesDownloaded - position
                    completeNow = isDownloadComplete
                }

                if (availableNow > 0L) {
                    val toRead = minOf(len.toLong(), availableNow).toInt()
                    val actual = try {
                        raf.seek(position)
                        raf.read(b, off, toRead)
                    } catch (_: IOException) {
                        if (closed || isCancelled) return -1 else throw IOException("Failed reading stream cache")
                    }
                    if (actual > 0) {
                        position += actual
                        return actual
                    }
                }

                if (completeNow) {
                    val err = downloadError
                    if (err != null && !isCancelled) {
                        throw IOException("Stream interrupted: ${err.message}", err)
                    }
                    return -1
                }
            }
        }

        fun closeHandleOnly() {
            closed = true
            runCatching { raf.close() }
        }

        override fun close() {
            closeHandleOnly()
            synchronized(lock) { openReaders.remove(this) }
            if (deleteOnCleanup) {
                tryDeleteCacheFile()
            }
        }
    }

    companion object {
        const val DEFAULT_PREBUFFER_BYTES = 64L * 1024L
    }
}

/**
 * Pure-JVM multi-format audio playback engine for Windows Desktop.
 * Supports WAV (native), MP3 (mp3spi), FLAC (jflac-codec), OGG Vorbis (vorbisspi),
 * redirect-aware progressive HTTP streaming, millisecond seeking, pause/resume, and smooth volume scaling.
 */
class JvmAudioEngine(
    private val onPositionUpdate: (positionMs: Long, durationMs: Long) -> Unit,
    private val onPlayingChanged: (Boolean) -> Unit,
    private val onBufferingChanged: (Boolean) -> Unit,
    private val onTrackCompleted: () -> Unit,
    private val onError: (String) -> Unit,
) {
    private sealed interface ActiveAudioSource {
        val format: AudioFormat
        fun openInputStream(): InputStream
        fun closeAndCleanup()
    }

    private class LocalFileAudioSource(
        val file: File,
        override val format: AudioFormat,
    ) : ActiveAudioSource {
        override fun openInputStream(): InputStream = FileInputStream(file)
        override fun closeAndCleanup() = Unit
    }

    private class ProgressiveRemoteAudioSource(
        val session: ProgressiveStreamSession,
        override val format: AudioFormat,
    ) : ActiveAudioSource {
        override fun openInputStream(): InputStream = session.openInputStream()
        override fun closeAndCleanup() = session.cancel(deleteFile = true)
    }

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
    private var activeSource: ActiveAudioSource? = null

    private val pauseLock = Object()

    fun setVolume(volume: Float) {
        volumeBits.set(java.lang.Float.floatToIntBits(volume.coerceIn(0f, 1f)))
    }

    fun getVolume(): Float = java.lang.Float.intBitsToFloat(volumeBits.get())

    fun load(
        localPath: String?,
        streamUrl: String?,
        backendServerUrl: String?,
        authToken: String?,
        format: AudioFormat,
        knownDurationMs: Long,
        startPositionMs: Long,
        autoPlay: Boolean,
        requestHeaders: Map<String, String> = emptyMap(),
    ) {
        val gen = sessionGeneration.incrementAndGet()
        stopInternal(cleanupSource = true)
        currentDurationMs.set(knownDurationMs.coerceAtLeast(0L))
        currentPositionMs.set(startPositionMs.coerceAtLeast(0L))
        isPaused.set(!autoPlay)
        isStopped.set(false)

        val thread = Thread(
            {
                try {
                    onBufferingChanged(true)
                    val source = resolveAudioSource(
                        localPath = localPath,
                        streamUrl = streamUrl,
                        backendServerUrl = backendServerUrl,
                        authToken = authToken,
                        requestHeaders = requestHeaders,
                        hintedFormat = format,
                        gen = gen,
                    )
                    if (gen != sessionGeneration.get() || source == null) {
                        source?.closeAndCleanup()
                        onBufferingChanged(false)
                        return@Thread
                    }
                    activeSource = source
                    onBufferingChanged(false)
                    if (autoPlay) {
                        onPlayingChanged(true)
                    } else {
                        onPlayingChanged(false)
                        waitWhilePaused(gen)
                        if (gen != sessionGeneration.get() || isStopped.get()) return@Thread
                        onPlayingChanged(true)
                    }
                    playSourceFromPosition(source, startPositionMs.coerceAtLeast(0L), gen)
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
            val source = activeSource ?: return
            val pos = currentPositionMs.get()
            startPlaybackThreadForExistingSource(source, pos, autoPlay = true)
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
        val source = activeSource ?: run {
            currentPositionMs.set(positionMs.coerceAtLeast(0L))
            return
        }
        val wasPlaying = !isPaused.get() && !isStopped.get()
        startPlaybackThreadForExistingSource(source, positionMs.coerceAtLeast(0L), autoPlay = wasPlaying)
    }

    fun stop() {
        sessionGeneration.incrementAndGet()
        stopInternal(cleanupSource = true)
        onPlayingChanged(false)
    }

    fun release() {
        stop()
    }

    private fun startPlaybackThreadForExistingSource(
        source: ActiveAudioSource,
        startPositionMs: Long,
        autoPlay: Boolean,
    ) {
        val gen = sessionGeneration.incrementAndGet()
        stopInternal(cleanupSource = false)
        isStopped.set(false)
        isPaused.set(!autoPlay)
        currentPositionMs.set(startPositionMs)

        val thread = Thread(
            {
                try {
                    if (!autoPlay) {
                        onPositionUpdate(startPositionMs, currentDurationMs.get())
                        waitWhilePaused(gen)
                        if (gen != sessionGeneration.get() || isStopped.get()) return@Thread
                        onPlayingChanged(true)
                    } else {
                        onPlayingChanged(true)
                    }
                    playSourceFromPosition(source, startPositionMs, gen)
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

    private fun stopInternal(cleanupSource: Boolean) {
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
        if (cleanupSource) {
            activeSource?.closeAndCleanup()
            activeSource = null
        }
    }

    private fun resolveAudioSource(
        localPath: String?,
        streamUrl: String?,
        backendServerUrl: String?,
        authToken: String?,
        requestHeaders: Map<String, String>,
        hintedFormat: AudioFormat,
        gen: Int,
    ): ActiveAudioSource? {
        if (!localPath.isNullOrBlank()) {
            val cleaned = if (localPath.startsWith("file://")) URI(localPath).path else localPath
            val f = File(cleaned)
            if (f.exists() && f.isFile) {
                val resolvedFmt = hintedFormat.takeIf { it != AudioFormat.UNKNOWN }
                    ?: AudioFormat.fromExtension(f.extension)
                return LocalFileAudioSource(f, resolvedFmt)
            }
        }

        if (streamUrl.isNullOrBlank()) {
            onError("No local file or stream URL available for this track")
            return null
        }

        val opened = HttpAudioStreamOpener.openWithRedirects(
            initialUrl = streamUrl,
            backendServerUrl = backendServerUrl,
            authToken = authToken,
            requestHeaders = requestHeaders,
            isCancelled = { gen != sessionGeneration.get() || isStopped.get() },
        )

        val resolvedFmt = resolveStreamFormat(hintedFormat, opened.finalUrl, opened.contentType)
        val ext = resolvedFmt.name.lowercase().takeIf { it != "unknown" } ?: "audio"
        val temp = File.createTempFile("sonora_stream_", ".$ext").apply { deleteOnExit() }

        val session = ProgressiveStreamSession(
            cacheFile = temp,
            finalUrl = opened.finalUrl,
            contentType = opened.contentType,
            contentLength = opened.contentLength,
            connection = opened.connection,
            generation = gen,
        )
        session.startDownloading()

        val ready = session.awaitInitialBuffer()
        if (!ready || gen != sessionGeneration.get() || isStopped.get()) {
            session.cancel(deleteFile = true)
            return null
        }
        return ProgressiveRemoteAudioSource(session, resolvedFmt)
    }

    private fun resolveStreamFormat(
        hinted: AudioFormat,
        finalUrl: String,
        contentType: String?,
    ): AudioFormat {
        val fromMime = AudioFormat.fromMimeType(contentType)
        if (fromMime != AudioFormat.UNKNOWN) return fromMime
        if (hinted != AudioFormat.UNKNOWN) return hinted
        val pathExt = runCatching { URI(finalUrl).path.substringAfterLast('.', "") }.getOrDefault("")
        return AudioFormat.fromExtension(pathExt)
    }

    private fun playSourceFromPosition(
        source: ActiveAudioSource,
        startPositionMs: Long,
        gen: Int,
    ) {
        val completedNaturally = if (source.format == AudioFormat.FLAC) {
            playFlacStream(source, startPositionMs, gen)
        } else {
            playJavaSoundStream(source, startPositionMs, gen)
        }

        if (completedNaturally && gen == sessionGeneration.get() && !isStopped.get()) {
            onPlayingChanged(false)
            onTrackCompleted()
        }
    }

    private fun playJavaSoundStream(source: ActiveAudioSource, startPositionMs: Long, gen: Int): Boolean {
        val rawStream: AudioInputStream = BufferedInputStream(source.openInputStream(), 262_144).let { bis ->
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

        if (currentDurationMs.get() == 0L && rawStream.frameLength > 0 && sampleRate > 0) {
            currentDurationMs.set(((rawStream.frameLength.toDouble() / sampleRate) * 1000.0).toLong())
        }

        val info = DataLine.Info(SourceDataLine::class.java, targetFormat)
        val line = AudioSystem.getLine(info) as SourceDataLine
        line.open(targetFormat, 32_768)
        activeLine.set(line)

        try {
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

    private fun playFlacStream(source: ActiveAudioSource, startPositionMs: Long, gen: Int): Boolean {
        var line: SourceDataLine? = null
        var sampleRate = 44100
        var channels = 2
        var bitsPerSample = 16
        var bytesPerSecond = 176_400L
        var targetSkipBytes = 0L
        var processedBytes = 0L
        var lastReportMs = System.currentTimeMillis()
        var aborted = false

        BufferedInputStream(source.openInputStream(), 65_536).use { bis ->
            val decoder = FLACDecoder(bis)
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
