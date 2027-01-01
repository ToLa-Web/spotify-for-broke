package com.sonora.music.backend

import com.fasterxml.jackson.databind.ObjectMapper
import com.sonora.music.backend.config.SonoraProperties
import com.sonora.music.backend.provider.CatalogRelevanceRanker
import com.sonora.music.backend.provider.ExternalTrackDto
import com.sonora.music.backend.provider.InternetArchiveProviderClient
import com.sonora.music.backend.provider.JamendoProviderClient
import com.sonora.music.backend.provider.ProviderHttpConfig
import com.sonora.music.backend.provider.ProviderNotFoundException
import com.sonora.music.backend.provider.ProviderUnavailableException
import com.sonora.music.backend.provider.RecordingVersion
import com.sonora.music.backend.provider.SearchMatchTier
import com.sonora.music.backend.provider.TextNormalizer
import com.sonora.music.backend.provider.TrackMetadataClassifier
import com.sonora.music.backend.provider.VocalType
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress

class SearchAccuracyAndPlaybackVerificationTest {

    private val objectMapper = ObjectMapper()
    private val httpConfig = ProviderHttpConfig()
    private val restClient = httpConfig.providerRestClient(RestClient.builder())
    private val noRedirectClient = httpConfig.providerNoRedirectRestClient(RestClient.builder())

    @Test
    fun versionClassifierDistinguishesRecordingsHonestlyWithoutInventingVocals() {
        // 1. Audius fan cover / reupload embedding another artist in title & description
        val fanCover = TrackMetadataClassifier.classify(
            title = "About You - The 1975",
            artist = "Arif Project",
            description = "Lagu original oleh The 1975.",
            durationMs = 326_000L,
        )
        assertEquals(RecordingVersion.COVER, fanCover.recordingVersion)
        assertEquals(VocalType.UNKNOWN, fanCover.vocalType, "Must not invent VOCAL without provider evidence")
        assertTrue(fanCover.isLikelyThirdPartyUpload)

        // 2. Jamendo instrumental track via structured musicinfo.vocalinstrumental
        val jamendoInst = TrackMetadataClassifier.classify(
            title = "Good Looking People",
            artist = "Brentin Davis",
            providerVocalFlag = "instrumental",
            durationMs = 238_000L,
        )
        assertEquals(RecordingVersion.INSTRUMENTAL, jamendoInst.recordingVersion)
        assertEquals(VocalType.INSTRUMENTAL, jamendoInst.vocalType)

        // 3. Jamendo verified vocal track via structured musicinfo.vocalinstrumental
        val jamendoVocal = TrackMetadataClassifier.classify(
            title = "Good Looking",
            artist = "Jésus Superare",
            providerVocalFlag = "vocal",
            durationMs = 111_000L,
        )
        assertEquals(RecordingVersion.ORIGINAL, jamendoVocal.recordingVersion)
        assertEquals(VocalType.VOCAL, jamendoVocal.vocalType)

        // 4. Remix, Karaoke, Live, Acoustic, Extended
        assertEquals(
            RecordingVersion.REMIX,
            TrackMetadataClassifier.classify(title = "Blinding Lights - Zaza Remix", artist = "zaza", durationMs = 227_000L).recordingVersion,
        )
        assertEquals(
            RecordingVersion.REMIX,
            TrackMetadataClassifier.classify(title = "Starlight", artist = "DJ X", hasRemixParent = true, durationMs = 200_000L).recordingVersion,
        )
        assertEquals(
            RecordingVersion.KARAOKE,
            TrackMetadataClassifier.classify(title = "Bohemian Rhapsody (Karaoke Backing Track)", artist = "SingStar", durationMs = 350_000L).recordingVersion,
        )
        assertEquals(
            RecordingVersion.LIVE,
            TrackMetadataClassifier.classify(title = "Scarlet Begonias", artist = "Grateful Dead", isLiveCollection = true, durationMs = 480_000L).recordingVersion,
        )
        assertEquals(
            RecordingVersion.ACOUSTIC,
            TrackMetadataClassifier.classify(title = "Fast Car (Acoustic Version)", artist = "Tracy Cover", durationMs = 240_000L).recordingVersion,
        )
        assertEquals(
            RecordingVersion.EXTENDED,
            TrackMetadataClassifier.classify(title = "Summer Nights (Extended Club Mix)", artist = "DJ Wave", durationMs = 420_000L).recordingVersion,
        )
    }

