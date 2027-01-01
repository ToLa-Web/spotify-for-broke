package com.sonora.music.backend

import com.fasterxml.jackson.databind.ObjectMapper
import com.sonora.music.backend.config.SonoraProperties
import com.sonora.music.backend.provider.AudiusProviderClient
import com.sonora.music.backend.provider.ExternalTrackDto
import com.sonora.music.backend.provider.InternetArchiveProviderClient
import com.sonora.music.backend.provider.JamendoProviderClient
import com.sonora.music.backend.provider.MusicProvider
import com.sonora.music.backend.provider.MusicProviderClient
import com.sonora.music.backend.provider.ProviderHttpConfig
import com.sonora.music.backend.provider.ProviderRateLimitException
import com.sonora.music.backend.provider.ProviderUnavailableException
import com.sonora.music.backend.provider.ResolvedStreamDto
import com.sonora.music.backend.service.CatalogService
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class MusicProvidersUnitTest {

    private val objectMapper = ObjectMapper()
    private val httpConfig = ProviderHttpConfig()
    private val restClient = httpConfig.providerRestClient(RestClient.builder())
    private val noRedirectClient = httpConfig.providerNoRedirectRestClient(RestClient.builder())

    @Test
    fun audiusProviderParsesMetadataResolvesRedirectAndStripsCredentialsOnCdn() {
        val gatewayApiKeySeen = AtomicReference<String?>()
        val gatewayBearerSeen = AtomicReference<String?>()
        val cdnAuthSeen = AtomicReference<String?>()
        val cdnApiKeySeen = AtomicReference<String?>()

        val cdnServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val audiusServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val cdnBase = "http://127.0.0.1:${cdnServer.address.port}"
            val audiusBase = "http://127.0.0.1:${audiusServer.address.port}"

            cdnServer.createContext("/cidstream/track1") { ex ->
                cdnAuthSeen.set(ex.requestHeaders.getFirst("Authorization"))
                cdnApiKeySeen.set(ex.requestHeaders.getFirst("x-api-key"))
                ex.responseHeaders.add("Content-Type", "audio/mpeg")
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }

            audiusServer.createContext("/v1/tracks/search") { ex ->
                gatewayApiKeySeen.set(ex.requestHeaders.getFirst("x-api-key"))
                gatewayBearerSeen.set(ex.requestHeaders.getFirst("Authorization"))
                val json = """
                    {
                      "data": [
                        {
                          "id": "aud123",
                          "title": "Neon Pulse",
                          "duration": 215,
                          "genre": "Electronic",
                          "is_streamable": true,
                          "is_downloadable": false,
                          "permalink": "/synthartist/neon-pulse",
                          "release_date": "2026-05-01",
                          "artwork": { "480x480": "https://cdn.example/art480.jpg" },
                          "user": { "id": "u42", "name": "Synth Artist", "handle": "synthartist" }
                        },
                        {
                          "id": "aud999",
                          "title": "Gated Track",
                          "duration": 180,
                          "is_streamable": false,
                          "user": { "id": "u99", "name": "Gated Artist" }
                        }
                      ]
                    }
                """.trimIndent().toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }

            audiusServer.createContext("/v1/tracks/aud123/stream") { ex ->
                ex.responseHeaders.add("Location", "$cdnBase/cidstream/track1?signature=signed123")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }

            audiusServer.createContext("/v1/tracks/trending") { ex ->
                ex.responseHeaders.add("Retry-After", "45")
                ex.sendResponseHeaders(429, -1)
                ex.close()
            }

            cdnServer.start()
            audiusServer.start()

            val props = SonoraProperties(
                providers = SonoraProperties.ProvidersProperties(
                    audius = SonoraProperties.AudiusProperties(
                        appName = "TestApp",
                        apiKey = "0xtestapikey",
                        bearerToken = "audius-secret-bearer",
                        baseUrl = audiusBase,
                    ),
                ),
            )
            val client = AudiusProviderClient(props, restClient, noRedirectClient, objectMapper)
            assertTrue(client.isEnabled())

            val results = client.searchTracks("neon", limit = 10, offset = 0)
            assertEquals(2, results.size)
            assertEquals("audius", results[0].provider)
            assertEquals("aud123", results[0].externalId)
            assertEquals("Neon Pulse", results[0].title)
            assertEquals("Synth Artist", results[0].artist)
            assertEquals(215_000L, results[0].durationMs)
            assertEquals("https://cdn.example/art480.jpg", results[0].artworkUrl)
            assertEquals("https://audius.co/synthartist/neon-pulse", results[0].pageUrl)
            assertTrue(results[0].isStreamable)
            assertFalse(results[1].isStreamable)

            // Verify credentials went to Audius API gateway
            assertEquals("0xtestapikey", gatewayApiKeySeen.get())
            assertEquals("Bearer audius-secret-bearer", gatewayBearerSeen.get())

            // Resolve stream -> follows 302 to CDN WITHOUT forwarding Audius credentials to CDN
            val stream = client.resolveStreamUrl("aud123")
            assertEquals("$cdnBase/cidstream/track1?signature=signed123", stream.streamUrl)
            assertEquals("audio/mpeg", stream.mimeType)
            assertTrue(stream.directCdn)
            assertTrue(stream.requiredHeaders.isEmpty())
            assertNull(cdnAuthSeen.get(), "Audius Bearer token must not leak to external CDN")
            assertNull(cdnApiKeySeen.get(), "Audius API key must not leak to external CDN")

            // Non-streamable track rejected
            assertThrows(ProviderUnavailableException::class.java) {
                client.resolveStreamUrl("aud999")
            }

            // 429 rate limit mapped cleanly with Retry-After
            val rlEx = assertThrows(ProviderRateLimitException::class.java) {
                client.getTrendingTracks()
            }
            assertEquals(45L, rlEx.retryAfterSeconds)
        } finally {
            cdnServer.stop(0)
            audiusServer.stop(0)
        }
    }

    @Test
    fun jamendoProviderPreservesIndividualLicensesDownloadRightsAndAlbumTracks() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            server.createContext("/cdn/track1.mp3") { ex ->
                ex.responseHeaders.add("Content-Type", "audio/mpeg")
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }
            server.createContext("/tracks/") { ex ->
                val query = ex.requestURI.rawQuery.orEmpty()
                val json = if (query.contains("id=202")) {
                    """
                    {
                      "headers": { "status": "success", "code": 0 },
                      "results": [
                        {
                          "id": "202",
                          "name": "No Stream Track",
                          "duration": 100,
                          "artist_name": "Artist B",
                          "audio": "",
                          "audiodownload_allowed": false,
                          "license_ccurl": "http://creativecommons.org/licenses/by-nc-nd/3.0/"
                        }
                      ]
                    }
                    """.trimIndent()
                } else {
                    """
                    {
                      "headers": { "status": "success", "code": 0 },
                      "results": [
                        {
                          "id": "101",
                          "name": "Driftwood",
                          "duration": 190,
                          "artist_id": "a1",
                          "artist_name": "Mira Sol",
                          "album_id": "alb1",
                          "album_name": "Tides",
                          "album_image": "https://usercontent.jamendo.com/alb1.jpg",
                          "audio": "$base/cdn/track1.mp3",
                          "audiodownload_allowed": true,
                          "license_ccurl": "http://creativecommons.org/licenses/by/4.0/",
                          "shareurl": "https://www.jamendo.com/track/101",
                          "releasedate": "2025-09-12",
                          "musicinfo": { "tags": { "genres": ["ambient"] } }
                        },
                        {
                          "id": "102",
                          "name": "Nightfall",
                          "duration": 210,
                          "artist_id": "a2",
                          "artist_name": "Kiro",
                          "album_id": "alb2",
                          "album_name": "Dusk",
                          "audio": "$base/cdn/track1.mp3",
                          "audiodownload_allowed": false,
                          "license_ccurl": "http://creativecommons.org/licenses/by-nc-nd/3.0/"
                        }
                      ]
                    }
                    """.trimIndent()
                }.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/albums/tracks/") { ex ->
                val json = """
                    {
                      "headers": { "status": "success", "code": 0 },
                      "results": [
                        {
                          "id": "alb1",
                          "name": "Tides",
                          "artist_id": "a1",
                          "artist_name": "Mira Sol",
                          "image": "https://usercontent.jamendo.com/alb1.jpg",
                          "releasedate": "2025-09-12",
                          "tracks": [
                            {
                              "id": "101",
                              "position": "1",
                              "name": "Driftwood",
                              "duration": "190",
                              "audio": "$base/cdn/track1.mp3",
                              "audiodownload_allowed": true,
                              "license_ccurl": "http://creativecommons.org/licenses/by/4.0/"
                            }
                          ]
                        }
                      ]
                    }
                """.trimIndent().toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.start()

            val props = SonoraProperties(
                providers = SonoraProperties.ProvidersProperties(
                    jamendo = SonoraProperties.JamendoProperties(
                        clientId = "test-client-id",
                        baseUrl = base,
                    ),
                ),
            )
            val client = JamendoProviderClient(props, restClient, noRedirectClient, objectMapper)
            val tracks = client.searchTracks("ambient", limit = 10, offset = 0)
            assertEquals(2, tracks.size)

            // Individual track licenses & download flags must differ per track
            assertEquals("CC BY 4.0", tracks[0].license.name)
            assertEquals(true, tracks[0].license.commercialUseAllowed)
            assertTrue(tracks[0].license.downloadAllowed)

            assertEquals("CC BY-NC-ND 3.0", tracks[1].license.name)
            assertEquals(false, tracks[1].license.commercialUseAllowed)
            assertFalse(tracks[1].license.downloadAllowed)

            // Album tracks retrieval
            val album = client.getCollectionItems("alb1")
            assertNotNull(album)
            assertEquals("Tides", album!!.title)
            assertEquals(1, album.tracks.size)

            // Stream resolution succeeds for available track, fails cleanly for unavailable track
            val stream = client.resolveStreamUrl("101")
            assertEquals("$base/cdn/track1.mp3", stream.streamUrl)
            assertEquals("audio/mpeg", stream.mimeType)

            assertThrows(ProviderUnavailableException::class.java) {
                client.resolveStreamUrl("202")
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun internetArchiveUsesLazyTwoStepMetadataDeduplicatesFormatsAndChecksRights() {
        val metadataCalls = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            server.createContext("/advancedsearch.php") { ex ->
                val json = """
                    {
                      "response": {
                        "numFound": 2,
                        "docs": [
                          {
                            "identifier": "jazz_session_1977",
                            "title": "Live Jazz Session 1977",
                            "creator": "Blue Quartet",
                            "date": "1977-05-08",
                            "mediatype": "etree",
                            "collection": ["etree"],
                            "licenseurl": "https://creativecommons.org/licenses/by-nc/4.0/"
                          },
                          {
                            "identifier": "restricted_lending_book",
                            "title": "Restricted Item",
                            "creator": "Locked",
                            "mediatype": "audio",
                            "collection": ["inlibrary"]
                          }
                        ]
                      }
                    }
                """.trimIndent().toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/metadata/jazz_session_1977") { ex ->
                metadataCalls.incrementAndGet()
                val json = """
                    {
                      "metadata": {
                        "title": "Live Jazz Session 1977",
                        "creator": "Blue Quartet",
                        "year": "1977",
                        "licenseurl": "https://creativecommons.org/licenses/by-nc/4.0/"
                      },
                      "files": [
                        { "name": "private_master.mp3", "format": "VBR MP3", "private": "true", "title": "Secret" },
                        { "name": "jazz_session_1977.ffp.txt", "format": "Flac FingerPrint" },
                        { "name": "jazz_session_1977_vbr.m3u", "format": "VBR M3U" },
                        { "name": "d1t01.ogg", "format": "Ogg Vorbis", "length": "381.1" },
                        { "name": "d1t01.mp3", "format": "VBR MP3", "title": "Midnight Quartet", "track": "1", "length": "06:21", "bitrate": "192" },
                        { "name": "disc2/d2t01.flac", "format": "Flac", "title": "Encore", "track": "2", "length": "04:10" }
                      ]
                    }
                """.trimIndent().toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/download/jazz_session_1977/d1t01.mp3") { ex ->
                ex.responseHeaders.add("Location", "$base/ia-node/d1t01.mp3")
                ex.sendResponseHeaders(302, -1)
                ex.close()
            }
            server.createContext("/ia-node/d1t01.mp3") { ex ->
                ex.responseHeaders.add("Content-Type", "audio/mpeg")
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }
            server.start()

            val props = SonoraProperties(
                providers = SonoraProperties.ProvidersProperties(
                    internetArchive = SonoraProperties.InternetArchiveProperties(
                        baseUrl = base,
                        userAgent = "Sonora-Test/1.0",
                    ),
                ),
            )
            val client = InternetArchiveProviderClient(props, restClient, noRedirectClient, objectMapper)

            // Step 1: Search MUST NOT call /metadata (lazy two-step!) and filters out restricted inlibrary items
            val searchResults = client.searchTracks("jazz", limit = 10, offset = 0)
            assertEquals(1, searchResults.size)
            assertEquals("jazz_session_1977", searchResults[0].externalId)
            assertTrue(searchResults[0].isCollection)
            assertEquals(0, metadataCalls.get(), "Search must stay lazy and not call /metadata")

            // Step 2: Lazy collection expansion fetches /metadata once (then caches!)
            val collection = client.getCollectionItems("jazz_session_1977")
            assertNotNull(collection)
            assertEquals(1, metadataCalls.get())
            assertEquals(2, collection!!.tracks.size) // private file excluded, ogg+mp3 stem deduplicated to MP3

            val t1 = collection.tracks[0]
            assertEquals("Midnight Quartet", t1.title)
            assertEquals("MP3", t1.format)
            assertEquals(381_000L, t1.durationMs)
            assertEquals("jazz_session_1977::d1t01.mp3", t1.externalId)

            // Subdirectory filename safely URL-encoded in externalId
            val t2 = collection.tracks[1]
            assertEquals("Encore", t2.title)
            assertEquals("FLAC", t2.format)
            assertFalse(t2.externalId.contains('/'), "Subdirectory path must be URL-safe for @PathVariable")
            assertNotNull(client.getTrackDetails(t2.externalId))

            // Second metadata call hits cache (still 1 HTTP call!)
            assertEquals(1, metadataCalls.get())

            // Stream resolution resolves 302 redirect to regional storage node
            val stream = client.resolveStreamUrl(t1.externalId)
            assertEquals("$base/ia-node/d1t01.mp3", stream.streamUrl)
            assertEquals("MP3", stream.format)
            assertEquals("audio/mpeg", stream.mimeType)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun catalogServiceReturnsPartialResultsWhenOneProviderFails() {
        val healthyProvider = object : MusicProviderClient {
            override val provider = MusicProvider.AUDIUS
            override val requiresCredentials = true
            override fun isEnabled() = true
            override fun searchTracks(query: String, limit: Int, offset: Int) = listOf(
                ExternalTrackDto(provider = "audius", externalId = "ok1", title = "Working Ambient Song", artist = "Artist A", genre = "Ambient"),
            )
            override fun getTrendingTracks(genre: String?, limit: Int, offset: Int) = emptyList<ExternalTrackDto>()
            override fun getTrackDetails(externalId: String) = null
            override fun resolveStreamUrl(externalId: String) =
                ResolvedStreamDto("audius", externalId, "https://cdn.example/ok1.mp3")
        }
        val rateLimitedProvider = object : MusicProviderClient {
            override val provider = MusicProvider.JAMENDO
            override val requiresCredentials = true
            override fun isEnabled() = true
            override fun searchTracks(query: String, limit: Int, offset: Int): List<ExternalTrackDto> {
                throw ProviderRateLimitException(MusicProvider.JAMENDO, retryAfterSeconds = 30)
            }
            override fun getTrendingTracks(genre: String?, limit: Int, offset: Int) = emptyList<ExternalTrackDto>()
            override fun getTrackDetails(externalId: String) = null
            override fun resolveStreamUrl(externalId: String): ResolvedStreamDto {
                throw ProviderRateLimitException(MusicProvider.JAMENDO, retryAfterSeconds = 30)
            }
        }

        val service = CatalogService(listOf(healthyProvider, rateLimitedProvider))
        val res = service.searchTracks(query = "ambient", requestedProviders = listOf("audius", "jamendo"))
        assertEquals(1, res.tracks.size)
        assertEquals("Working Ambient Song", res.tracks[0].title)
        assertEquals(1, res.errors.size)
        assertEquals("jamendo", res.errors[0].provider)
        assertEquals("RATE_LIMITED", res.errors[0].code)
        assertEquals(30L, res.errors[0].retryAfterSeconds)
        service.shutdown()
    }
}
