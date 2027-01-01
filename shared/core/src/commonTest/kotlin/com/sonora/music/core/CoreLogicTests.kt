package com.sonora.music.core

import com.sonora.music.core.library.LibraryRepository
import com.sonora.music.core.library.SearchEngine
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.CatalogCollectionsResponseDto
import com.sonora.music.core.model.CatalogSearchResponseDto
import com.sonora.music.core.model.CatalogTrendingResponseDto
import com.sonora.music.core.model.LikedTrackRecord
import com.sonora.music.core.model.PersistedPlaybackState
import com.sonora.music.core.model.PlaybackHistoryItem
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.RemoteTrackDto
import com.sonora.music.core.model.RepeatMode
import com.sonora.music.core.model.ResolvedStream
import com.sonora.music.core.model.ResolvedStreamDto
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
import com.sonora.music.core.network.BackendOriginMatcher
import com.sonora.music.core.player.AudioPlayerController
import com.sonora.music.core.player.PlaybackCoordinator
import com.sonora.music.core.player.PlayerEngineEvent
import com.sonora.music.core.player.PreviousResult
import com.sonora.music.core.player.QueueManager
import com.sonora.music.core.storage.LocalDatabase
import com.sonora.music.core.storage.SettingsStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreLogicTests {

    private fun sampleTracks(): List<Track> = listOf(
        Track(id = "t1", title = "Midnight Echo", artist = "Aurelia", album = "Nocturne", durationMs = 210_000, format = AudioFormat.FLAC, addedAt = 100),
        Track(id = "t2", title = "Neon Horizon", artist = "Kaelen", album = "Skyline", durationMs = 195_000, format = AudioFormat.MP3, addedAt = 200),
        Track(id = "t3", title = "Velvet Rain", artist = "Aurelia", album = "Nocturne", durationMs = 240_000, format = AudioFormat.FLAC, addedAt = 300),
        Track(id = "t4", title = "Solar Drift", artist = "Lumen", album = "Orbits", durationMs = 180_000, format = AudioFormat.WAV, addedAt = 400),
    )

    @Test
    fun queueManagerShuffleRepeatAndReorderWork() {
        val tracks = sampleTracks()
        val qm = QueueManager(random = Random(42))
        qm.setQueue(tracks, startIndex = 1)
        assertEquals("t2", qm.currentTrack?.id)

        // Shuffle keeps current track anchored at index 0
        qm.toggleShuffle()
        assertTrue(qm.shuffleEnabled)
        assertEquals(0, qm.currentIndex)
        assertEquals("t2", qm.currentTrack?.id)
        assertEquals(4, qm.queue.size)

        // Unshuffle restores original order anchored on current track
        qm.toggleShuffle()
        assertFalse(qm.shuffleEnabled)
        assertEquals(listOf("t1", "t2", "t3", "t4"), qm.queue.map { it.id })
        assertEquals(1, qm.currentIndex)

        // Repeat ONE repeats current track on autocomplete
        qm.setRepeatMode(RepeatMode.ONE)
        assertEquals("t2", qm.next(fromAutoComplete = true)?.id)

        // Previous restarts if > 3000ms, otherwise moves back
        assertTrue(qm.previous(currentPositionMs = 5_000) is PreviousResult.RestartCurrent)
        val prev = qm.previous(currentPositionMs = 1_000)
        assertTrue(prev is PreviousResult.TrackChanged && prev.track.id == "t1")

        // Move item and remove
        assertTrue(qm.moveItem(3, 1))
        assertEquals("t4", qm.queue[1].id)
        assertTrue(qm.removeAt(1))
        assertEquals(3, qm.queue.size)
    }

    @Test
    fun searchEngineScoresExactMatchesHighest() {
        val db = InMemoryDatabase()
        val repo = LibraryRepository(db)
        repo.upsertImportedTracks(sampleTracks())
        repo.createPlaylist("Late Night Nocturne", "Chill vibes", listOf("t1", "t3"))

        val results = SearchEngine.search(
            query = "Nocturne",
            tracks = repo.tracks.value,
            albums = repo.albums.value,
            artists = repo.artists.value,
            playlists = repo.playlists.value,
        )
        assertEquals(2, results.tracks.size)
        assertEquals(1, results.albums.size)
        assertEquals(1, results.playlists.size)

        val exactTitle = SearchEngine.search(
            query = "Midnight Echo",
            tracks = repo.tracks.value,
            albums = repo.albums.value,
            artists = repo.artists.value,
            playlists = repo.playlists.value,
        )
        assertEquals("t1", exactTitle.tracks.first().id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun playbackCoordinatorPersistsAndRestoresPositionAndQueue() = runTest {
        val db = InMemoryDatabase()
        val settings = InMemorySettingsStore()
        val repo = LibraryRepository(db)
        repo.upsertImportedTracks(sampleTracks())

        val fakePlayer = FakeAudioPlayerController()
        val testScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val coordinator = PlaybackCoordinator(
            playerController = fakePlayer,
            database = db,
            settingsStore = settings,
            libraryRepository = repo,
            coverArtLoader = { null },
            scope = testScope,
        )

        coordinator.playTracks(repo.tracks.value, startIndex = 0)
        coordinator.seekTo(42_500L)
        coordinator.toggleShuffle()
        coordinator.cycleRepeatMode()
        coordinator.setVolume(0.65f)
        coordinator.pause()

        val persisted = db.getPlaybackState()
        assertNotNull(persisted)
        assertEquals(42_500L, persisted.positionMs)
        assertTrue(persisted.shuffleEnabled)
        assertEquals(RepeatMode.ALL, persisted.repeatMode)
        assertEquals(0.65f, persisted.volume)

        // Create a fresh coordinator to verify restore after app restart
        val secondPlayer = FakeAudioPlayerController()
        val restored = PlaybackCoordinator(
            playerController = secondPlayer,
            database = db,
            settingsStore = settings,
            libraryRepository = repo,
            coverArtLoader = { null },
            scope = testScope,
        )
        assertEquals(42_500L, restored.snapshot.value.positionMs)
        assertEquals(persisted.currentTrackId, restored.snapshot.value.currentTrack?.id)
        assertTrue(restored.snapshot.value.shuffleEnabled)
        assertEquals(RepeatMode.ALL, restored.snapshot.value.repeatMode)
        assertFalse(restored.snapshot.value.isPlaying)
        assertEquals(42_500L, secondPlayer.lastLoadedPositionMs)
    }

    @Test
    fun libraryRepositoryManagesLikesPlaylistsAndRecentlyPlayed() {
        val db = InMemoryDatabase()
        val repo = LibraryRepository(db)
        repo.upsertImportedTracks(sampleTracks())

        assertTrue(repo.toggleLike("t1"))
        assertTrue(repo.tracks.value.first { it.id == "t1" }.isLiked)
        assertFalse(repo.toggleLike("t1"))
        assertFalse(repo.tracks.value.first { it.id == "t1" }.isLiked)

        val playlist = repo.createPlaylist("Focus", "Deep work", listOf("t1"))
        repo.addTrackToPlaylist(playlist.id, "t2")
        assertEquals(listOf("t1", "t2"), repo.playlists.value.first().trackIds)
        repo.reorderPlaylistTrack(playlist.id, 1, 0)
        assertEquals(listOf("t2", "t1"), repo.playlists.value.first().trackIds)
        repo.removeTrackFromPlaylist(playlist.id, "t2")
        assertEquals(listOf("t1"), repo.playlists.value.first().trackIds)

        repo.recordPlay("t3")
        assertEquals("t3", repo.recentlyPlayed.value.first().id)

        repo.deletePlaylist(playlist.id)
        assertTrue(repo.playlists.value.isEmpty())
        assertNotNull(db.getAllPlaylistsIncludingDeleted().first().deletedAt)
        assertNull(repo.playlists.value.firstOrNull())
    }

    @Test
    fun backendOriginMatcherScopesJwtStrictlyToOwnBackend() {
        val jwt = "eyJhbGciOiJIUzI1NiJ9.test.sig"
        val lanBackend = "http://10.237.54.104:8080"

        // Same origin -> allowed
        assertTrue(BackendOriginMatcher.isSameBackendOrigin("http://10.237.54.104:8080/api/stream/abc", lanBackend))
        assertEquals(jwt, BackendOriginMatcher.resolveBackendAuthToken("http://10.237.54.104:8080/api/tracks/abc/cover", lanBackend, jwt))

        // Implicit default ports & case-insensitive hosts -> allowed
        assertTrue(BackendOriginMatcher.isSameBackendOrigin("https://MUSIC.MYHOME.NET:443/api/stream/1", "https://music.myhome.net"))
        assertTrue(BackendOriginMatcher.isSameBackendOrigin("http://my-nas.local/api/stream/1", "http://my-nas.local:80/"))

        // External providers & CDNs -> MUST NOT receive Sonora JWT
        val externalUrls = listOf(
            "https://api.audius.co/v1/tracks/123/stream",
            "https://creatornode.audius.co/content/abc",
            "https://mp3d.jamendo.com/download/track/123/mp32/",
            "https://archive.org/download/gd77-05-08/track01.mp3",
            "https://ia800100.us.archive.org/12/items/test/cover.jpg",
            "http://10.237.54.104:9090/api/stream/abc", // different port
            "https://10.237.54.104:8080/api/stream/abc", // different scheme
            "http://10.237.54.104.evil.com:8080/api/stream/abc", // host prefix spoof
            "http://evil.com:8080/http://10.237.54.104:8080", // path spoof
            "content://media/external/audio/media/42",
            "file:///C:/Music/song.flac",
            "/api/stream/abc",
        )
        for (url in externalUrls) {
            assertFalse(BackendOriginMatcher.isSameBackendOrigin(url, lanBackend), "Expected false for $url")
            assertNull(BackendOriginMatcher.resolveBackendAuthToken(url, lanBackend, jwt), "JWT must not leak to $url")
        }
    }

    @Test
    fun catalogAndTrackDtosSerializeAndPreserveBackwardCompatibility() {
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        // 1. Legacy V1 RemoteTrackDto JSON (no external fields) still deserializes cleanly
        val legacyTrackJson = """
            {
              "id": "local-1",
              "title": "Legacy Song",
              "artist": "Old Artist",
              "album": "Old Album",
              "durationMs": 180000,
              "format": "FLAC",
              "hasCoverArt": true,
              "addedAt": 1700000000000
            }
        """.trimIndent()
        val legacy = json.decodeFromString<RemoteTrackDto>(legacyTrackJson)
        assertEquals("LOCAL", legacy.sourceType)
        assertNull(legacy.provider)
        assertNull(legacy.externalId)

        // 2. Phase Three external TrackDto JSON deserializes all external metadata fields
        val externalTrackJson = """
            {
              "id": "11111111-2222-3333-4444-555555555555",
              "title": "Synthwave Dreams",
              "artist": "Audius Creator",
              "album": "Audius",
              "albumArtist": "Audius Creator",
              "genre": "Electronic",
              "durationMs": 215000,
              "format": "MP3",
              "bitrateKbps": 320,
              "hasCoverArt": false,
              "addedAt": 1710000000000,
              "sourceType": "EXTERNAL",
              "provider": "audius",
              "externalId": "trk-987",
              "externalArtworkUrl": "https://creatornode.audius.co/img/cover.jpg",
              "externalPageUrl": "https://audius.co/creator/synthwave-dreams",
              "licenseInfo": "All Rights Reserved | Audius Creator"
            }
        """.trimIndent()
        val external = json.decodeFromString<RemoteTrackDto>(externalTrackJson)
        assertEquals("EXTERNAL", external.sourceType)
        assertEquals("audius", external.provider)
        assertEquals("trk-987", external.externalId)
        assertEquals("https://creatornode.audius.co/img/cover.jpg", external.externalArtworkUrl)
        assertEquals("https://audius.co/creator/synthwave-dreams", external.externalPageUrl)
        assertEquals("All Rights Reserved | Audius Creator", external.licenseInfo)

        // 3. Catalog search response with partial provider failure
        val searchJson = """
            {
              "query": "ambient",
              "limit": 20,
              "offset": 0,
              "providersQueried": ["audius", "jamendo"],
              "tracks": [
                {
                  "provider": "jamendo",
                  "externalId": "12345",
                  "title": "Floating Clouds",
                  "artist": "Calm Waves",
                  "album": "Drift",
                  "durationMs": 240000,
                  "format": "MP3",
                  "artworkUrl": "https://usercontent.jamendo.com/img.jpg",
                  "pageUrl": "https://www.jamendo.com/track/12345",
                  "license": {
                    "name": "Creative Commons BY-NC-SA",
                    "url": "https://creativecommons.org/licenses/by-nc-sa/3.0/",
                    "attribution": "Calm Waves",
                    "downloadAllowed": true,
                    "commercialUseAllowed": false
                  }
                }
              ],
              "errors": [
                {
                  "provider": "audius",
                  "code": "RATE_LIMITED",
                  "message": "Too many requests",
                  "retryAfterSeconds": 30
                }
              ]
            }
        """.trimIndent()
        val searchResp = json.decodeFromString<CatalogSearchResponseDto>(searchJson)
        assertEquals(1, searchResp.tracks.size)
        assertEquals("jamendo", searchResp.tracks.first().provider)
        assertTrue(searchResp.tracks.first().license.downloadAllowed)
        assertEquals(false, searchResp.tracks.first().license.commercialUseAllowed)
        assertEquals(1, searchResp.errors.size)
        assertEquals(30L, searchResp.errors.first().retryAfterSeconds)

        // 4. Trending, Collections, and ResolvedStream DTOs
        val trendingResp = json.decodeFromString<CatalogTrendingResponseDto>(
            """{"genre":"Electronic","limit":10,"offset":0,"providersQueried":["audius"],"tracks":[],"errors":[]}""",
        )
        assertEquals("Electronic", trendingResp.genre)

        val collectionsResp = json.decodeFromString<CatalogCollectionsResponseDto>(
            """{"query":"live","limit":5,"offset":0,"providersQueried":["internet_archive"],"collections":[{"provider":"internet_archive","externalId":"gd77-05-08","title":"Barton Hall","artist":"Grateful Dead","tracks":[]}],"errors":[]}""",
        )
        assertEquals("gd77-05-08", collectionsResp.collections.first().externalId)

        val streamDto = json.decodeFromString<ResolvedStreamDto>(
            """{"provider":"audius","externalId":"trk-987","streamUrl":"https://cdn.audius.co/stream/trk-987","format":"MP3","mimeType":"audio/mpeg","bitrateKbps":320,"directCdn":true,"expiresAtEpochMs":1800000000000,"requiredHeaders":{"Accept":"audio/mpeg"}}""",
        )
        assertEquals("https://cdn.audius.co/stream/trk-987", streamDto.streamUrl)
        assertEquals("audio/mpeg", streamDto.requiredHeaders["Accept"])

        // 5. Legacy REMOTE enum value still deserializes and normalizes to PERSONAL_SERVER
        @Suppress("DEPRECATION")
        val legacySource = json.decodeFromString<AudioSourceType>("\"REMOTE\"")
        assertTrue(legacySource.isPersonalServer)
        assertEquals(AudioSourceType.PERSONAL_SERVER, legacySource.normalized())
        assertEquals(AudioSourceType.AUDIUS, AudioSourceType.fromStoredValue("EXTERNAL", "audius"))
        assertEquals(AudioSourceType.JAMENDO, AudioSourceType.fromStoredValue("JAMENDO", null))
        assertEquals(AudioSourceType.INTERNET_ARCHIVE, AudioSourceType.fromStoredValue("EXTERNAL", "internet_archive"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun playbackCoordinatorResolvesExternalStreamFreshAndNeverUsesLocalPath() = runTest {
        val db = InMemoryDatabase()
        val settings = InMemorySettingsStore()
        val repo = LibraryRepository(db)

        val externalTrack = Track(
            id = "canonical-audius-uuid",
            remoteId = "canonical-audius-uuid",
            title = "Neon Skyline",
            artist = "Nova",
            album = "Audius",
            durationMs = 200_000L,
            format = AudioFormat.MP3,
            sourceType = AudioSourceType.AUDIUS,
            localUri = "/should/never/be/used.mp3",
            streamUrl = "https://stale.cdn.invalid/old.mp3",
            provider = "audius",
            externalId = "audius-trk-42",
            externalArtworkUrl = "https://cdn.audius.co/art/42.jpg",
        )
        db.upsertTrack(externalTrack)
        repo.refreshFromDatabase()

        var resolveCount = 0
        val fakePlayer = FakeAudioPlayerController()
        val testScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val coordinator = PlaybackCoordinator(
            playerController = fakePlayer,
            database = db,
            settingsStore = settings,
            libraryRepository = repo,
            coverArtLoader = { null },
            streamUrlResolver = { track ->
                resolveCount++
                Result.success(
                    ResolvedStream(
                        provider = track.effectiveProviderId!!,
                        externalId = track.externalId!!,
                        streamUrl = "https://fresh-cdn.audius.co/content/audius-trk-42?token=fresh-$resolveCount",
                        format = AudioFormat.MP3,
                        requiredHeaders = mapOf(
                            "Accept" to "audio/mpeg",
                            "Authorization" to "Bearer MUST-BE-STRIPPED",
                        ),
                    ),
                )
            },
            scope = testScope,
        )

        coordinator.playSingleTrack(externalTrack)
        assertEquals(1, resolveCount)
        assertEquals("https://fresh-cdn.audius.co/content/audius-trk-42?token=fresh-1", fakePlayer.lastResolvedStreamUrl)
        assertNull(fakePlayer.lastLoadedTrack?.localUri, "External track must never enter local-file path")
        assertNull(fakePlayer.lastLoadedTrack?.streamUrl, "Expiring CDN URL must not be stored on Track")
        assertEquals("audio/mpeg", fakePlayer.lastRequestHeaders["Accept"])
        assertNull(fakePlayer.lastRequestHeaders["Authorization"], "Authorization header must be stripped from external headers")
        assertEquals("canonical-audius-uuid", repo.recentlyPlayed.value.firstOrNull()?.id)

        // Persist position, simulate app restart -> external URL must NOT be resolved eagerly at startup
        coordinator.seekTo(33_000L)
        coordinator.pause()
        val secondPlayer = FakeAudioPlayerController()
        val restored = PlaybackCoordinator(
            playerController = secondPlayer,
            database = db,
            settingsStore = settings,
            libraryRepository = repo,
            coverArtLoader = { null },
            streamUrlResolver = { track ->
                resolveCount++
                Result.success(
                    ResolvedStream(
                        provider = track.effectiveProviderId!!,
                        externalId = track.externalId!!,
                        streamUrl = "https://fresh-cdn.audius.co/content/audius-trk-42?token=fresh-$resolveCount",
                        format = AudioFormat.MP3,
                    ),
                )
            },
            scope = testScope,
        )
        assertEquals(1, resolveCount, "Startup restore must defer external stream resolution until Play")
        assertNull(secondPlayer.lastResolvedStreamUrl)
        assertEquals(33_000L, restored.snapshot.value.positionMs)

        // Pressing Play resolves a fresh stream URL and resumes from saved position
        restored.togglePlayPause()
        assertEquals(2, resolveCount)
        assertEquals("https://fresh-cdn.audius.co/content/audius-trk-42?token=fresh-2", secondPlayer.lastResolvedStreamUrl)
        assertEquals(33_000L, secondPlayer.lastLoadedPositionMs)
    }
}

private class InMemoryDatabase : LocalDatabase {
    private val tracks = LinkedHashMap<String, Track>()
    private val playlists = LinkedHashMap<String, Playlist>()
    private val likes = LinkedHashMap<String, LikedTrackRecord>()
    private val history = mutableListOf<PlaybackHistoryItem>()
    private var state: PersistedPlaybackState? = null

    override fun getAllTracks(): List<Track> = tracks.values.toList()
    override fun getTrackById(id: String): Track? = tracks[id]
    override fun getTrackByRemoteId(remoteId: String): Track? = tracks.values.firstOrNull { it.remoteId == remoteId }
    override fun getTrackByContentHash(hash: String): Track? = tracks.values.firstOrNull { it.contentHash == hash }
    override fun getTrackByProviderAndExternalId(provider: String, externalId: String): Track? =
        tracks.values.firstOrNull {
            it.effectiveProviderId.equals(provider.trim(), ignoreCase = true) && it.externalId == externalId.trim()
        }
    override fun upsertTrack(track: Track) { tracks[track.id] = track }
    override fun upsertTracks(tracks: List<Track>) { tracks.forEach { this.tracks[it.id] = it } }
    override fun deleteTrack(id: String) { tracks.remove(id) }
    override fun getActivePlaylists(): List<Playlist> = playlists.values.filter { it.deletedAt == null }
    override fun getAllPlaylistsIncludingDeleted(): List<Playlist> = playlists.values.toList()
    override fun upsertPlaylist(playlist: Playlist) { playlists[playlist.id] = playlist }
    override fun softDeletePlaylist(id: String, deletedAt: Long) {
        playlists[id]?.let { playlists[id] = it.copy(deletedAt = deletedAt, updatedAt = deletedAt) }
    }
    override fun getLikedTrackIds(): Set<String> = likes.values.filter { it.deletedAt == null }.map { it.trackId }.toSet()
    override fun getAllLikedRecordsIncludingDeleted(): List<LikedTrackRecord> = likes.values.toList()
    override fun upsertLikedRecord(record: LikedTrackRecord) { likes[record.trackId] = record }
    override fun addHistoryEntry(entry: PlaybackHistoryItem) { history.add(0, entry) }
    override fun getRecentHistory(limit: Int): List<PlaybackHistoryItem> = history.sortedByDescending { it.playedAt }.take(limit)
    override fun getHistorySince(sinceEpochMs: Long): List<PlaybackHistoryItem> = history.filter { it.playedAt > sinceEpochMs }
    override fun getPlaybackState(): PersistedPlaybackState? = state
    override fun savePlaybackState(state: PersistedPlaybackState) { this.state = state }
}

private class InMemorySettingsStore : SettingsStore {
    private var session = UserSession(deviceId = "test-device")
    override fun loadSession(): UserSession = session
    override fun saveSession(session: UserSession) { this.session = session }
    override fun clearAuthTokens() { session = session.copy(accessToken = null) }
}

private class FakeAudioPlayerController : AudioPlayerController {
    private val _events = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 32)
    override val events: Flow<PlayerEngineEvent> = _events
    var lastLoadedPositionMs: Long = 0L
    var lastLoadedTrack: Track? = null
    var lastResolvedStreamUrl: String? = null
    var lastRequestHeaders: Map<String, String> = emptyMap()

    override fun updateAuthContext(serverUrl: String, accessToken: String?) = Unit
    override fun loadTrack(
        track: Track,
        startPositionMs: Long,
        autoPlay: Boolean,
        coverArtBytes: ByteArray?,
        resolvedStreamUrl: String?,
        requestHeaders: Map<String, String>,
    ) {
        lastLoadedPositionMs = startPositionMs
        lastLoadedTrack = track
        lastResolvedStreamUrl = resolvedStreamUrl
        lastRequestHeaders = requestHeaders
    }
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) { lastLoadedPositionMs = positionMs }
    override fun setVolume(volume: Float) = Unit
    override fun stop() = Unit
    override fun release() = Unit
}
