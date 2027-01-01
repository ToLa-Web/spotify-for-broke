package com.sonora.music.desktop

import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.Track
import com.sonora.music.core.player.PlayerEngineEvent
import com.sonora.music.desktop.playback.DesktopAudioPlayerController
import com.sonora.music.desktop.playback.HttpAudioStreamOpener
import com.sonora.music.desktop.playback.JvmAudioEngine
import com.sonora.music.desktop.playback.ProgressiveStreamSession
import com.sonora.music.desktop.scanner.DesktopLocalAudioImporter
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.sound.sampled.AudioSystem
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopAudioEngineTest {

    @Test
    fun pcm16VolumeScalingAttenuatesSamplesAccurately() {
        val pcm = ByteArray(4)
        pcm[0] = (10000 and 0xFF).toByte()
        pcm[1] = ((10000 shr 8) and 0xFF).toByte()
        pcm[2] = (-10000 and 0xFF).toByte()
        pcm[3] = ((-10000 shr 8) and 0xFF).toByte()

        JvmAudioEngine.applyPcm16Volume(pcm, pcm.size, 0.5f)
        val s0 = ((pcm[1].toInt() shl 8) or (pcm[0].toInt() and 0xFF)).toShort().toInt()
        val s1 = ((pcm[3].toInt() shl 8) or (pcm[2].toInt() and 0xFF)).toShort().toInt()
        assertEquals(2500, s0)
        assertEquals(-2500, s1)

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

    @Test
    fun httpStreamOpenerSendsJwtOnlyToOwnBackendAndStripsOnExternalRedirect() {
        val backendAuthSeen = AtomicReference<String?>()
        val cdnAuthSeen = AtomicReference<String?>()
        val redirectBackendAuthSeen = AtomicReference<String?>()
        val redirectCdnAuthSeen = AtomicReference<String?>()
        val payload = "SONORA-AUDIO-BYTES".toByteArray()

        val cdnServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val backendServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val cdnBase = "http://127.0.0.1:${cdnServer.address.port}"
            val backendBase = "http://127.0.0.1:${backendServer.address.port}"

            cdnServer.createContext("/direct.wav") { ex ->
                cdnAuthSeen.set(ex.requestHeaders.getFirst("Authorization"))
                ex.responseHeaders.add("Content-Type", "audio/wav")
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            cdnServer.createContext("/redirected.wav") { ex ->
                redirectCdnAuthSeen.set(ex.requestHeaders.getFirst("Authorization"))
                ex.responseHeaders.add("Content-Type", "audio/wav")
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            backendServer.createContext("/api/stream/1") { ex ->
                backendAuthSeen.set(ex.requestHeaders.getFirst("Authorization"))
                ex.responseHeaders.add("Content-Type", "audio/wav")
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            backendServer.createContext("/api/redirect-out") { ex ->
                redirectBackendAuthSeen.set(ex.requestHeaders.getFirst("Authorization"))
                ex.responseHeaders.add("Location", "$cdnBase/redirected.wav")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }

            cdnServer.start()
            backendServer.start()

            // 1. Own backend receives Sonora JWT
            val own = HttpAudioStreamOpener.openWithRedirects(
                initialUrl = "$backendBase/api/stream/1",
                backendServerUrl = backendBase,
                authToken = "super-secret-jwt",
            )
            assertContentEquals(payload, own.connection.inputStream.use { it.readBytes() })
            own.connection.disconnect()
            assertEquals("Bearer super-secret-jwt", backendAuthSeen.get())

            // 2. Direct external CDN request NEVER receives Sonora JWT
            val external = HttpAudioStreamOpener.openWithRedirects(
                initialUrl = "$cdnBase/direct.wav",
                backendServerUrl = backendBase,
                authToken = "super-secret-jwt",
            )
            assertContentEquals(payload, external.connection.inputStream.use { it.readBytes() })
            external.connection.disconnect()
            assertNull(cdnAuthSeen.get(), "External CDN must NEVER receive Sonora JWT")

            // 3. Redirect from own backend -> external CDN strips Sonora JWT on the external hop
            val redirected = HttpAudioStreamOpener.openWithRedirects(
                initialUrl = "$backendBase/api/redirect-out",
                backendServerUrl = backendBase,
                authToken = "super-secret-jwt",
            )
            assertEquals("$cdnBase/redirected.wav", redirected.finalUrl)
            assertContentEquals(payload, redirected.connection.inputStream.use { it.readBytes() })
            redirected.connection.disconnect()
            assertEquals("Bearer super-secret-jwt", redirectBackendAuthSeen.get())
            assertNull(redirectCdnAuthSeen.get(), "Sonora JWT must be stripped when redirecting to external host")
        } finally {
            cdnServer.stop(0)
            backendServer.stop(0)
        }
    }

    @Test
    fun httpStreamOpenerFollowsMultiHopRelativeRedirectsAndRejectsLoops() {
        val payload = "MULTI-HOP-OK".toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            server.createContext("/hop1") { ex ->
                ex.responseHeaders.add("Location", "/hop2")
                ex.sendResponseHeaders(301, -1)
                ex.close()
            }
            server.createContext("/hop2") { ex ->
                ex.responseHeaders.add("Location", "$base/final.mp3")
                ex.sendResponseHeaders(307, -1)
                ex.close()
            }
            server.createContext("/final.mp3") { ex ->
                ex.responseHeaders.add("Content-Type", "audio/mpeg")
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            server.createContext("/loop") { ex ->
                ex.responseHeaders.add("Location", "/loop")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
            server.start()

            val opened = HttpAudioStreamOpener.openWithRedirects("$base/hop1", null, null)
            assertEquals("$base/final.mp3", opened.finalUrl)
            assertEquals("audio/mpeg", opened.contentType)
            assertContentEquals(payload, opened.connection.inputStream.use { it.readBytes() })
            opened.connection.disconnect()

            assertFailsWith<IOException> {
                HttpAudioStreamOpener.openWithRedirects("$base/loop", null, null)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun httpStreamOpenerFollowsCrossProtocolHttpToHttpsRedirect() {
        val unusedPort = ServerSocket(0).use { it.localPort }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            server.createContext("/to-https") { ex ->
                ex.responseHeaders.add("Location", "https://127.0.0.1:$unusedPort/stream.mp3")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
            server.start()

            // Default Java HttpURLConnection stops at 302 on HTTP->HTTPS.
            // Our opener must follow the redirect to HTTPS (failing at TCP connect on unusedPort, not HTTP 302).
            val ex = assertFailsWith<IOException> {
                HttpAudioStreamOpener.openWithRedirects("$base/to-https", base, "secret-jwt")
            }
            assertTrue(
                ex is ConnectException || ex.cause is ConnectException,
                "Expected HTTPS connect attempt after HTTP->HTTPS 302 redirect, got: ${ex::class.simpleName}: ${ex.message}",
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun progressiveStreamSessionStartsBeforeDownloadCompletesAndCancelsCleanly() {
        val wavBytes = generateSineWav(durationSeconds = 2, sampleRate = 44100) // ~352 KB
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val tempFile = File.createTempFile("sonora_prog_test_", ".wav")
        val cancelTemp = File.createTempFile("sonora_cancel_test_", ".wav")

        try {
            val base = "http://127.0.0.1:${server.address.port}"
            server.createContext("/throttled.wav") { ex ->
                ex.responseHeaders.add("Content-Type", "audio/wav")
                ex.sendResponseHeaders(200, wavBytes.size.toLong())
                ex.responseBody.use { out ->
                    var offset = 0
                    val chunkSize = 16_384
                    while (offset < wavBytes.size) {
                        val count = minOf(chunkSize, wavBytes.size - offset)
                        try {
                            out.write(wavBytes, offset, count)
                            out.flush()
                        } catch (_: IOException) {
                            break
                        }
                        offset += count
                        Thread.sleep(35)
                    }
                }
            }
            server.start()

            // 1. Progressive playback starts once 64 KB is buffered (well before 352 KB finishes)
            val opened = HttpAudioStreamOpener.openWithRedirects("$base/throttled.wav", null, null)
            val session = ProgressiveStreamSession(
                cacheFile = tempFile,
                finalUrl = opened.finalUrl,
                contentType = opened.contentType,
                contentLength = opened.contentLength,
                connection = opened.connection,
                generation = 1,
            )
            session.startDownloading()
            assertTrue(session.awaitInitialBuffer(minBytes = 64L * 1024L))
            assertFalse(
                session.isDownloadComplete,
                "Expected playback readiness BEFORE full 352 KB file finished downloading",
            )
            assertTrue(session.bytesDownloaded < wavBytes.size)

            // Verify Java Sound can probe and decode the WAV stream while still downloading
            AudioSystem.getAudioInputStream(BufferedInputStream(session.openInputStream(), 65_536)).use { ais ->
                assertEquals(44100f, ais.format.sampleRate)
                assertEquals(2, ais.format.channels)
            }

            // Read full progressive stream to completion and verify byte-exact integrity
            val readAll = session.openInputStream().use { it.readBytes() }
            assertContentEquals(wavBytes, readAll)
            session.cancel(deleteFile = true)
            assertFalse(tempFile.exists())

            // 2. Switching tracks mid-download cancels promptly and deletes cache file
            val opened2 = HttpAudioStreamOpener.openWithRedirects("$base/throttled.wav", null, null)
            val cancelSession = ProgressiveStreamSession(
                cacheFile = cancelTemp,
                finalUrl = opened2.finalUrl,
                contentType = opened2.contentType,
                contentLength = opened2.contentLength,
                connection = opened2.connection,
                generation = 2,
            )
            cancelSession.startDownloading()
            assertTrue(cancelSession.awaitInitialBuffer(minBytes = 32L * 1024L))
            val stream = cancelSession.openInputStream()
            cancelSession.cancel(deleteFile = true)
            assertEquals(-1, stream.read(ByteArray(1024)))
            stream.close()
            assertFalse(cancelTemp.exists(), "Cancelled stream temp cache must be deleted")
        } finally {
            server.stop(0)
            tempFile.delete()
            cancelTemp.delete()
        }
    }

    @Test
    fun externalStreamHeadersAreSanitizedScopedAndNeverEnterLocalPathOnDesktop() = runBlocking {
        val cdnAuthSeen = AtomicReference<String?>()
        val cdnCustomSeen = AtomicReference<String?>()
        val redirectCustomSeen = AtomicReference<String?>()
        val payload = generateSineWav(durationSeconds = 1, sampleRate = 44100)

        val cdnServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val hopServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val tempLocalWav = File.createTempFile("sonora_local_guard_", ".wav")
        try {
            tempLocalWav.writeBytes(payload)
            val cdnBase = "http://127.0.0.1:${cdnServer.address.port}"
            val hopBase = "http://127.0.0.1:${hopServer.address.port}"

            cdnServer.createContext("/ext-start") { ex ->
                cdnAuthSeen.set(ex.requestHeaders.getFirst("Authorization"))
                cdnCustomSeen.set(ex.requestHeaders.getFirst("X-Provider-Hint"))
                ex.responseHeaders.add("Location", "$hopBase/final.wav")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
            hopServer.createContext("/final.wav") { ex ->
                redirectCustomSeen.set(ex.requestHeaders.getFirst("X-Provider-Hint"))
                ex.responseHeaders.add("Content-Type", "audio/wav")
                ex.sendResponseHeaders(200, payload.size.toLong())
                ex.responseBody.use { it.write(payload) }
            }
            cdnServer.start()
            hopServer.start()

            // 1. Custom non-auth header sent to initial external host, Authorization stripped, custom header stripped across origins
            val opened = HttpAudioStreamOpener.openWithRedirects(
                initialUrl = "$cdnBase/ext-start",
                backendServerUrl = "http://127.0.0.1:8080",
                authToken = "sonora-jwt-should-not-leak",
                requestHeaders = mapOf(
                    "X-Provider-Hint" to "audius-cdn",
                    "Authorization" to "Bearer should-be-stripped",
                ),
            )
            assertEquals("$hopBase/final.wav", opened.finalUrl)
            assertContentEquals(payload, opened.connection.inputStream.use { it.readBytes() })
            opened.connection.disconnect()
            assertNull(cdnAuthSeen.get(), "External stream must NEVER receive Authorization header")
            assertEquals("audius-cdn", cdnCustomSeen.get())
            assertNull(redirectCustomSeen.get(), "Origin-scoped external headers must be stripped on cross-origin redirect")

            // 2. DesktopAudioPlayerController rejects external track missing resolvedStreamUrl (never opens localUri!)
            val controller = DesktopAudioPlayerController()
            val receivedEvents = Channel<PlayerEngineEvent>(Channel.UNLIMITED)
            val collectorJob = launch(start = CoroutineStart.UNDISPATCHED) {
                controller.events.collect { receivedEvents.trySend(it) }
            }
            suspend fun awaitEvent(timeoutMs: Long = 5_000L, predicate: (PlayerEngineEvent) -> Boolean): PlayerEngineEvent =
                withTimeout(timeoutMs) {
                    while (true) {
                        val ev = receivedEvents.receive()
                        if (predicate(ev)) return@withTimeout ev
                    }
                    error("unreachable")
                }

            try {
                controller.updateAuthContext("http://127.0.0.1:8080", "sonora-jwt-should-not-leak")
                val externalTrack = Track(
                    id = "ext-uuid-1",
                    title = "External Track",
                    sourceType = AudioSourceType.AUDIUS,
                    provider = "audius",
                    externalId = "trk-1",
                    localUri = tempLocalWav.absolutePath, // Must be ignored for external tracks!
                    format = AudioFormat.WAV,
                )
                controller.loadTrack(track = externalTrack, autoPlay = false, resolvedStreamUrl = null)
                val event = awaitEvent(3_000L) { it is PlayerEngineEvent.Error }
                assertTrue(event is PlayerEngineEvent.Error, "Expected Error when external track has no resolvedStreamUrl, got $event")

                // 3. With valid resolvedStreamUrl, external track loads and plays via HTTP redirect without leaking JWT
                cdnAuthSeen.set(null)
                controller.setVolume(0.0f) // Keep test silent on developer speakers
                controller.loadTrack(
                    track = externalTrack,
                    autoPlay = true,
                    resolvedStreamUrl = "$cdnBase/ext-start",
                    requestHeaders = mapOf("X-Provider-Hint" to "audius-cdn"),
                )
                val startedEvent = awaitEvent(5_000L) {
                    (it is PlayerEngineEvent.PlayingChanged && it.isPlaying) || it is PlayerEngineEvent.Error
                }
                assertTrue(
                    startedEvent is PlayerEngineEvent.PlayingChanged && startedEvent.isPlaying,
                    "Expected external track playback to start, got $startedEvent",
                )
                assertNull(cdnAuthSeen.get(), "DesktopAudioPlayerController must never send Sonora JWT to external stream")
                val posEvent = awaitEvent(5_000L) {
                    it is PlayerEngineEvent.PositionUpdate || it is PlayerEngineEvent.TrackCompleted || it is PlayerEngineEvent.Error
                }
                assertFalse(posEvent is PlayerEngineEvent.Error, "Unexpected playback error during external stream: $posEvent")
                controller.stop()

                // Drain any pending PlayingChanged(false) from stop()
                while (receivedEvents.tryReceive().isSuccess) { /* drain */ }

                // 4. Local file playback regression check (loads & plays local WAV cleanly)
                val localTrack = Track(
                    id = "local-wav-1",
                    title = "Local Tone",
                    sourceType = AudioSourceType.LOCAL,
                    localUri = tempLocalWav.absolutePath,
                    format = AudioFormat.WAV,
                )
                controller.loadTrack(track = localTrack, autoPlay = true)
                val localStarted = awaitEvent(5_000L) {
                    (it is PlayerEngineEvent.PlayingChanged && it.isPlaying) || it is PlayerEngineEvent.Error
                }
                assertTrue(
                    localStarted is PlayerEngineEvent.PlayingChanged && localStarted.isPlaying,
                    "Local WAV playback regressed: $localStarted",
                )
                val localProgress = awaitEvent(5_000L) {
                    it is PlayerEngineEvent.PositionUpdate || it is PlayerEngineEvent.TrackCompleted || it is PlayerEngineEvent.Error
                }
                assertFalse(localProgress is PlayerEngineEvent.Error, "Unexpected playback error during local WAV: $localProgress")
            } finally {
                collectorJob.cancel()
                controller.release()
            }
        } finally {
            cdnServer.stop(0)
            hopServer.stop(0)
            tempLocalWav.delete()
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
