package com.sonora.music.desktop

import com.sonora.music.core.di.SonoraAppContainer
import com.sonora.music.core.library.LocalAudioImporter
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
import com.sonora.music.core.player.PlayerEngineEvent
import com.sonora.music.core.storage.DesktopLocalDatabase
import com.sonora.music.core.storage.SettingsStore
import com.sonora.music.desktop.playback.DesktopAudioPlayerController
import com.sonora.music.ui.state.NavRoute
import com.sonora.music.ui.state.SearchSourceFilter
import com.sonora.music.ui.state.SonoraUiController
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Opt-in live end-to-end verification exercising the real KMP SonoraAppContainer
 * (CatalogApiClient, CatalogRepository, PlaybackCoordinator, SyncEngine, DesktopLocalDatabase)
 * and Windows DesktopAudioPlayerController/JvmAudioEngine against a live Sonora Spring Boot backend.
 *
 * Skipped automatically unless SONORA_LIVE_E2E_URL is set (e.g., http://127.0.0.1:18080).
 */
class LiveDesktopEndToEndTest {

    @Test
    fun liveEndToEndCatalogSyncAndWindowsPlaybackAcrossAllThreeProviders() = runBlocking {
        val serverUrl = System.getenv("SONORA_LIVE_E2E_URL")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@runBlocking

        val dbFileA = File.createTempFile("sonora_live_e2e_a_", ".db").apply { delete() }
        val dbFileB = File.createTempFile("sonora_live_e2e_b_", ".db").apply { delete() }
        val dbA = DesktopLocalDatabase(dbFileA)
        val dbB = DesktopLocalDatabase(dbFileB)
        val playerA = DesktopAudioPlayerController()
        val playerB = DesktopAudioPlayerController()

        val events = Channel<PlayerEngineEvent>(Channel.UNLIMITED)
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            playerA.events.collect { events.trySend(it) }
        }

        suspend fun awaitPlaybackProgress(label: String, timeoutMs: Long = 20_000L): Long {
            var sawPlaying = false
            return withTimeout(timeoutMs) {
                while (true) {
                    when (val ev = events.receive()) {
                        is PlayerEngineEvent.Error -> throw AssertionError("[$label] Playback failed: ${ev.message}")
                        is PlayerEngineEvent.PlayingChanged -> if (ev.isPlaying) sawPlaying = true
                        is PlayerEngineEvent.PositionUpdate -> {
                            if (sawPlaying && ev.positionMs > 0L) return@withTimeout ev.positionMs
                        }
                        else -> Unit
                    }
                }
                error("unreachable")
            }
        }

        try {
            val suffix = UUID.randomUUID().toString().take(8)
            val username = "e2e_$suffix"
            val email = "$username@sonora.local"
            val password = "SonoraLiveTest!2027"

            val settingsA = LiveSettingsStore(UserSession(serverUrl = serverUrl, deviceId = "e2e-win-a", autoSyncEnabled = false))
            val containerA = SonoraAppContainer(dbA, settingsA, playerA, LiveNoOpImporter())
            containerA.playbackCoordinator.setVolume(0.0f)

            // 1. Register against live Spring Boot backend
            val sessionA = containerA.syncEngine.register(serverUrl, username, email, password).getOrThrow()
            assertTrue(sessionA.isAuthenticated)
            println("[LIVE-E2E] Registered user ${sessionA.username} against $serverUrl")

            // 2. Verify all three providers are enabled
            val providers = containerA.catalogRepository.getProviders(forceRefresh = true).getOrThrow()
            val enabledIds = providers.filter { it.enabled }.map { it.id }.toSet()
            println("[LIVE-E2E] Enabled providers: $enabledIds")
            assertTrue("audius" in enabledIds, "Expected audius enabled, got $enabledIds")
            assertTrue("jamendo" in enabledIds, "Expected jamendo enabled, got $enabledIds")
            assertTrue("internet_archive" in enabledIds, "Expected internet_archive enabled, got $enabledIds")

            // 3. Verify SonoraUiController Home Discovery & Multi-Source Search against REAL providers!
            val uiController = SonoraUiController(container = containerA, searchDebounceMs = 20L)
            uiController.loadDiscoverSections(forceRefresh = true)
            val discoverDeadline = System.currentTimeMillis() + 30_000L
            while (System.currentTimeMillis() < discoverDeadline) {
                val d = uiController.uiState.value.discover
                if (d.audiusTrending.loadedOnce && d.jamendoPopular.loadedOnce && d.archiveCollections.loadedOnce &&
                    !d.audiusTrending.isLoading && !d.jamendoPopular.isLoading && !d.archiveCollections.isLoading
                ) {
                    break
                }
                delay(100L)
            }
            val liveDiscover = uiController.uiState.value.discover
            assertTrue(liveDiscover.audiusTrending.items.isNotEmpty(), "Home Audius Trending empty: ${liveDiscover.audiusTrending.error}")
            assertTrue(liveDiscover.jamendoPopular.items.isNotEmpty(), "Home Jamendo Popular empty: ${liveDiscover.jamendoPopular.error}")
            assertTrue(liveDiscover.archiveCollections.items.isNotEmpty(), "Home Internet Archive Collections empty: ${liveDiscover.archiveCollections.error}")
            println("[LIVE-E2E] Home Discover loaded: audius=${liveDiscover.audiusTrending.items.size}, jamendo=${liveDiscover.jamendoPopular.items.size}, archive=${liveDiscover.archiveCollections.items.size}")

            // Multi-source search across All sources
            uiController.selectSearchSourceFilter(SearchSourceFilter.ALL)
            uiController.updateSearchQuery("ambient")
            val searchDeadline = System.currentTimeMillis() + 20_000L
            while (System.currentTimeMillis() < searchDeadline) {
                if (!uiController.uiState.value.isSearchingOnline && uiController.uiState.value.onlineSearchTracks.isNotEmpty()) break
                delay(100L)
            }
            assertTrue(uiController.uiState.value.onlineSearchTracks.isNotEmpty(), "Live UI multi-source search returned empty")
            println("[LIVE-E2E] Multi-source Search 'ambient' returned ${uiController.uiState.value.onlineSearchTracks.size} online tracks")

            // Track details load via SonoraUiController
            val audiusCandidate = liveDiscover.audiusTrending.items.first()
            uiController.navigateTo(NavRoute.TrackDetail(audiusCandidate))
            val detailDeadline = System.currentTimeMillis() + 15_000L
            while (System.currentTimeMillis() < detailDeadline) {
                if (!uiController.uiState.value.trackDetail.isLoading && uiController.uiState.value.trackDetail.details != null) break
                delay(100L)
            }
            assertNotNull(uiController.uiState.value.trackDetail.details, "Live TrackDetail did not load")
            println("[LIVE-E2E] TrackDetail loaded for '${audiusCandidate.title}': license=${uiController.uiState.value.trackDetail.details?.license?.name}")

            val jamendoCandidate = liveDiscover.jamendoPopular.items.first()
            println("[LIVE-E2E] Jamendo Popular track: '${jamendoCandidate.title}' by ${jamendoCandidate.artist} (${jamendoCandidate.externalId}) license=${jamendoCandidate.licenseInfo}")

            var archiveExternalId: String? = null
            var archiveTitle = ""
            for (col in liveDiscover.archiveCollections.items) {
                val expanded = containerA.catalogRepository.getCollectionItems("internet_archive", col.externalId).getOrNull()
                val playable = expanded?.tracks?.firstOrNull { it.isStreamable && it.format.name in setOf("MP3", "OGG", "FLAC", "WAV") }
                if (playable != null) {
                    archiveExternalId = playable.externalId
                    archiveTitle = playable.title
                    break
                }
            }
            assertNotNull(archiveExternalId, "Could not expand any playable Internet Archive audio track")
            println("[LIVE-E2E] Internet Archive track: '$archiveTitle' ($archiveExternalId)")

            // 4. Save all three tracks via POST /api/catalog/tracks/save -> canonical deterministic UUIDs
            val savedAudius = containerA.catalogRepository.saveExternalTrack("audius", audiusCandidate.externalId!!).getOrThrow()
            val savedJamendo = containerA.catalogRepository.saveExternalTrack("jamendo", jamendoCandidate.externalId!!).getOrThrow()
            val savedArchive = containerA.catalogRepository.saveExternalTrack("internet_archive", archiveExternalId).getOrThrow()

            assertEquals(AudioSourceType.AUDIUS, savedAudius.sourceType)
            assertEquals(AudioSourceType.JAMENDO, savedJamendo.sourceType)
            assertEquals(AudioSourceType.INTERNET_ARCHIVE, savedArchive.sourceType)
            assertNull(savedAudius.streamUrl)
            assertNull(savedJamendo.streamUrl)
            assertNull(savedArchive.streamUrl)

            // 5. Like, add to playlist, sync Device A -> sync Device B (fresh SQLite) -> verify identical IDs & metadata
            containerA.libraryRepository.toggleLike(savedAudius.id)
            val playlist = containerA.libraryRepository.createPlaylist(
                name = "Live Multi-Provider Mix",
                description = "Audius + Jamendo + Internet Archive",
                initialTrackIds = listOf(savedAudius.id, savedJamendo.id, savedArchive.id),
            )
            containerA.syncEngine.syncNow().getOrThrow()

            val settingsB = LiveSettingsStore(UserSession(serverUrl = serverUrl, deviceId = "e2e-win-b", autoSyncEnabled = false))
            val containerB = SonoraAppContainer(dbB, settingsB, playerB, LiveNoOpImporter())
            containerB.syncEngine.login(serverUrl, username, password).getOrThrow()
            val syncB = containerB.syncEngine.syncNow().getOrThrow()
            println("[LIVE-E2E] Device B synced: ${syncB.message}")

            assertEquals(3, containerB.libraryRepository.tracks.value.size)
            val bAudius = containerB.libraryRepository.tracks.value.first { it.id == savedAudius.id }
            assertTrue(bAudius.isLiked, "Liked Audius track must sync to Device B")
            val bPlaylist = containerB.libraryRepository.playlists.value.first { it.id == playlist.id }
            assertEquals(listOf(savedAudius.id, savedJamendo.id, savedArchive.id), bPlaylist.trackIds)

            // 6. Real Windows playback of LIVE Audius, Jamendo, and Internet Archive audio streams!
            for ((label, track) in listOf(
                "Audius" to savedAudius,
                "Jamendo" to savedJamendo,
                "InternetArchive" to savedArchive,
            )) {
                while (events.tryReceive().isSuccess) { /* drain */ }
                containerA.playbackCoordinator.playSingleTrack(track)
                val posMs = awaitPlaybackProgress(label, timeoutMs = 25_000L)
                println("[LIVE-E2E] [$label] LIVE Windows playback succeeded (position=${posMs}ms, track='${track.title}', format=${track.format})")
                containerA.playbackCoordinator.pause()
            }
        } finally {
            collector.cancel()
            playerA.release()
            playerB.release()
            dbA.close()
            dbB.close()
            listOf(dbFileA, dbFileB).forEach { f ->
                f.delete()
                File(f.absolutePath + "-wal").delete()
                File(f.absolutePath + "-shm").delete()
            }
        }
    }
}

private class LiveSettingsStore(private var session: UserSession) : SettingsStore {
    override fun loadSession(): UserSession = session
    override fun saveSession(session: UserSession) { this.session = session }
    override fun clearAuthTokens() { session = session.copy(accessToken = null) }
}

private class LiveNoOpImporter : LocalAudioImporter {
    override suspend fun scanDefaultMusicFolders(): List<Track> = emptyList()
    override suspend fun importFromPathOrUri(uriOrPath: String): List<Track> = emptyList()
}
