package com.sonora.music.core

import com.sonora.music.core.library.LibraryRepository
import com.sonora.music.core.library.SearchEngine
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.LikedTrackRecord
import com.sonora.music.core.model.PersistedPlaybackState
import com.sonora.music.core.model.PlaybackHistoryItem
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.RepeatMode
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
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

    override fun updateAuthContext(serverUrl: String, accessToken: String?) = Unit
    override fun loadTrack(track: Track, startPositionMs: Long, autoPlay: Boolean, coverArtBytes: ByteArray?) {
        lastLoadedPositionMs = startPositionMs
    }
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) { lastLoadedPositionMs = positionMs }
    override fun setVolume(volume: Float) = Unit
    override fun stop() = Unit
    override fun release() = Unit
}
