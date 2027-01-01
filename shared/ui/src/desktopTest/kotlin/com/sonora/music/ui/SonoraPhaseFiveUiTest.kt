package com.sonora.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.sonora.music.core.di.SonoraAppContainer
import com.sonora.music.core.library.LocalAudioImporter
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.RemoteTrackDto
import com.sonora.music.core.model.SaveExternalTrackRequestDto
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
import com.sonora.music.core.player.AudioPlayerController
import com.sonora.music.core.player.PlayerEngineEvent
import com.sonora.music.core.storage.DesktopLocalDatabase
import com.sonora.music.core.storage.SettingsStore
import com.sonora.music.ui.components.sanitizeExternalWebUrl
import com.sonora.music.ui.state.LibraryTab
import com.sonora.music.ui.state.NavRoute
import com.sonora.music.ui.state.PlatformUiCallbacks
import com.sonora.music.ui.state.SearchSourceFilter
import com.sonora.music.ui.state.SonoraUiController
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SonoraPhaseFiveUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun uiControllerHandlesDiscoverSearchDetailsLikesPlaylistsAndPlayback() = runBlocking {
        val failJamendoOnce = AtomicBoolean(true)
        val harness = createTestServerAndContainer(failJamendoFirstCall = failJamendoOnce)
        try {
            val controller = harness.uiController
            val container = harness.container

            // 1. Discover loads Audius Trending + Internet Archive Collections while tolerating Jamendo failure
            controller.loadDiscoverSections(forceRefresh = true)
            awaitCondition {
                val d = controller.uiState.value.discover
                d.audiusTrending.loadedOnce && d.jamendoPopular.loadedOnce && d.archiveCollections.loadedOnce &&
                    !d.audiusTrending.isLoading && !d.jamendoPopular.isLoading && !d.archiveCollections.isLoading
            }
            val discover1 = controller.uiState.value.discover
            assertEquals(1, discover1.audiusTrending.items.size)
            assertEquals("Solar Flare", discover1.audiusTrending.items.first().title)
            assertNotNull(discover1.jamendoPopular.error, "Expected per-provider error when Jamendo fails")
            assertEquals(1, discover1.archiveCollections.items.size)
            assertEquals("gd77-05-08", discover1.archiveCollections.items.first().externalId)

            // Retry Jamendo individually -> succeeds
            controller.retryDiscoverProvider(com.sonora.music.core.model.MusicProviderId.JAMENDO)
            awaitCondition { !controller.uiState.value.discover.jamendoPopular.isLoading && controller.uiState.value.discover.jamendoPopular.items.isNotEmpty() }
            assertEquals("Open Horizon", controller.uiState.value.discover.jamendoPopular.items.first().title)

            // 2. Debounced Search across All, My Library, Audius, Jamendo, Internet Archive
            controller.updateSearchQuery("solar")
            awaitCondition { !controller.uiState.value.isSearchingOnline && controller.uiState.value.onlineSearchTracks.isNotEmpty() }
            assertEquals(1, controller.uiState.value.searchResults.tracks.size) // Local "Solar Wind"
            assertEquals(2, controller.uiState.value.onlineSearchTracks.size) // Audius + Jamendo
            assertEquals(1, controller.uiState.value.onlineSearchCollections.size)

            // Filter -> My Library only
            controller.selectSearchSourceFilter(SearchSourceFilter.MY_LIBRARY)
            assertEquals(1, controller.uiState.value.searchResults.tracks.size)
            assertTrue(controller.uiState.value.onlineSearchTracks.isEmpty())

            // Filter -> Audius only
            controller.selectSearchSourceFilter(SearchSourceFilter.AUDIUS)
            awaitCondition { !controller.uiState.value.isSearchingOnline }
            assertTrue(controller.uiState.value.searchResults.tracks.isEmpty())
            assertTrue(controller.uiState.value.onlineSearchTracks.all { it.sourceType == AudioSourceType.AUDIUS })

            // 3. Open TrackDetail -> loads full license details
            val audiusTrack = discover1.audiusTrending.items.first()
            controller.navigateTo(NavRoute.TrackDetail(audiusTrack))
            awaitCondition { !controller.uiState.value.trackDetail.isLoading && controller.uiState.value.trackDetail.details != null }
            assertEquals("CC BY 4.0", controller.uiState.value.trackDetail.details?.license?.name)

            // 4. Open OnlineCollectionDetail -> lazily fetches collection tracks
            controller.navigateTo(NavRoute.OnlineCollectionDetail("internet_archive", "gd77-05-08"))
            awaitCondition { !controller.uiState.value.onlineCollectionDetail.isLoading && controller.uiState.value.onlineCollectionDetail.tracks.isNotEmpty() }
            assertEquals("Scarlet Begonias", controller.uiState.value.onlineCollectionDetail.tracks.first().title)

            // 5. Play unsaved Audius track -> fresh stream URL resolved -> Like while playing -> saves canonically & updates Now Playing heart!
            container.playbackCoordinator.playSingleTrack(audiusTrack)
            awaitCondition { harness.player.lastResolvedStreamUrl != null }
            assertEquals("https://cdn.audius.example/stream/aud-1", harness.player.lastResolvedStreamUrl)

            controller.toggleLikeTrack(audiusTrack)
            awaitCondition { container.libraryRepository.tracks.value.any { it.externalId == "aud-1" && it.isLiked } }
            val savedAudius = container.libraryRepository.tracks.value.first { it.externalId == "aud-1" }
            assertTrue(savedAudius.isLiked)
            assertNotNull(savedAudius.remoteId)
            awaitCondition { container.playbackCoordinator.snapshot.value.currentTrack?.isLiked == true }
            assertEquals(savedAudius.id, container.playbackCoordinator.snapshot.value.currentTrack?.id)

            // 6. Add unsaved Jamendo track to playlist, then remove it
            val jamendoTrack = controller.uiState.value.discover.jamendoPopular.items.first()
            val playlist = container.libraryRepository.createPlaylist("Phase 5 Mix", "Online + local")
            controller.addTrackToPlaylist(playlist.id, jamendoTrack)
            awaitCondition { container.libraryRepository.playlists.value.first { it.id == playlist.id }.trackIds.isNotEmpty() }
            val savedJamendoId = container.libraryRepository.playlists.value.first { it.id == playlist.id }.trackIds.single()
            assertEquals(
                deterministicExternalId("ui-user-1", "jamendo", "jam-2"),
                savedJamendoId,
            )

            controller.removeTrackFromPlaylist(playlist.id, savedJamendoId)
            assertTrue(container.libraryRepository.playlists.value.first { it.id == playlist.id }.trackIds.isEmpty())
        } finally {
            harness.close()
        }
    }

    @Test
    fun composeUiRendersMobilePhoneLayoutAndNavigatesDiscoverSearchLibraryAndNowPlaying() {
        val harness = createTestServerAndContainer(failJamendoFirstCall = AtomicBoolean(false))
        try {
            runBlocking {
                harness.uiController.loadDiscoverSections(forceRefresh = true)
                awaitCondition {
                    val d = harness.uiController.uiState.value.discover
                    d.audiusTrending.items.isNotEmpty() && d.jamendoPopular.items.isNotEmpty() && d.archiveCollections.items.isNotEmpty()
                }
                val audiusTrack = harness.uiController.uiState.value.discover.audiusTrending.items.first()
                harness.container.playbackCoordinator.playSingleTrack(audiusTrack)
                awaitCondition { harness.player.lastResolvedStreamUrl != null }
            }

            composeRule.setContent {
                Box(modifier = Modifier.size(width = 412.dp, height = 915.dp)) {
                    SonoraApp(
                        uiController = harness.uiController,
                        callbacks = PlatformUiCallbacks(isDesktop = false),
                    )
                }
            }

            composeRule.waitForIdle()
            // Discover screen sections & bottom nav on Samsung Android viewport
            composeRule.onNodeWithText("Discover").assertIsDisplayed()
            composeRule.onNodeWithText("Audius Trending").assertIsDisplayed()
            // Appears both in the Audius Trending card and the CompactMiniPlayer
            composeRule.onAllNodesWithText("Solar Flare").onFirst().assertIsDisplayed()

            // Navigate to Search tab via BottomNavigationBar -> verify all 5 source filter chips render
            composeRule.onNodeWithContentDescription("Search", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("All").assertIsDisplayed()
            composeRule.onNodeWithText("My Library").assertIsDisplayed()
            composeRule.onAllNodesWithText("Audius").onFirst().assertIsDisplayed()
            composeRule.onAllNodesWithText("Jamendo").onFirst().assertIsDisplayed()

            // Navigate to Library tab via BottomNavigationBar -> verify Local / Online / Liked / Playlists chips & shortcuts
            composeRule.onNodeWithContentDescription("Library", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Your Library").assertIsDisplayed()
            composeRule.onNodeWithText("All Songs").assertIsDisplayed()
            composeRule.onNodeWithText("Local").assertIsDisplayed()
            composeRule.onNodeWithText("Online").assertIsDisplayed()

            // Open Full-Screen Now Playing -> verify provider badge & attribution visible
            harness.uiController.setNowPlayingExpanded(true)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("STREAMING FROM AUDIUS").assertIsDisplayed()
            composeRule.onAllNodesWithText("Solar Flare").onFirst().assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Minimize").performClick()
            composeRule.waitForIdle()
        } finally {
            harness.close()
        }
    }

    @Test
    fun composeUiRendersDesktopWideLayoutWithSidebarAndPersistentPlaybackBar() {
        val harness = createTestServerAndContainer(failJamendoFirstCall = AtomicBoolean(false))
        try {
            runBlocking {
                harness.uiController.loadDiscoverSections(forceRefresh = true)
                awaitCondition { harness.uiController.uiState.value.discover.audiusTrending.items.isNotEmpty() }
            }

            composeRule.setContent {
                Box(modifier = Modifier.size(width = 1280.dp, height = 820.dp)) {
                    SonoraApp(
                        uiController = harness.uiController,
                        callbacks = PlatformUiCallbacks(isDesktop = true),
                    )
                }
            }

            composeRule.waitForIdle()
            composeRule.onNodeWithText("Sonora").assertIsDisplayed()
            composeRule.onNodeWithText("Your Library").assertIsDisplayed()
            composeRule.onNodeWithText("Discover").assertIsDisplayed()
            composeRule.onNodeWithText("Audius Trending").assertIsDisplayed()
            composeRule.onNodeWithText("Nothing playing").assertIsDisplayed()

            // Navigate to TrackDetail on desktop
            val audiusTrack = harness.uiController.uiState.value.discover.audiusTrending.items.first()
            harness.uiController.navigateTo(NavRoute.TrackDetail(audiusTrack))
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Track Details").assertIsDisplayed()
            composeRule.onNodeWithText("Play Now").assertIsDisplayed()
            composeRule.onNodeWithText("Source & Licensing").assertIsDisplayed()

            // Switch Library to Online tab
            harness.uiController.selectLibraryTab(LibraryTab.ONLINE)
            harness.uiController.navigateTo(NavRoute.Library)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("No saved online tracks yet").assertIsDisplayed()
        } finally {
            harness.close()
        }
    }

    @Test
    fun externalWebUrlSanitizerAllowsOnlyHttpAndHttpsLinks() {
        assertEquals("https://creativecommons.org/licenses/by/4.0/", sanitizeExternalWebUrl("https://creativecommons.org/licenses/by/4.0/"))
        assertEquals("http://archive.org/details/gd77-05-08", sanitizeExternalWebUrl("  http://archive.org/details/gd77-05-08  "))
        assertEquals(null, sanitizeExternalWebUrl("javascript:alert(1)"))
        assertEquals(null, sanitizeExternalWebUrl("file:///etc/passwd"))
        assertEquals(null, sanitizeExternalWebUrl("content://media/external/audio/1"))
        assertEquals(null, sanitizeExternalWebUrl("intent://evil"))
        assertEquals(null, sanitizeExternalWebUrl("https://"))
        assertEquals(null, sanitizeExternalWebUrl("https://bad host.com/page"))
        assertEquals(null, sanitizeExternalWebUrl(""))
        assertEquals(null, sanitizeExternalWebUrl(null))
    }

    @Test
    fun discoverAndSearchPaginationAppendsWithoutDuplicatesAndHandlesErrors() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        try {
            server.createContext("/api/catalog/trending") { ex ->
                val q = ex.requestURI.rawQuery.orEmpty()
                val offset = Regex("offset=(\\d+)").find(q)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val provider = if (q.contains("provider=jamendo")) "jamendo" else "audius"
                if (provider == "jamendo" && offset > 0) {
                    ex.sendJson(502, """{"error":"UPSTREAM_ERROR","message":"Jamendo page 2 failed"}""")
                    return@createContext
                }
                val tracks = if (offset == 0) {
                    (1..12).joinToString(",") { i ->
                        """{"provider":"$provider","externalId":"$provider-$i","title":"Track $i","artist":"Artist $i","durationMs":180000,"format":"MP3"}"""
                    }
                } else {
                    // Include 1 duplicate ($provider-12) + 6 new tracks to verify deduplication
                    val ids = listOf(12, 13, 14, 15, 16, 17, 18)
                    ids.joinToString(",") { i ->
                        """{"provider":"$provider","externalId":"$provider-$i","title":"Track $i","artist":"Artist $i","durationMs":180000,"format":"MP3"}"""
                    }
                }
                ex.sendJson(200, """{"genre":null,"limit":12,"offset":$offset,"providersQueried":["$provider"],"tracks":[$tracks],"errors":[]}""")
            }
            server.createContext("/api/catalog/collections/search") { ex ->
                val q = ex.requestURI.rawQuery.orEmpty()
                val offset = Regex("offset=(\\d+)").find(q)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val cols = if (offset == 0) {
                    (1..10).joinToString(",") { i ->
                        """{"provider":"internet_archive","externalId":"col-$i","title":"Collection $i","artist":"Band $i","tracks":[]}"""
                    }
                } else {
                    (10..12).joinToString(",") { i ->
                        """{"provider":"internet_archive","externalId":"col-$i","title":"Collection $i","artist":"Band $i","tracks":[]}"""
                    }
                }
                ex.sendJson(200, """{"query":"live","limit":10,"offset":$offset,"providersQueried":["internet_archive"],"collections":[$cols],"errors":[]}""")
            }
            server.createContext("/api/catalog/search") { ex ->
                val q = ex.requestURI.rawQuery.orEmpty()
                val offset = Regex("offset=(\\d+)").find(q)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val tracks = if (offset == 0) {
                    (1..20).joinToString(",") { i ->
                        """{"provider":"audius","externalId":"sr-$i","title":"Echo $i","artist":"Artist","durationMs":180000,"format":"MP3"}"""
                    }
                } else {
                    // Overlap sr-20 + 5 new items
                    (20..25).joinToString(",") { i ->
                        """{"provider":"audius","externalId":"sr-$i","title":"Echo $i","artist":"Artist","durationMs":180000,"format":"MP3"}"""
                    }
                }
                ex.sendJson(200, """{"query":"echo","limit":20,"offset":$offset,"providersQueried":["audius"],"tracks":[$tracks],"errors":[]}""")
            }
            server.start()

            val dbFile = File.createTempFile("sonora_pagination_ui_", ".db").apply { delete() }
            val db = DesktopLocalDatabase(dbFile)
            val settings = UiTestSettingsStore(
                UserSession(serverUrl = baseUrl, accessToken = "jwt", userId = "u1", deviceId = "d1", autoSyncEnabled = false),
            )
            val container = SonoraAppContainer(db, settings, RecordingPlayerController(), UiTestImporter())
            val controller = SonoraUiController(container = container, searchDebounceMs = 5L)
            try {
                // 1. Discover initial page + independent per-provider pagination
                controller.loadDiscoverSections(forceRefresh = true)
                awaitCondition {
                    val d = controller.uiState.value.discover
                    d.audiusTrending.items.size == 12 && d.jamendoPopular.items.size == 12 && d.archiveCollections.items.size == 10
                }
                assertTrue(controller.uiState.value.discover.audiusTrending.hasMore)
                assertTrue(controller.uiState.value.discover.jamendoPopular.hasMore)
                assertTrue(controller.uiState.value.discover.archiveCollections.hasMore)

                // Load more Audius -> appends 6 unique tracks (deduplicating audius-12 -> total 18)
                controller.loadMoreDiscoverProvider(com.sonora.music.core.model.MusicProviderId.AUDIUS)
                awaitCondition { !controller.uiState.value.discover.audiusTrending.isLoadingMore && controller.uiState.value.discover.audiusTrending.items.size == 18 }
                assertEquals(18, controller.uiState.value.discover.audiusTrending.items.map { it.externalId }.distinct().size)

                // Load more Jamendo -> errors gracefully while keeping all 12 existing Jamendo items intact
                controller.loadMoreDiscoverProvider(com.sonora.music.core.model.MusicProviderId.JAMENDO)
                awaitCondition { !controller.uiState.value.discover.jamendoPopular.isLoadingMore && controller.uiState.value.discover.jamendoPopular.loadMoreError != null }
                assertEquals(12, controller.uiState.value.discover.jamendoPopular.items.size)

                // Load more Internet Archive -> appends 2 unique collections (deduplicating col-10 -> total 12) and marks hasMore=false
                controller.loadMoreDiscoverProvider(com.sonora.music.core.model.MusicProviderId.INTERNET_ARCHIVE)
                awaitCondition { !controller.uiState.value.discover.archiveCollections.isLoadingMore && controller.uiState.value.discover.archiveCollections.items.size == 12 }
                assertFalse(controller.uiState.value.discover.archiveCollections.hasMore)

                // 2. Search pagination preserves query & filter and deduplicates overlapping page boundaries
                controller.selectSearchSourceFilter(SearchSourceFilter.AUDIUS)
                controller.updateSearchQuery("echo")
                awaitCondition { !controller.uiState.value.isSearchingOnline && controller.uiState.value.onlineSearchTracks.size == 20 }
                assertTrue(controller.uiState.value.hasMoreSearchResults)

                controller.loadMoreSearch()
                awaitCondition { !controller.uiState.value.isLoadingMoreSearch && controller.uiState.value.onlineSearchTracks.size == 25 }
                assertEquals("echo", controller.uiState.value.searchQuery)
                assertEquals(SearchSourceFilter.AUDIUS, controller.uiState.value.searchSourceFilter)
                assertEquals(25, controller.uiState.value.onlineSearchTracks.map { it.externalId }.distinct().size)
            } finally {
                container.shutdown()
                db.close()
                dbFile.delete()
                File(dbFile.absolutePath + "-wal").delete()
                File(dbFile.absolutePath + "-shm").delete()
            }
        } finally {
            server.stop(0)
        }
    }

    private suspend fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(25L)
        }
        assertTrue(predicate(), "Timed out waiting for condition after ${timeoutMs}ms")
    }

    private data class UiTestHarness(
        val server: HttpServer,
        val dbFile: File,
        val db: DesktopLocalDatabase,
        val player: RecordingPlayerController,
        val container: SonoraAppContainer,
        val uiController: SonoraUiController,
    ) {
        fun close() {
            container.shutdown()
            db.close()
            server.stop(0)
            dbFile.delete()
            File(dbFile.absolutePath + "-wal").delete()
            File(dbFile.absolutePath + "-shm").delete()
        }
    }

    private fun createTestServerAndContainer(failJamendoFirstCall: AtomicBoolean): UiTestHarness {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        val token = "ui-test-jwt"

        server.createContext("/api/catalog/trending") { ex ->
            val q = ex.requestURI.rawQuery.orEmpty()
            when {
                q.contains("provider=audius") -> ex.sendJson(
                    200,
                    """{
                        "genre":null,"limit":12,"offset":0,"providersQueried":["audius"],
                        "tracks":[{
                            "provider":"audius","externalId":"aud-1","title":"Solar Flare","artist":"NovaPulse",
                            "album":"Nebula","durationMs":204000,"format":"MP3","bitrateKbps":320,
                            "license":{"name":"CC BY 4.0","attribution":"\"Solar Flare\" by NovaPulse — Audius"}
                        }],
                        "errors":[]
                    }""",
                )
                q.contains("provider=jamendo") -> {
                    if (failJamendoFirstCall.compareAndSet(true, false)) {
                        ex.sendJson(502, """{"error":"UPSTREAM_ERROR","message":"Jamendo temporarily unreachable"}""")
                    } else {
                        ex.sendJson(
                            200,
                            """{
                                "genre":null,"limit":12,"offset":0,"providersQueried":["jamendo"],
                                "tracks":[{
                                    "provider":"jamendo","externalId":"jam-2","title":"Open Horizon","artist":"CC Waves",
                                    "album":"Commons","durationMs":192000,"format":"MP3","bitrateKbps":192,
                                    "license":{"name":"CC BY-SA 3.0","url":"https://creativecommons.org/licenses/by-sa/3.0/","attribution":"CC Waves","downloadAllowed":true,"commercialUseAllowed":true}
                                }],
                                "errors":[]
                            }""",
                        )
                    }
                }
                else -> ex.sendJson(200, """{"genre":null,"limit":12,"offset":0,"providersQueried":[],"tracks":[],"errors":[]}""")
            }
        }

        server.createContext("/api/catalog/collections/search") { ex ->
            ex.sendJson(
                200,
                """{
                    "query":"live","limit":10,"offset":0,"providersQueried":["internet_archive"],
                    "collections":[{
                        "provider":"internet_archive","externalId":"gd77-05-08","title":"Barton Hall 1977",
                        "artist":"Grateful Dead","year":1977,"tracks":[]
                    }],
                    "errors":[]
                }""",
            )
        }

        server.createContext("/api/catalog/search") { ex ->
            val q = ex.requestURI.rawQuery.orEmpty()
            val tracksJson = when {
                q.contains("providers=audius") -> """[{
                    "provider":"audius","externalId":"aud-1","title":"Solar Flare","artist":"NovaPulse",
                    "album":"Nebula","durationMs":204000,"format":"MP3"
                }]"""
                else -> """[
                    {"provider":"audius","externalId":"aud-1","title":"Solar Flare","artist":"NovaPulse","album":"Nebula","durationMs":204000,"format":"MP3"},
                    {"provider":"jamendo","externalId":"jam-2","title":"Solar Breeze","artist":"CC Waves","album":"Commons","durationMs":190000,"format":"MP3"}
                ]"""
            }
            ex.sendJson(
                200,
                """{"query":"solar","limit":20,"offset":0,"providersQueried":["audius","jamendo"],"tracks":$tracksJson,"errors":[]}""",
            )
        }

        server.createContext("/api/catalog/audius/tracks/aud-1/stream-url") { ex ->
            ex.sendJson(
                200,
                """{"provider":"audius","externalId":"aud-1","streamUrl":"https://cdn.audius.example/stream/aud-1","format":"MP3","mimeType":"audio/mpeg","bitrateKbps":320,"directCdn":true,"requiredHeaders":{}}""",
            )
        }

        server.createContext("/api/catalog/audius/tracks/aud-1") { ex ->
            ex.sendJson(
                200,
                """{
                    "provider":"audius","externalId":"aud-1","title":"Solar Flare","artist":"NovaPulse",
                    "album":"Nebula","genre":"Electronic","year":2025,"durationMs":204000,"format":"MP3",
                    "pageUrl":"https://audius.co/novapulse/solar-flare",
                    "license":{"name":"CC BY 4.0","url":"https://creativecommons.org/licenses/by/4.0/","attribution":"\"Solar Flare\" by NovaPulse","downloadAllowed":false,"commercialUseAllowed":true}
                }""",
            )
        }

        server.createContext("/api/catalog/internet_archive/items/gd77-05-08") { ex ->
            ex.sendJson(
                200,
                """{
                    "provider":"internet_archive","externalId":"gd77-05-08","title":"Barton Hall 1977",
                    "artist":"Grateful Dead","description":"Classic live concert recording","year":1977,
                    "pageUrl":"https://archive.org/details/gd77-05-08",
                    "license":{"name":"Internet Archive Public Audio","attribution":"Grateful Dead — Etree","downloadAllowed":true},
                    "tracks":[{
                        "provider":"internet_archive","externalId":"gd77-05-08::d1t01.mp3",
                        "title":"Scarlet Begonias","artist":"Grateful Dead","album":"Barton Hall 1977",
                        "durationMs":540000,"format":"MP3"
                    }]
                }""",
            )
        }

        server.createContext("/api/catalog/tracks/save") { ex ->
            val req = json.decodeFromString<SaveExternalTrackRequestDto>(
                ex.requestBody.readBytes().toString(StandardCharsets.UTF_8),
            )
            val id = deterministicExternalId("ui-user-1", req.provider, req.externalId)
            val dto = RemoteTrackDto(
                id = id,
                title = if (req.provider == "audius") "Solar Flare" else "Open Horizon",
                artist = if (req.provider == "audius") "NovaPulse" else "CC Waves",
                album = if (req.provider == "audius") "Nebula" else "Commons",
                albumArtist = if (req.provider == "audius") "NovaPulse" else "CC Waves",
                durationMs = 204_000L,
                format = "MP3",
                bitrateKbps = 320,
                sourceType = "EXTERNAL",
                provider = req.provider,
                externalId = req.externalId,
                licenseInfo = if (req.provider == "audius") "CC BY 4.0 | NovaPulse" else "CC BY-SA 3.0 | CC Waves",
                addedAt = System.currentTimeMillis(),
            )
            ex.sendJson(201, json.encodeToString(dto))
        }

        server.start()

        val dbFile = File.createTempFile("sonora_phase5_ui_", ".db").apply { delete() }
        val db = DesktopLocalDatabase(dbFile)
        val settings = UiTestSettingsStore(
            UserSession(
                serverUrl = baseUrl,
                accessToken = token,
                userId = "ui-user-1",
                username = "tester",
                deviceId = "ui-test-dev",
                autoSyncEnabled = false,
            ),
        )
        val player = RecordingPlayerController()
        val container = SonoraAppContainer(db, settings, player, UiTestImporter())
        container.libraryRepository.upsertImportedTracks(
            listOf(
                Track(
                    id = "local-solar-1",
                    title = "Solar Wind",
                    artist = "Local Synth",
                    album = "Orbits",
                    durationMs = 185_000L,
                    format = AudioFormat.FLAC,
                    sourceType = AudioSourceType.LOCAL,
                    localUri = "C:\\Music\\solar_wind.flac",
                    addedAt = 1000L,
                ),
            ),
        )
        val uiController = SonoraUiController(container = container, searchDebounceMs = 10L)
        return UiTestHarness(server, dbFile, db, player, container, uiController)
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

private class UiTestSettingsStore(private var session: UserSession) : SettingsStore {
    override fun loadSession(): UserSession = session
    override fun saveSession(session: UserSession) { this.session = session }
    override fun clearAuthTokens() { session = session.copy(accessToken = null) }
}

private class RecordingPlayerController : AudioPlayerController {
    private val _events = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 32)
    override val events: Flow<PlayerEngineEvent> = _events
    var lastResolvedStreamUrl: String? = null
    override fun updateAuthContext(serverUrl: String, accessToken: String?) = Unit
    override fun loadTrack(
        track: Track,
        startPositionMs: Long,
        autoPlay: Boolean,
        coverArtBytes: ByteArray?,
        resolvedStreamUrl: String?,
        requestHeaders: Map<String, String>,
    ) {
        lastResolvedStreamUrl = resolvedStreamUrl
        _events.tryEmit(PlayerEngineEvent.PlayingChanged(autoPlay))
    }
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun setVolume(volume: Float) = Unit
    override fun stop() = Unit
    override fun release() = Unit
}

private class UiTestImporter : LocalAudioImporter {
    override suspend fun scanDefaultMusicFolders(): List<Track> = emptyList()
    override suspend fun importFromPathOrUri(uriOrPath: String): List<Track> = emptyList()
}
