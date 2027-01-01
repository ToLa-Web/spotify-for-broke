package com.sonora.music.core

import com.sonora.music.core.library.LibraryRepository
import com.sonora.music.core.library.SearchEngine
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.ResolvedStream
import com.sonora.music.core.model.SearchMatchTier
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
import com.sonora.music.core.player.AudioPlayerController
import com.sonora.music.core.player.PlaybackCoordinator
import com.sonora.music.core.player.PlayerEngineEvent
import com.sonora.music.core.storage.DesktopLocalDatabase
import com.sonora.music.core.storage.SettingsStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SearchAndPlaybackVerificationTest {

    @Test
    fun localSearchEngineNormalizesAccentsPunctuationAndHandlesTypos() {
        val tracks = listOf(
            Track(id = "1", title = "Don't Look Back in Anger", artist = "Oasis", album = "Morning Glory", durationMs = 288_000L),
            Track(id = "2", title = "Clair de Lune", artist = "Claude Debussy", album = "Suite Bergamasque", durationMs = 302_000L),
            Track(id = "3", title = "Good Looking", artist = "Jésus Superare", album = "Universal", durationMs = 111_000L),
            Track(id = "4", title = "Good Looking (Instrumental Remix)", artist = "DJ Loop", album = "Remixes", durationMs = 180_000L),
        )

        // Contraction / punctuation tolerance
        val r1 = SearchEngine.search("dont look back", tracks, emptyList(), emptyList(), emptyList())
        assertEquals(1, r1.tracks.size)
        assertEquals("1", r1.tracks.first().id)

        // Accent-insensitive matching
        val r2 = SearchEngine.search("jesus superare", tracks, emptyList(), emptyList(), emptyList())
        assertEquals(1, r2.tracks.size)
        assertEquals("3", r2.tracks.first().id)
        assertEquals(SearchMatchTier.BEST_MATCH, r2.tracks.first().matchTier)

        // Typo tolerance + original ranked above instrumental remix
        val r3 = SearchEngine.search("Clair de Lunne", tracks, emptyList(), emptyList(), emptyList())
        assertEquals(1, r3.tracks.size)
        assertEquals("2", r3.tracks.first().id)

        val r4 = SearchEngine.search("Good Looking", tracks, emptyList(), emptyList(), emptyList())
        assertEquals("3", r4.tracks.first().id)
        assertEquals(SearchMatchTier.BEST_MATCH, r4.tracks.first().matchTier)
        assertEquals(SearchMatchTier.OTHER_VERSION, r4.tracks.last().matchTier)
    }

    @Test
    fun playbackCoordinatorAbortsWhenStreamIdentityMismatchesAndNeverPlaysStaleTrackOnRapidSwitch() = runBlocking {
        val dbFile = File.createTempFile("sonora_playback_verify_", ".db").apply { delete() }
        val db = DesktopLocalDatabase(dbFile)
        val settings = VerificationSettingsStore(UserSession(serverUrl = "http://127.0.0.1:8080", accessToken = "jwt"))
        val library = LibraryRepository(db)
        val loaded = CopyOnWriteArrayList<Pair<String, String?>>()
        val fakePlayer = object : AudioPlayerController {
            private val _events = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 32)
            override val events: Flow<PlayerEngineEvent> = _events
            override fun updateAuthContext(serverUrl: String, accessToken: String?) = Unit
            override fun loadTrack(
                track: Track,
                startPositionMs: Long,
                autoPlay: Boolean,
                coverArtBytes: ByteArray?,
                resolvedStreamUrl: String?,
                requestHeaders: Map<String, String>,
            ) {
                loaded.add(track.id to resolvedStreamUrl)
                _events.tryEmit(PlayerEngineEvent.BufferingChanged(false))
                _events.tryEmit(PlayerEngineEvent.PlayingChanged(autoPlay))
            }
            override fun play() = Unit
            override fun pause() = Unit
            override fun seekTo(positionMs: Long) = Unit
            override fun setVolume(volume: Float) = Unit
            override fun stop() = Unit
            override fun release() = Unit
        }

        val mismatchedTrack = Track(
            id = "ext:audius:aud-expected",
            title = "Expected Track",
            artist = "Real Artist",
            sourceType = AudioSourceType.AUDIUS,
            provider = "audius",
            externalId = "aud-expected",
            format = AudioFormat.MP3,
        )
        val slowTrack = Track(
            id = "ext:jamendo:slow-1",
            title = "Slow Track",
            artist = "Artist Slow",
            sourceType = AudioSourceType.JAMENDO,
            provider = "jamendo",
            externalId = "slow-1",
            format = AudioFormat.MP3,
        )
        val fastTrack = Track(
            id = "ext:audius:fast-2",
            title = "Fast Track",
            artist = "Artist Fast",
            sourceType = AudioSourceType.AUDIUS,
            provider = "audius",
            externalId = "fast-2",
            format = AudioFormat.MP3,
        )

        val coordinator = PlaybackCoordinator(
            playerController = fakePlayer,
            database = db,
            settingsStore = settings,
            libraryRepository = library,
            streamUrlResolver = { track ->
                when (track.externalId) {
                    // Simulate backend bug returning a completely different track's stream!
                    "aud-expected" -> Result.success(
                        ResolvedStream(
                            provider = "audius",
                            externalId = "aud-DIFFERENT-SONG",
                            streamUrl = "https://cdn.example/wrong-song.mp3",
                        ),
                    )
                    "slow-1" -> {
                        delay(300L)
                        Result.success(
                            ResolvedStream(
                                provider = "jamendo",
                                externalId = "slow-1",
                                streamUrl = "https://cdn.example/slow-1.mp3",
                            ),
                        )
                    }
                    "fast-2" -> {
                        delay(20L)
                        Result.success(
                            ResolvedStream(
                                provider = "audius",
                                externalId = "fast-2",
                                streamUrl = "https://cdn.example/fast-2.mp3",
                                resolvedDurationMs = 212_000L,
                            ),
                        )
                    }
                    else -> Result.failure(IllegalStateException("Unknown"))
                }
            },
        )

        try {
            // 1. Mismatched stream externalId MUST be rejected and NEVER passed to audio engine
            coordinator.playSingleTrack(mismatchedTrack)
            delay(120L)
            assertTrue(loaded.isEmpty(), "Audio engine must never load a mismatched track stream")
            assertFalse(coordinator.snapshot.value.isPlaying)
            assertNotNull(coordinator.snapshot.value.error)
            assertTrue(coordinator.snapshot.value.error!!.contains("mismatched track identity", ignoreCase = true))

            // 2. Rapid track switch (slowTrack -> fastTrack) MUST play ONLY fastTrack, never stale slowTrack!
            coordinator.playSingleTrack(slowTrack)
            delay(30L)
            coordinator.playSingleTrack(fastTrack)
            delay(420L)

            assertEquals(1, loaded.size, "Stale resolution for slowTrack must be discarded")
            assertEquals("ext:audius:fast-2", loaded.single().first)
            assertEquals("https://cdn.example/fast-2.mp3", loaded.single().second)
            assertEquals(212_000L, coordinator.snapshot.value.durationMs)
        } finally {
            coordinator.shutdown()
            db.close()
            dbFile.delete()
            File(dbFile.absolutePath + "-wal").delete()
            File(dbFile.absolutePath + "-shm").delete()
        }
    }
}

private class VerificationSettingsStore(private var session: UserSession) : SettingsStore {
    override fun loadSession(): UserSession = session
    override fun saveSession(session: UserSession) { this.session = session }
    override fun clearAuthTokens() { session = session.copy(accessToken = null) }
}
