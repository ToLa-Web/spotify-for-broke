package com.sonora.music.core

import com.sonora.music.core.catalog.CatalogRepository
import com.sonora.music.core.di.SonoraAppContainer
import com.sonora.music.core.library.LocalAudioImporter
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.RemoteTrackDto
import com.sonora.music.core.model.SaveExternalTrackRequestDto
import com.sonora.music.core.model.SyncHistoryDto
import com.sonora.music.core.model.SyncLikeDto
import com.sonora.music.core.model.SyncPlaybackStateDto
import com.sonora.music.core.model.SyncPlaylistDto
import com.sonora.music.core.model.SyncRequestDto
import com.sonora.music.core.model.SyncResponseDto
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
import com.sonora.music.core.network.CatalogApiClient
import com.sonora.music.core.network.CatalogApiException
import com.sonora.music.core.player.AudioPlayerController
import com.sonora.music.core.player.PlayerEngineEvent
import com.sonora.music.core.storage.DesktopLocalDatabase
import com.sonora.music.core.storage.SettingsStore
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogAndSyncIntegrationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun catalogApiClientEnforcesJwtAuthAndHandlesAllCatalogEndpointsAndErrors() = runBlocking {
        val searchHits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            val validToken = "sonora-jwt-phase4"

            fun requireJwt(ex: HttpExchange): Boolean {
                val auth = ex.requestHeaders.getFirst("Authorization")
                if (auth != "Bearer $validToken") {
                    ex.sendJson(401, """{"error":"UNAUTHORIZED","message":"Missing or invalid JWT"}""")
                    return false
                }
                return true
            }

            server.createContext("/api/catalog/providers") { ex ->
                if (!requireJwt(ex)) return@createContext
                ex.sendJson(
                    200,
                    """[
                        {"id":"audius","displayName":"Audius","enabled":true,"requiresCredentials":true,"supportsTrending":true,"supportsCollections":false},
                        {"id":"jamendo","displayName":"Jamendo","enabled":true,"requiresCredentials":true,"supportsTrending":true,"supportsCollections":false},
                        {"id":"internet_archive","displayName":"Internet Archive","enabled":true,"requiresCredentials":false,"supportsTrending":true,"supportsCollections":true}
                    ]""",
                )
            }

            server.createContext("/api/catalog/search") { ex ->
                if (!requireJwt(ex)) return@createContext
                searchHits.incrementAndGet()
                val query = ex.requestURI.rawQuery.orEmpty()
                if (query.contains("q=ratelimit")) {
                    ex.responseHeaders.add("Retry-After", "45")
                    ex.sendJson(429, """{"error":"RATE_LIMITED","message":"Provider rate limit exceeded"}""")
                    return@createContext
                }
                ex.sendJson(
                    200,
                    """{
                        "query":"ambient",
                        "limit":10,
                        "offset":0,
                        "providersQueried":["audius","jamendo"],
                        "tracks":[
                            {
                                "provider":"audius",
                                "externalId":"aud-100",
                                "title":"Ambient Horizon",
                                "artist":"Solaris",
                                "album":"Audius",
                                "durationMs":210000,
                                "format":"MP3",
                                "artworkUrl":"https://cdn.audius.co/img/100.jpg",
                                "pageUrl":"https://audius.co/solaris/ambient-horizon",
                                "license":{"name":"All Rights Reserved","attribution":"Solaris"}
                            }
                        ],
                        "errors":[
                            {"provider":"jamendo","code":"TIMEOUT","message":"Jamendo timed out"}
                        ]
                    }""",
                )
            }

            server.createContext("/api/catalog/trending") { ex ->
                if (!requireJwt(ex)) return@createContext
                ex.sendJson(
                    200,
                    """{
                        "genre":"Electronic",
                        "limit":5,
                        "offset":0,
                        "providersQueried":["audius"],
                        "tracks":[
                            {
                                "provider":"audius",
                                "externalId":"aud-trend-1",
                                "title":"Trending Beat",
                                "artist":"Pulse",
                                "durationMs":180000,
                                "format":"MP3"
                            }
                        ],
                        "errors":[]
                    }""",
                )
            }

            server.createContext("/api/catalog/collections/search") { ex ->
                if (!requireJwt(ex)) return@createContext
                ex.sendJson(
                    200,
                    """{
                        "query":"grateful",
                        "limit":5,
                        "offset":0,
                        "providersQueried":["internet_archive"],
                        "collections":[
                            {
                                "provider":"internet_archive",
                                "externalId":"gd77-05-08",
                                "title":"Live at Barton Hall",
                                "artist":"Grateful Dead",
                                "year":1977,
                                "tracks":[]
                            }
                        ],
                        "errors":[]
                    }""",
                )
            }

            server.createContext("/api/catalog/internet_archive/items/gd77-05-08") { ex ->
                if (!requireJwt(ex)) return@createContext
                ex.sendJson(
                    200,
                    """{
                        "provider":"internet_archive",
                        "externalId":"gd77-05-08",
                        "title":"Live at Barton Hall",
                        "artist":"Grateful Dead",
                        "year":1977,
                        "tracks":[
                            {
                                "provider":"internet_archive",
                                "externalId":"gd77-05-08::dHJhY2sxLm1wMw",
                                "title":"Minglewood Blues",
                                "artist":"Grateful Dead",
                                "durationMs":310000,
                                "format":"MP3"
                            }
                        ]
                    }""",
                )
            }

            server.createContext("/api/catalog/audius/tracks/aud-100/stream-url") { ex ->
                if (!requireJwt(ex)) return@createContext
                ex.sendJson(
                    200,
                    """{
                        "provider":"audius",
                        "externalId":"aud-100",
                        "streamUrl":"https://creatornode.audius.co/tracks/stream/aud-100",
                        "format":"MP3",
                        "mimeType":"audio/mpeg",
                        "bitrateKbps":320,
                        "directCdn":true,
                        "requiredHeaders":{"Accept":"audio/mpeg","Authorization":"Bearer MUST-DROP"}
                    }""",
                )
            }

            server.createContext("/api/catalog/audius/tracks/aud-100") { ex ->
                if (!requireJwt(ex)) return@createContext
                ex.sendJson(
                    200,
                    """{
                        "provider":"audius",
                        "externalId":"aud-100",
                        "title":"Ambient Horizon",
                        "artist":"Solaris",
                        "album":"Audius",
                        "durationMs":210000,
                        "format":"MP3",
                        "artworkUrl":"https://cdn.audius.co/img/100.jpg"
                    }""",
                )
            }

            server.createContext("/api/catalog/tracks/save") { ex ->
                if (!requireJwt(ex)) return@createContext
                val body = ex.requestBody.readBytes().toString(StandardCharsets.UTF_8)
                val req = json.decodeFromString<SaveExternalTrackRequestDto>(body)
                val canonicalId = deterministicExternalId("user-1", req.provider, req.externalId)
                ex.sendJson(
                    201,
                    json.encodeToString(
                        RemoteTrackDto(
                            id = canonicalId,
                            title = "Ambient Horizon",
                            artist = "Solaris",
                            album = "Audius",
                            albumArtist = "Solaris",
                            durationMs = 210_000L,
                            format = "MP3",
                            bitrateKbps = 320,
                            sourceType = "EXTERNAL",
                            provider = req.provider,
                            externalId = req.externalId,
                            externalArtworkUrl = "https://cdn.audius.co/img/100.jpg",
                            externalPageUrl = "https://audius.co/solaris/ambient-horizon",
                            licenseInfo = "All Rights Reserved | Solaris",
                            addedAt = 1710000000000L,
                        ),
                    ),
                )
            }

            server.start()

            val apiClient = CatalogApiClient()

            // 1. Missing/wrong JWT fails with 401
            val unauth = apiClient.getProviders(baseUrl, "wrong-token")
            assertTrue(unauth.isFailure)
            val authEx = unauth.exceptionOrNull() as? CatalogApiException
            assertNotNull(authEx)
            assertEquals(401, authEx.statusCode)

            // 2. Rate limit parses Retry-After header
            val rateLimited = apiClient.searchTracks(baseUrl, validToken, "ratelimit")
            assertTrue(rateLimited.isFailure)
            val rlEx = rateLimited.exceptionOrNull() as? CatalogApiException
            assertNotNull(rlEx)
            assertEquals(429, rlEx.statusCode)
            assertEquals(45L, rlEx.retryAfterSeconds)

            // 3. Full CatalogRepository flow with real SQLite + combined search + caching + saving
            val dbFile = File.createTempFile("sonora_catalog_repo_", ".db").apply { delete() }
            val db = DesktopLocalDatabase(dbFile)
            try {
                val settings = MutableSettingsStore(
                    UserSession(
                        serverUrl = baseUrl,
                        accessToken = validToken,
                        userId = "user-1",
                        username = "tester",
                        deviceId = "desktop-test",
                    ),
                )
                val container = SonoraAppContainer(
                    database = db,
                    settingsStore = settings,
                    playerController = NoOpAudioPlayerController(),
                    localImporter = NoOpImporter(),
                )
                container.libraryRepository.upsertImportedTracks(
                    listOf(
                        Track(
                            id = "local-ambient-1",
                            title = "Ambient Forest",
                            artist = "Local Artist",
                            album = "Nature",
                            sourceType = AudioSourceType.LOCAL,
                            localUri = "C:\\Music\\forest.flac",
                            format = AudioFormat.FLAC,
                            addedAt = 100L,
                        ),
                    ),
                )

                val providers = container.catalogRepository.getProviders().getOrThrow()
                assertEquals(3, providers.size)
                assertTrue(providers.all { it.enabled })

                // Combined search returns both local + online + preserves partial provider error
                val combined = container.catalogRepository.searchCombined("ambient", providers = listOf("audius", "jamendo"), limit = 10)
                assertEquals(1, combined.local.tracks.size)
                assertEquals(1, combined.onlineTracks.size)
                assertEquals(2, combined.allTracks.size)
                assertEquals("jamendo", combined.providerErrors.single().provider)
                assertEquals("TIMEOUT", combined.providerErrors.single().code)
                val hitsAfterFirst = searchHits.get()

                // Repeat identical search hits repository TTL cache
                val cachedCombined = container.catalogRepository.searchCombined("ambient", providers = listOf("audius", "jamendo"), limit = 10)
                assertEquals(1, cachedCombined.onlineTracks.size)
                assertEquals(hitsAfterFirst, searchHits.get(), "Identical search should use TTL cache")

                // Trending, collections, collection items, track details
                val trending = container.catalogRepository.getTrendingTracks(providers = listOf("audius"), genre = "Electronic", limit = 5).getOrThrow()
                assertEquals("Trending Beat", trending.tracks.single().title)
                val cols = container.catalogRepository.searchCollections("grateful", providers = listOf("internet_archive"), limit = 5).getOrThrow()
                assertEquals("gd77-05-08", cols.collections.single().externalId)
                val colItems = container.catalogRepository.getCollectionItems("internet_archive", "gd77-05-08").getOrThrow()
                assertEquals("Minglewood Blues", colItems.tracks.single().title)
                val details = container.catalogRepository.getTrackDetails("audius", "aud-100").getOrThrow()
                assertEquals("Ambient Horizon", details.title)

                // Save external track -> canonical deterministic UUID persisted to SQLite & libraryRepository
                val saved = container.catalogRepository.saveExternalTrack("audius", "aud-100").getOrThrow()
                val expectedUuid = deterministicExternalId("user-1", "audius", "aud-100")
                assertEquals(expectedUuid, saved.id)
                assertEquals(expectedUuid, saved.remoteId)
                assertEquals(AudioSourceType.AUDIUS, saved.sourceType)
                assertNull(saved.streamUrl)
                assertNull(saved.localUri)
                assertNotNull(db.getTrackByProviderAndExternalId("audius", "aud-100"))

                // Resolve playable stream sanitizes disallowed headers
                val stream = container.catalogRepository.resolvePlayableStream(saved).getOrThrow()
                assertEquals("https://creatornode.audius.co/tracks/stream/aud-100", stream.streamUrl)
                assertEquals("audio/mpeg", stream.requiredHeaders["Accept"])
                assertNull(stream.requiredHeaders["Authorization"])

                // Re-searching while authenticated deduplicates the newly saved external track across local + online
                val dedupedCombined = container.catalogRepository.searchCombined("ambient", providers = listOf("audius", "jamendo"), limit = 10)
                assertEquals(2, dedupedCombined.local.tracks.size)
                assertEquals(1, dedupedCombined.onlineTracks.size)
                assertEquals(expectedUuid, dedupedCombined.onlineTracks.single().id)
                assertEquals(2, dedupedCombined.allTracks.size, "Saved external track must not appear twice in combined search")

                // Unauthenticated combined search still returns local library results (both local FLAC and saved external track) gracefully
                settings.clearAuthTokens()
                val offlineCombined = container.catalogRepository.searchCombined("ambient")
                assertEquals(2, offlineCombined.local.tracks.size)
                assertTrue(offlineCombined.onlineTracks.isEmpty())
                assertEquals("UNAUTHENTICATED", offlineCombined.providerErrors.single().code)
            } finally {
                db.close()
                dbFile.delete()
                File(dbFile.absolutePath + "-wal").delete()
                File(dbFile.absolutePath + "-shm").delete()
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun crossDeviceSyncKeepsExternalTracksLikesPlaylistsHistoryAndRestartsIdentical() = runBlocking {
        // Stateful mock Sonora backend mirroring Phase Three deterministic IDs and sync behavior
        val ownerId = "user-sync-1"
        val validToken = "sync-jwt-token"
        val serverTracks = ConcurrentHashMap<String, RemoteTrackDto>()
        val serverPlaylists = ConcurrentHashMap<String, SyncPlaylistDto>()
        val serverLikes = ConcurrentHashMap<String, SyncLikeDto>()
        val serverHistory = mutableListOf<SyncHistoryDto>()
        var serverPlaybackState: SyncPlaybackStateDto? = null

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}"

            server.createContext("/api/catalog/tracks/save") { ex ->
                if (ex.requestHeaders.getFirst("Authorization") != "Bearer $validToken") {
                    ex.sendJson(401, """{"error":"UNAUTHORIZED","message":"Unauthorized"}""")
                    return@createContext
                }
                val req = json.decodeFromString<SaveExternalTrackRequestDto>(
                    ex.requestBody.readBytes().toString(StandardCharsets.UTF_8),
                )
                val canonicalId = deterministicExternalId(ownerId, req.provider, req.externalId)
                val existed = serverTracks.containsKey(canonicalId)
                val dto = serverTracks.computeIfAbsent(canonicalId) {
                    RemoteTrackDto(
                        id = canonicalId,
                        title = if (req.provider == "audius") "Audius Track" else "Jamendo CC Track",
                        artist = if (req.provider == "audius") "Audius Artist" else "Jamendo Artist",
                        album = req.provider.replaceFirstChar { it.uppercase() },
                        albumArtist = if (req.provider == "audius") "Audius Artist" else "Jamendo Artist",
                        durationMs = 225_000L,
                        format = "MP3",
                        bitrateKbps = 320,
                        sourceType = "EXTERNAL",
                        provider = req.provider,
                        externalId = req.externalId,
                        externalArtworkUrl = "https://cdn.${req.provider}.example/art/${req.externalId}.jpg",
                        externalPageUrl = "https://${req.provider}.example/track/${req.externalId}",
                        licenseInfo = if (req.provider == "jamendo") "CC BY 4.0" else "All Rights Reserved",
                        addedAt = 1715000000000L,
                    )
                }
                ex.sendJson(if (existed) 200 else 201, json.encodeToString(dto))
            }

            server.createContext("/api/sync") { ex ->
                if (ex.requestHeaders.getFirst("Authorization") != "Bearer $validToken") {
                    ex.sendJson(401, """{"error":"UNAUTHORIZED","message":"Unauthorized"}""")
                    return@createContext
                }
                val req = json.decodeFromString<SyncRequestDto>(
                    ex.requestBody.readBytes().toString(StandardCharsets.UTF_8),
                )
                for (pl in req.playlists) {
                    val cur = serverPlaylists[pl.id]
                    if (cur == null || pl.updatedAt > cur.updatedAt) serverPlaylists[pl.id] = pl
                }
                for (lk in req.likes) {
                    val cur = serverLikes[lk.trackId]
                    if (cur == null || lk.updatedAt > cur.updatedAt) serverLikes[lk.trackId] = lk
                }
                synchronized(serverHistory) {
                    for (h in req.history) {
                        if (serverHistory.none { it.id == h.id }) serverHistory.add(h)
                    }
                }
                val incomingState = req.playbackState
                if (incomingState != null && (serverPlaybackState == null || incomingState.updatedAt > serverPlaybackState!!.updatedAt)) {
                    serverPlaybackState = incomingState
                }

                val resp = SyncResponseDto(
                    serverTime = System.currentTimeMillis(),
                    tracks = serverTracks.values.toList(),
                    playlists = serverPlaylists.values.toList(),
                    likes = serverLikes.values.toList(),
                    history = synchronized(serverHistory) { serverHistory.toList() },
                    playbackState = serverPlaybackState,
                )
                ex.sendJson(200, json.encodeToString(resp))
            }

            server.start()

            val deviceADbFile = File.createTempFile("sonora_device_android_", ".db").apply { delete() }
            val deviceBDbFile = File.createTempFile("sonora_device_windows_", ".db").apply { delete() }
            try {
                // Device A (Samsung Android simulation): save Audius & Jamendo tracks, like, create playlist, record play, sync
                val dbA = DesktopLocalDatabase(deviceADbFile)
                val expectedAudiusId = deterministicExternalId(ownerId, "audius", "trk-a1")
                val expectedJamendoId = deterministicExternalId(ownerId, "jamendo", "trk-j2")
                val playlistId: String
                try {
                    val settingsA = MutableSettingsStore(
                        UserSession(serverUrl = baseUrl, accessToken = validToken, userId = ownerId, deviceId = "samsung-android", autoSyncEnabled = false),
                    )
                    val containerA = SonoraAppContainer(dbA, settingsA, NoOpAudioPlayerController(), NoOpImporter())

                    val audiusSaved = containerA.catalogRepository.saveExternalTrack("audius", "trk-a1").getOrThrow()
                    val jamendoSaved = containerA.catalogRepository.saveExternalTrack("jamendo", "trk-j2").getOrThrow()
                    assertEquals(expectedAudiusId, audiusSaved.id)
                    assertEquals(expectedJamendoId, jamendoSaved.id)

                    containerA.libraryRepository.toggleLike(audiusSaved.id)
                    val pl = containerA.libraryRepository.createPlaylist(
                        name = "Cross-Device Mix",
                        description = "Online favorites",
                        initialTrackIds = listOf(audiusSaved.id, jamendoSaved.id),
                    )
                    playlistId = pl.id
                    containerA.libraryRepository.recordPlay(audiusSaved.id)

                    val syncResultA = containerA.syncEngine.syncNow()
                    assertTrue(syncResultA.isSuccess, "Device A sync failed: ${syncResultA.exceptionOrNull()}")
                } finally {
                    dbA.close()
                }

                // Device B (Windows PC simulation): independently saves same Audius track before sync, then syncs -> zero duplicates, full sync!
                val dbB = DesktopLocalDatabase(deviceBDbFile)
                try {
                    val settingsB = MutableSettingsStore(
                        UserSession(serverUrl = baseUrl, accessToken = validToken, userId = ownerId, deviceId = "windows-pc", autoSyncEnabled = false),
                    )
                    val containerB = SonoraAppContainer(dbB, settingsB, NoOpAudioPlayerController(), NoOpImporter())

                    val independentSave = containerB.catalogRepository.saveExternalTrack("audius", "trk-a1").getOrThrow()
                    assertEquals(expectedAudiusId, independentSave.id, "Android and Windows must resolve identical external track IDs")

                    val syncResultB = containerB.syncEngine.syncNow()
                    assertTrue(syncResultB.isSuccess, "Device B sync failed: ${syncResultB.exceptionOrNull()}")

                    // Verify converged library on Device B
                    assertEquals(2, containerB.libraryRepository.tracks.value.size)
                    val syncedAudius = containerB.libraryRepository.tracks.value.first { it.id == expectedAudiusId }
                    val syncedJamendo = containerB.libraryRepository.tracks.value.first { it.id == expectedJamendoId }

                    assertEquals(AudioSourceType.AUDIUS, syncedAudius.sourceType)
                    assertEquals(AudioSourceType.JAMENDO, syncedJamendo.sourceType)
                    assertTrue(syncedAudius.isLiked, "Liked external track must sync to Device B")
                    assertFalse(syncedJamendo.isLiked)
                    assertNull(syncedAudius.streamUrl, "Sync must NEVER assign /api/stream/{id} to external tracks")
                    assertNull(syncedAudius.localUri)
                    assertEquals("https://cdn.audius.example/art/trk-a1.jpg", syncedAudius.coverArtPath)
                    assertEquals("CC BY 4.0", syncedJamendo.licenseInfo)

                    val syncedPlaylist = containerB.libraryRepository.playlists.value.first { it.id == playlistId }
                    assertEquals("Cross-Device Mix", syncedPlaylist.name)
                    assertEquals(listOf(expectedAudiusId, expectedJamendoId), syncedPlaylist.trackIds)

                    assertEquals(expectedAudiusId, containerB.libraryRepository.recentlyPlayed.value.firstOrNull()?.id)
                } finally {
                    dbB.close()
                }

                // Reopen Device B database (app restart) -> verify all external metadata, likes, playlists, history survive!
                val reopenedB = DesktopLocalDatabase(deviceBDbFile)
                try {
                    val settingsB2 = MutableSettingsStore(
                        UserSession(serverUrl = baseUrl, accessToken = validToken, userId = ownerId, deviceId = "windows-pc"),
                    )
                    val restartedContainer = SonoraAppContainer(reopenedB, settingsB2, NoOpAudioPlayerController(), NoOpImporter())
                    assertEquals(2, restartedContainer.libraryRepository.tracks.value.size)
                    assertTrue(restartedContainer.libraryRepository.tracks.value.first { it.id == expectedAudiusId }.isLiked)
                    assertEquals(
                        listOf(expectedAudiusId, expectedJamendoId),
                        restartedContainer.libraryRepository.playlists.value.first { it.id == playlistId }.trackIds,
                    )
                    assertEquals(expectedAudiusId, restartedContainer.libraryRepository.recentlyPlayed.value.firstOrNull()?.id)
                } finally {
                    reopenedB.close()
                }
            } finally {
                listOf(deviceADbFile, deviceBDbFile).forEach { f ->
                    f.delete()
                    File(f.absolutePath + "-wal").delete()
                    File(f.absolutePath + "-shm").delete()
                }
            }
        } finally {
            server.stop(0)
        }
    }

    private fun deterministicExternalId(ownerId: String, provider: String, externalId: String): String =
        UUID.nameUUIDFromBytes("sonora:ext:$ownerId:$provider:$externalId".toByteArray(StandardCharsets.UTF_8)).toString()

    private fun HttpExchange.sendJson(status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }
}

private class MutableSettingsStore(
    private var session: UserSession,
) : SettingsStore {
    override fun loadSession(): UserSession = session
    override fun saveSession(session: UserSession) {
        this.session = session
    }
    override fun clearAuthTokens() {
        session = session.copy(accessToken = null)
    }
}

private class NoOpAudioPlayerController : AudioPlayerController {
    private val _events = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 16)
    override val events: Flow<PlayerEngineEvent> = _events
    override fun updateAuthContext(serverUrl: String, accessToken: String?) = Unit
    override fun loadTrack(
        track: Track,
        startPositionMs: Long,
        autoPlay: Boolean,
        coverArtBytes: ByteArray?,
        resolvedStreamUrl: String?,
        requestHeaders: Map<String, String>,
    ) = Unit
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun setVolume(volume: Float) = Unit
    override fun stop() = Unit
    override fun release() = Unit
}

private class NoOpImporter : LocalAudioImporter {
    override suspend fun scanDefaultMusicFolders(): List<Track> = emptyList()
    override suspend fun importFromPathOrUri(uriOrPath: String): List<Track> = emptyList()
}