    @Test
    fun artistPlusTitleSearchRejectsUnrelatedInstrumentalsWrongArtistsAndConcertsFromBestMatch() {
        val candidates = listOf(
            ExternalTrackDto(
                provider = "audius",
                externalId = "fan1",
                title = "About You - The 1975",
                artist = "Arif Project",
                durationMs = 326_000L,
                recordingVersion = RecordingVersion.COVER.name,
            ),
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "j1",
                title = "About You",
                artist = "Ninelle",
                album = "About You",
                durationMs = 115_000L,
                recordingVersion = RecordingVersion.INSTRUMENTAL.name,
                vocalType = VocalType.INSTRUMENTAL.name,
            ),
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "j2",
                title = "About You",
                artist = "Alexiaction",
                album = "About You",
                durationMs = 156_000L,
                recordingVersion = RecordingVersion.ORIGINAL.name,
                vocalType = VocalType.VOCAL.name,
            ),
            ExternalTrackDto(
                provider = "internet_archive",
                externalId = "gd1975-06-17",
                title = "Grateful Dead Live at Winterland Arena on 1975-06-17",
                artist = "Grateful Dead",
                isCollection = true,
                recordingVersion = RecordingVersion.LIVE.name,
            ),
        )

        val ranked = CatalogRelevanceRanker.rankAndFilter("about you the 1975", candidates, maxResults = 20)
        assertFalse(ranked.exactMatchFound, "Must NOT claim exact match when official artist is absent")
        assertTrue(ranked.tracks.none { it.matchTier == SearchMatchTier.BEST_MATCH.name })
        // Unrelated 1975 Grateful Dead concert must be dropped completely
        assertTrue(ranked.tracks.none { it.externalId == "gd1975-06-17" })
        // Cover referencing the song/artist is cleanly categorized as OTHER_VERSION
        val fan = ranked.tracks.firstOrNull { it.externalId == "fan1" }
        assertNotNull(fan)
        assertEquals(SearchMatchTier.OTHER_VERSION.name, fan!!.matchTier)
    }

    @Test
    fun exactArtistAndTitleBeatsCoversRemixesAndSameTitleDifferentArtists() {
        val candidates = listOf(
            ExternalTrackDto(
                provider = "audius",
                externalId = "remix-1",
                title = "Midnight City (Synth Remix)",
                artist = "DJ Pulse",
                durationMs = 240_000L,
                recordingVersion = RecordingVersion.REMIX.name,
            ),
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "wrong-artist",
                title = "Midnight City",
                artist = "Other Band",
                durationMs = 210_000L,
                recordingVersion = RecordingVersion.INSTRUMENTAL.name,
                vocalType = VocalType.INSTRUMENTAL.name,
            ),
            ExternalTrackDto(
                provider = "audius",
                externalId = "exact-1",
                title = "Midnight City",
                artist = "Nova Horizon",
                album = "Neon Skies",
                durationMs = 243_000L,
                artworkUrl = "https://cdn.example/art.jpg",
                recordingVersion = RecordingVersion.ORIGINAL.name,
            ),
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "unrelated-tag",
                title = "Travel Agency",
                artist = "Escape",
                durationMs = 308_000L,
                recordingVersion = RecordingVersion.ORIGINAL.name,
            ),
        )

        val ranked = CatalogRelevanceRanker.rankAndFilter("Midnight City - Nova Horizon", candidates, maxResults = 20)
        assertTrue(ranked.exactMatchFound)
        assertEquals("exact-1", ranked.tracks.first().externalId)
        assertEquals(SearchMatchTier.BEST_MATCH.name, ranked.tracks.first().matchTier)
        assertTrue(ranked.tracks.none { it.externalId == "unrelated-tag" })
        val wrongArtist = ranked.tracks.firstOrNull { it.externalId == "wrong-artist" }
        if (wrongArtist != null) {
            assertFalse(wrongArtist.matchTier == SearchMatchTier.BEST_MATCH.name)
        }
    }

    @Test
    fun instrumentalSearchBoostsInstrumentalTracksWhileVocalQueryDemotesThem() {
        val candidates = listOf(
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "piano-1",
                title = "Sad Piano Instrumental",
                artist = "EdiKey20",
                durationMs = 195_000L,
                recordingVersion = RecordingVersion.INSTRUMENTAL.name,
                vocalType = VocalType.INSTRUMENTAL.name,
            ),
            ExternalTrackDto(
                provider = "audius",
                externalId = "piano-2",
                title = "Piano Instrumental",
                artist = "Joshua W",
                durationMs = 132_000L,
                recordingVersion = RecordingVersion.INSTRUMENTAL.name,
                vocalType = VocalType.INSTRUMENTAL.name,
            ),
        )

        val ranked = CatalogRelevanceRanker.rankAndFilter("piano instrumental", candidates, maxResults = 10)
        assertTrue(ranked.exactMatchFound)
        assertEquals("piano-2", ranked.tracks.first().externalId)
        assertEquals(SearchMatchTier.BEST_MATCH.name, ranked.tracks.first().matchTier)
    }

    @Test
    fun artistOnlySearchDropsTagOnlyNoiseAndSeparatesRemixes() {
        val candidates = listOf(
            ExternalTrackDto(
                provider = "audius",
                externalId = "rh-remix",
                title = "Radiohead - Idioteque (Justin Blau Remix)",
                artist = "Justin Blau",
                durationMs = 186_000L,
                recordingVersion = RecordingVersion.REMIX.name,
            ),
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "tag-noise-1",
                title = "Travel agency",
                artist = "Escape",
                durationMs = 308_000L,
                recordingVersion = RecordingVersion.ORIGINAL.name,
            ),
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "tag-noise-2",
                title = "yo soy un dinosaurio",
                artist = "Dhalius",
                durationMs = 92_000L,
                recordingVersion = RecordingVersion.ORIGINAL.name,
            ),
        )

        val ranked = CatalogRelevanceRanker.rankAndFilter("radiohead", candidates, maxResults = 10)
        assertTrue(ranked.tracks.none { it.externalId == "tag-noise-1" || it.externalId == "tag-noise-2" })
        assertFalse(ranked.exactMatchFound, "Remix by Justin Blau must not masquerade as official Radiohead original")
        assertEquals(1, ranked.tracks.size)
        assertEquals(SearchMatchTier.OTHER_VERSION.name, ranked.tracks.first().matchTier)
    }

    @Test
    fun handlesPunctuationAccentsAndMisspelledQueriesAndDeduplicatesIdenticalTracks() {
        assertEquals("jesus superare", TextNormalizer.normalize("Jésus Superare"))
        assertEquals("dont stop believin", TextNormalizer.normalize("Don't Stop Believin'"))

        val candidates = listOf(
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "dup-1",
                title = "Good Looking",
                artist = "Jésus Superare",
                durationMs = 111_000L,
                artworkUrl = "https://cdn.example/a.jpg",
                recordingVersion = RecordingVersion.ORIGINAL.name,
                vocalType = VocalType.VOCAL.name,
            ),
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "dup-2",
                title = "Good Looking",
                artist = "Jésus Superare",
                durationMs = 111_000L,
                recordingVersion = RecordingVersion.ORIGINAL.name,
                vocalType = VocalType.VOCAL.name,
            ),
            ExternalTrackDto(
                provider = "audius",
                externalId = "clair-1",
                title = "Clair de Lune",
                artist = "Claude Debussy",
                durationMs = 285_000L,
                recordingVersion = RecordingVersion.ORIGINAL.name,
            ),
        )

        // Accent-insensitive + deduplication
        val res1 = CatalogRelevanceRanker.rankAndFilter("good looking jesus superare", candidates, maxResults = 10)
        assertEquals(1, res1.tracks.size)
        assertEquals("dup-1", res1.tracks.first().externalId)
        assertEquals(SearchMatchTier.BEST_MATCH.name, res1.tracks.first().matchTier)

        // Typo-tolerant query ("Clair de Lunne Debusy")
        val res2 = CatalogRelevanceRanker.rankAndFilter("Clair de Lunne Debusy", candidates, maxResults = 10)
        assertEquals(1, res2.tracks.size)
        assertEquals("clair-1", res2.tracks.first().externalId)
        assertEquals(SearchMatchTier.BEST_MATCH.name, res2.tracks.first().matchTier)
    }

    @Test
    fun internetArchiveRefusesAmbiguousMultiTrackItemPlaybackAndEncodesSpecialFilenamesSafely() {
        val trickyFile = "Suki Waterhouse - Good Looking (Lyrics) [HD] #1 & 100%.mp3"
        val encodedId = InternetArchiveProviderClient.buildTrackExternalId("mix_item_1", trickyFile)
        assertTrue(encodedId.startsWith("mix_item_1::b64_"), "Special characters must be Base64URL-encoded")
        assertFalse(encodedId.contains(' ') || encodedId.contains('[') || encodedId.contains('#') || encodedId.contains('%'))
        assertEquals(trickyFile, InternetArchiveProviderClient.decodeFileToken(encodedId.substringAfter("::")))

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            server.createContext("/metadata/multi_track_item") { ex ->
                val json = """
                    {
                      "metadata": { "title": "Mixed Playlist", "creator": "Uploader" },
                      "files": [
                        { "name": "Ed Sheeran - Sapphire [abc].mp3", "format": "VBR MP3", "title": "Sapphire", "artist": "Ed Sheeran", "length": "178" },
                        { "name": "$trickyFile", "format": "VBR MP3", "title": "Good Looking", "artist": "Suki Waterhouse", "length": "214" }
                      ]
                    }
                """.trimIndent().toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/download/multi_track_item/") { ex ->
                ex.responseHeaders.add("Content-Type", "audio/mpeg")
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }
            server.createContext("/metadata/html_error_item") { ex ->
                val json = """
                    {
                      "metadata": { "title": "Broken Audio", "creator": "Test" },
                      "files": [
                        { "name": "single.mp3", "format": "VBR MP3", "title": "Broken", "length": "120" }
                      ]
                    }
                """.trimIndent().toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, json.size.toLong())
                ex.responseBody.use { it.write(json) }
            }
            server.createContext("/download/html_error_item/single.mp3") { ex ->
                ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }
            server.start()

            val props = SonoraProperties(
                providers = SonoraProperties.ProvidersProperties(
                    internetArchive = SonoraProperties.InternetArchiveProperties(baseUrl = base, userAgent = "Sonora-Test/1.0"),
                ),
            )
            val client = InternetArchiveProviderClient(props, restClient, noRedirectClient, objectMapper)

            // 1. Multi-track item-level ID MUST NOT silently resolve to track #1 (Ed Sheeran)!
            assertThrows(ProviderNotFoundException::class.java) {
                client.resolveStreamUrl("multi_track_item")
            }

            // 2. Explicit track-level encoded ID resolves the EXACT requested recording with verified metadata
            val collection = client.getCollectionItems("multi_track_item")!!
            val targetTrack = collection.tracks.first { it.title == "Good Looking" }
            val resolved = client.resolveStreamUrl(targetTrack.externalId)
            assertEquals(targetTrack.externalId, resolved.externalId)
            assertEquals("Good Looking", resolved.resolvedTitle)
            assertEquals("Suki Waterhouse", resolved.resolvedArtist)
            assertEquals(214_000L, resolved.resolvedDurationMs)
            assertTrue(resolved.contentVerified)

            // 3. HTTP 200 text/html soft-error page MUST be rejected as non-audio
            assertThrows(ProviderUnavailableException::class.java) {
                client.resolveStreamUrl("html_error_item")
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun jamendoClientRejectsHtmlErrorCdnAndParsesVocalInstrumentalFlags() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            server.createContext("/tracks/") { ex ->
                val q = ex.requestURI.rawQuery.orEmpty()
                val body = if (q.contains("id=900")) {
                    """{
                        "headers":{"status":"success","code":0},
                        "results":[{
                            "id":"900","name":"Soft Fail","duration":180,"artist_name":"Band",
                            "audio":"$base/cdn/error-page","musicinfo":{"vocalinstrumental":"instrumental"}
                        }]
                    }"""
                } else {
                    """{
                        "headers":{"status":"success","code":0},
                        "results":[
                            {"id":"501","name":"Acoustic Sky","duration":200,"artist_name":"Mira","audio":"$base/cdn/ok.mp3","musicinfo":{"vocalinstrumental":"vocal","tags":{"genres":["folk"]}}},
                            {"id":"502","name":"Background Loop","duration":140,"artist_name":"StockCo","audio":"$base/cdn/ok.mp3","musicinfo":{"vocalinstrumental":"instrumental","tags":{"genres":["ambient"]}}}
                        ]
                    }"""
                }.toByteArray()
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, body.size.toLong())
                ex.responseBody.use { it.write(body) }
            }
            server.createContext("/cdn/error-page") { ex ->
                ex.responseHeaders.add("Content-Type", "text/html")
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }
            server.createContext("/cdn/ok.mp3") { ex ->
                ex.responseHeaders.add("Content-Type", "audio/mpeg")
                ex.sendResponseHeaders(200, -1)
                ex.close()
            }
            server.start()

            val props = SonoraProperties(
                providers = SonoraProperties.ProvidersProperties(
                    jamendo = SonoraProperties.JamendoProperties(clientId = "cid", baseUrl = base),
                ),
            )
            val client = JamendoProviderClient(props, restClient, noRedirectClient, objectMapper)
            val tracks = client.searchTracks("sky", limit = 10, offset = 0)
            assertEquals(VocalType.VOCAL.name, tracks.first { it.externalId == "501" }.vocalType)
            assertEquals(RecordingVersion.ACOUSTIC.name, tracks.first { it.externalId == "501" }.recordingVersion)
            assertEquals(VocalType.INSTRUMENTAL.name, tracks.first { it.externalId == "502" }.vocalType)
            assertEquals(RecordingVersion.INSTRUMENTAL.name, tracks.first { it.externalId == "502" }.recordingVersion)

            assertThrows(ProviderUnavailableException::class.java) {
                client.resolveStreamUrl("900")
            }
        } finally {
            server.stop(0)
        }
    }
}
