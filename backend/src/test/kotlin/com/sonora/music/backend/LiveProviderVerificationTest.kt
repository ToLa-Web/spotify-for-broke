package com.sonora.music.backend

import com.fasterxml.jackson.databind.ObjectMapper
import com.sonora.music.backend.config.SonoraProperties
import com.sonora.music.backend.provider.AudiusProviderClient
import com.sonora.music.backend.provider.InternetArchiveProviderClient
import com.sonora.music.backend.provider.JamendoProviderClient
import com.sonora.music.backend.provider.ProviderHttpConfig
import com.sonora.music.backend.service.CatalogService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

/**
 * Live end-to-end verification against REAL Audius, Jamendo, and Internet Archive APIs
 * including artwork verification and actual playable audio byte verification (HTTP 200/206 +
 * audio Content-Type + valid MP3/OGG/FLAC/WAV header magic bytes, sent with ZERO auth headers).
 *
 * Run explicitly via: ./gradlew :backend:test -Dsonora.liveProviderTests=true --tests "*LiveProviderVerificationTest"
 */
class LiveProviderVerificationTest {

    private fun loadDotEnv(): Map<String, String> {
        val candidates = listOf(File(".env"), File("../.env"))
        val envFile = candidates.firstOrNull { it.exists() && it.isFile } ?: return emptyMap()
        return envFile.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains("=") }
            .associate { line ->
                val idx = line.indexOf('=')
                line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }
    }

    private fun buildLiveClients(): Triple<AudiusProviderClient, JamendoProviderClient, InternetArchiveProviderClient> {
        val env = loadDotEnv()
        val props = SonoraProperties(
            providers = SonoraProperties.ProvidersProperties(
                audius = SonoraProperties.AudiusProperties(
                    appName = env["SONORA_AUDIUS_APP_NAME"] ?: "Sonora",
                    apiKey = env["SONORA_AUDIUS_API_KEY"].orEmpty(),
                    bearerToken = env["SONORA_AUDIUS_BEARER_TOKEN"].orEmpty(),
                ),
                jamendo = SonoraProperties.JamendoProperties(
                    clientId = env["SONORA_JAMENDO_CLIENT_ID"].orEmpty(),
                    clientSecret = env["SONORA_JAMENDO_CLIENT_SECRET"].orEmpty(),
                ),
                internetArchive = SonoraProperties.InternetArchiveProperties(
                    userAgent = env["SONORA_ARCHIVE_USER_AGENT"] ?: "Sonora/1.0 (personal music player)",
                ),
            ),
        )
        val httpConfig = ProviderHttpConfig()
        val restClient = httpConfig.providerRestClient(RestClient.builder())
        val noRedirectClient = httpConfig.providerNoRedirectRestClient(RestClient.builder())
        val mapper = ObjectMapper()
        return Triple(
            AudiusProviderClient(props, restClient, noRedirectClient, mapper),
            JamendoProviderClient(props, restClient, noRedirectClient, mapper),
            InternetArchiveProviderClient(props, restClient, noRedirectClient, mapper),
        )
    }

    @Test
    fun verifyLiveAudiusJamendoInternetArchiveAndActualPlayableAudio() {
        val runLive = System.getProperty("sonora.liveProviderTests") == "true" ||
            System.getenv("SONORA_LIVE_PROVIDER_TESTS") == "true"
        assumeTrue(
            runLive,
            "Skipping live external API tests unless SONORA_LIVE_PROVIDER_TESTS=true",
        )

        val (audius, jamendo, archive) = buildLiveClients()
        assertTrue(audius.isEnabled(), "Audius credentials should be loaded from .env")
        assertTrue(jamendo.isEnabled(), "Jamendo client_id should be loaded from .env")
        assertTrue(archive.isEnabled(), "Internet Archive should always be enabled")

        // 1. AUDIUS: trending, search, track details, artwork, stream URL resolution, ACTUAL MP3 bytes
        val audiusTrending = audius.getTrendingTracks(limit = 3)
        assertTrue(audiusTrending.isNotEmpty(), "Audius trending should return tracks")
        val audiusTrack = audiusTrending.first { it.isStreamable }
        val audiusDetails = audius.getTrackDetails(audiusTrack.externalId)
        assertNotNull(audiusDetails)
        assertTrue(audius.searchTracks("electronic", limit = 3).isNotEmpty())
        audiusTrack.artworkUrl?.let { verifyReachableImage(it) }
        val audiusStream = audius.resolveStreamUrl(audiusTrack.externalId)
        assertTrue(audiusStream.requiredHeaders.isEmpty(), "Client must not receive Audius secret headers")
        val audiusAudioCheck = verifyActualPlayableAudioBytes(audiusStream.streamUrl)
        println("[LIVE AUDIUS] title='${audiusTrack.title}' artist='${audiusTrack.artist}' resolvedHost=${URI.create(audiusStream.streamUrl).host} $audiusAudioCheck")

        // 2. JAMENDO: search, trending, track details, album tracks, license metadata, artwork, ACTUAL MP3 bytes
        val jamendoSearch = jamendo.searchTracks("ambient", limit = 3)
        assertTrue(jamendoSearch.isNotEmpty(), "Jamendo search should return tracks")
        val jamendoTrack = jamendoSearch.first { it.isStreamable }
        assertNotNull(jamendoTrack.license.url, "Jamendo track must include Creative Commons license URL")
        assertTrue(jamendoTrack.license.name.isNotBlank())
        assertNotNull(jamendo.getTrackDetails(jamendoTrack.externalId))
        jamendoTrack.albumId?.let { albId ->
            val album = jamendo.getCollectionItems(albId)
            assertNotNull(album)
            assertTrue(album!!.tracks.isNotEmpty())
        }
        jamendoTrack.artworkUrl?.let { verifyReachableImage(it) }
        val jamendoStream = jamendo.resolveStreamUrl(jamendoTrack.externalId)
        val jamendoAudioCheck = verifyActualPlayableAudioBytes(jamendoStream.streamUrl)
        println("[LIVE JAMENDO] title='${jamendoTrack.title}' artist='${jamendoTrack.artist}' license='${jamendoTrack.license.name}' dlAllowed=${jamendoTrack.license.downloadAllowed} $jamendoAudioCheck")

        // 3. INTERNET ARCHIVE: lazy search, collection metadata, audio file selection, stream resolution, ACTUAL audio bytes
        val archiveSearch = archive.searchTracks("jazz", limit = 3)
        assertTrue(archiveSearch.isNotEmpty(), "Internet Archive music search should return recordings")
        val archiveCollection = archiveSearch.firstNotNullOfOrNull { item ->
            archive.getCollectionItems(item.externalId)?.takeIf { it.tracks.isNotEmpty() }
        }
        assertNotNull(archiveCollection, "Should find an Internet Archive recording with playable cross-platform tracks")
        val archiveTrack = archiveCollection!!.tracks.first()
        archiveTrack.artworkUrl?.let { verifyReachableImage(it) }
        val archiveStream = archive.resolveStreamUrl(archiveTrack.externalId)
        val archiveAudioCheck = verifyActualPlayableAudioBytes(archiveStream.streamUrl)
        println("[LIVE ARCHIVE] item='${archiveCollection.externalId}' track='${archiveTrack.title}' format=${archiveTrack.format} resolvedHost=${URI.create(archiveStream.streamUrl).host} $archiveAudioCheck")

        // 4. Unified CatalogService fan-out across all 3 providers
        val catalogService = CatalogService(listOf(audius, jamendo, archive))
        val unified = catalogService.searchTracks(query = "piano", limit = 2)
        assertEquals(3, unified.providersQueried.size)
        assertTrue(unified.tracks.size >= 3, "Unified search should merge results across providers")
        assertTrue(unified.errors.isEmpty(), "Expected zero provider errors, got: ${unified.errors}")
        val providersSeen = unified.tracks.map { it.provider }.toSet()
        assertTrue(providersSeen.containsAll(setOf("audius", "jamendo", "internet_archive")))
        catalogService.shutdown()
        println("[LIVE UNIFIED CATALOG] providersQueried=${unified.providersQueried} mergedTracks=${unified.tracks.size}")
    }

    private fun verifyReachableImage(url: String) {
        val conn = openDirectFollowingRedirects(url)
        try {
            val code = conn.responseCode
            val contentType = conn.contentType.orEmpty().lowercase()
            assertTrue(code in 200..299, "Artwork URL failed with HTTP $code: $url")
            assertTrue(contentType.contains("image"), "Expected image Content-Type, got '$contentType' for $url")
        } finally {
            conn.disconnect()
        }
    }

    private fun verifyActualPlayableAudioBytes(streamUrl: String): String {
        val conn = openDirectFollowingRedirects(streamUrl, rangeHeader = "bytes=0-16383")
        try {
            val code = conn.responseCode
            assertTrue(code == 200 || code == 206, "Audio stream returned HTTP $code for $streamUrl")
            val contentType = conn.contentType.orEmpty().lowercase()
            assertFalse(contentType.contains("text/html"), "Audio stream returned HTML instead of audio: $contentType")
            val bytes = conn.inputStream.use { input ->
                val buf = ByteArray(16_384)
                var total = 0
                while (total < buf.size) {
                    val r = input.read(buf, total, buf.size - total)
                    if (r <= 0) break
                    total += r
                }
                buf.copyOf(total)
            }
            assertTrue(bytes.size >= 512, "Audio payload too small (${bytes.size} bytes)")
            val validMagic = hasValidAudioSignature(bytes)
            assertTrue(validMagic, "First bytes do not match valid MP3/OGG/FLAC/WAV signature (contentType=$contentType)")
            return "HTTP=$code contentType=$contentType sampleBytes=${bytes.size} validAudioHeader=$validMagic"
        } finally {
            conn.disconnect()
        }
    }

    private fun hasValidAudioSignature(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val ascii3 = String(bytes, 0, 3)
        val ascii4 = String(bytes, 0, 4)
        if (ascii3 == "ID3" || ascii4 == "OggS" || ascii4 == "fLaC" || ascii4 == "RIFF") return true
        // Raw MP3 frame sync (0xFF followed by 0xE0..0xFF) anywhere in first 512 bytes
        for (i in 0 until minOf(bytes.size - 1, 512)) {
            if ((bytes[i].toInt() and 0xFF) == 0xFF && (bytes[i + 1].toInt() and 0xE0) == 0xE0) {
                return true
            }
        }
        return false
    }

    private fun openDirectFollowingRedirects(initialUrl: String, rangeHeader: String? = null): HttpURLConnection {
        var current = initialUrl
        for (hop in 0..6) {
            val uri = URI.create(current)
            val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", "Sonora/1.0")
                if (rangeHeader != null) setRequestProperty("Range", rangeHeader)
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location") ?: error("Redirect missing Location")
                conn.disconnect()
                current = uri.resolve(loc).toString()
                continue
            }
            return conn
        }
        error("Too many redirects for $initialUrl")
    }
}
