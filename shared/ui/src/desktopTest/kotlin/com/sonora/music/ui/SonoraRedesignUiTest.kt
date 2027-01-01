package com.sonora.music.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runSkikoComposeUiTest
import com.sonora.music.core.di.SonoraAppContainer
import com.sonora.music.core.library.LocalAudioImporter
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
import com.sonora.music.core.player.AudioPlayerController
import com.sonora.music.core.player.PlayerEngineEvent
import com.sonora.music.core.storage.DesktopLocalDatabase
import com.sonora.music.core.storage.DesktopSettingsStore
import com.sonora.music.core.storage.SettingsStore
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
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SonoraRedesignUiTest {

    @Test
    fun discoverHidesMisleadingZeroCountsAndShowsEditorialSpotlight() {
        val harness = createDeterministicHarness(includeLocalTrack = false)
        try {
            runBlocking {
                harness.uiController.loadDiscoverSections(forceRefresh = true)
                awaitCondition {
                    val d = harness.uiController.uiState.value.discover
                    d.audiusTrending.items.isNotEmpty() &&
                        d.jamendoPopular.items.isNotEmpty() &&
                        d.archiveCollections.items.isNotEmpty()
                }
            }

            runSkikoComposeUiTest(size = Size(1668f, 855f)) {
                setContent {
                    SonoraApp(
                        uiController = harness.uiController,
                        callbacks = PlatformUiCallbacks(isDesktop = true),
                    )
                }
                waitForIdle()

                onNodeWithText("Discover").assertIsDisplayed()
                // Must NEVER show the confusing "0 songs · 0 albums · 0 playlists" when online catalog is loaded
                onNodeWithText("0 songs · 0 albums · 0 playlists").assertDoesNotExist()
                // Editorial featured spotlight & quick shortcuts
                onNodeWithText("Play Now").assertIsDisplayed()
                onNodeWithText("Details").assertIsDisplayed()
                onAllNodesWithText("Liked Songs").onFirst().assertIsDisplayed()
                onAllNodesWithText("Recently Played").onFirst().assertIsDisplayed()
                onAllNodesWithText("Recently Added").onFirst().assertIsDisplayed()
                onAllNodesWithText("Your Playlists").onFirst().assertIsDisplayed()
                onNodeWithText("Audius Trending").assertIsDisplayed()
            }
        } finally {
            harness.close()
        }
    }

    @Test
    fun responsiveDesktopViewportsRenderDiscoverSearchLibraryAndNowPlaying() {
        val viewports = listOf(
            1280 to 720,
            1440 to 900,
            1668 to 855,
            1920 to 1080,
        )
        for ((w, h) in viewports) {
            val harness = createDeterministicHarness(includeLocalTrack = true)
            try {
                runBlocking {
                    harness.uiController.loadDiscoverSections(forceRefresh = true)
                    awaitCondition {
                        val d = harness.uiController.uiState.value.discover
                        d.audiusTrending.items.isNotEmpty() && d.jamendoPopular.items.isNotEmpty()
                    }
                    val firstOnline = harness.uiController.uiState.value.discover.audiusTrending.items.first()
                    harness.container.playbackCoordinator.playSingleTrack(firstOnline)
                    awaitCondition { harness.player.lastResolvedStreamUrl != null }
                    harness.player.emitProgress(68_000L, 214_000L)
                }

                runSkikoComposeUiTest(size = Size(w.toFloat(), h.toFloat())) {
                    setContent {
                        SonoraApp(
                            uiController = harness.uiController,
                            callbacks = PlatformUiCallbacks(isDesktop = true),
                        )
                    }
                    waitForIdle()

                    // 1. Discover + Sidebar + Bottom Player
                    onNodeWithText("Sonora").assertIsDisplayed()
                    onNodeWithText("Discover").assertIsDisplayed()
                    onNodeWithText("Play Now").assertIsDisplayed()

                    // 2. Search screen -> Spotify-style Top Result + Best Matches split on wide desktop
                    harness.uiController.navigateTo(NavRoute.Search)
                    harness.uiController.updateSearchQuery("midnight")
                    runBlocking {
                        awaitCondition {
                            !harness.uiController.uiState.value.isSearchingOnline &&
                                harness.uiController.uiState.value.onlineSearchTracks.isNotEmpty()
                        }
                    }
                    waitForIdle()
                    onNodeWithText("Top Result").assertIsDisplayed()
                    onNodeWithText("Best Matches").assertIsDisplayed()

                    // 3. Library screen -> Desktop table column headers
                    harness.uiController.selectLibraryTab(LibraryTab.SONGS)
                    harness.uiController.navigateTo(NavRoute.Library)
                    waitForIdle()
                    onAllNodesWithText("Your Library").onFirst().assertIsDisplayed()
                    onNodeWithText("TITLE").assertIsDisplayed()
                    onNodeWithText("ALBUM").assertIsDisplayed()
                    onNodeWithText("TIME").assertIsDisplayed()

                    // 4. Full-screen Now Playing
                    harness.uiController.setNowPlayingExpanded(true)
                    waitForIdle()
                    onNodeWithText("STREAMING FROM AUDIUS").assertIsDisplayed()
                    onNodeWithContentDescription("Minimize").performClick()
                    waitForIdle()
                }
            } finally {
                harness.close()
            }
        }
    }

    @Test
    fun searchScreenGroupsOtherVersionsAndSimilarSongsHonestlyWhenNoExactMatchExists() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${server.address.port}"
        server.createContext("/api/catalog/search") { ex ->
            ex.sendJson(
                200,
                """{
                    "query":"obscure song artist",
                    "limit":20,"offset":0,"providersQueried":["audius","jamendo"],
                    "exactMatchFound":false,
                    "tracks":[
                        {"provider":"audius","externalId":"c1","title":"Obscure Song (Acoustic Cover)","artist":"Fan Singer","durationMs":210000,"format":"MP3","recordingVersion":"COVER","matchTier":"OTHER_VERSION","relevanceScore":58.0},
                        {"provider":"jamendo","externalId":"s1","title":"Obscure Mood","artist":"Stock Band","durationMs":160000,"format":"MP3","recordingVersion":"INSTRUMENTAL","vocalType":"INSTRUMENTAL","matchTier":"SIMILAR","relevanceScore":42.0}
                    ],
                    "errors":[]
                }""",
            )
        }
        server.createContext("/api/catalog/collections/search") { ex ->
            ex.sendJson(200, """{"query":"obscure","limit":8,"offset":0,"providersQueried":[],"collections":[],"errors":[]}""")
        }
        server.start()
        val dbFile = File.createTempFile("sonora_grouped_search_", ".db").apply { delete() }
        val db = DesktopLocalDatabase(dbFile)
        val container = SonoraAppContainer(
            db,
            ReadOnlySessionStore(UserSession(serverUrl = baseUrl, accessToken = "jwt", userId = "u1", deviceId = "d1", autoSyncEnabled = false)),
            VisualRecordingPlayerController(),
            EmptyVisualImporter(),
        )
        val controller = SonoraUiController(container = container, searchDebounceMs = 10L)
        try {
            controller.navigateTo(NavRoute.Search)
            controller.updateSearchQuery("obscure song artist")
            runBlocking {
                awaitCondition { !controller.uiState.value.isSearchingOnline && controller.uiState.value.onlineSearchTracks.size == 2 }
            }
            runSkikoComposeUiTest(size = Size(1440f, 900f)) {
                setContent {
                    SonoraApp(uiController = controller, callbacks = PlatformUiCallbacks(isDesktop = true))
                }
                waitForIdle()
                onNodeWithText("Top Result").assertDoesNotExist()
                onNodeWithText("No exact match found across available providers — showing alternate versions or similar songs.").assertIsDisplayed()
                onNodeWithText("Other Versions").assertIsDisplayed()
                onNodeWithText("Similar Songs").assertIsDisplayed()
                onNodeWithText("Cover").assertIsDisplayed()
                onNodeWithText("Instrumental").assertIsDisplayed()
            }
        } finally {
            container.shutdown()
            db.close()
            server.stop(0)
            dbFile.delete()
            File(dbFile.absolutePath + "-wal").delete()
            File(dbFile.absolutePath + "-shm").delete()
        }
    }

    @Test
    fun mobileAndroidViewportPreservesOneHandedNavigationAndControls() {
        val harness = createDeterministicHarness(includeLocalTrack = true)
        try {
            runBlocking {
                harness.uiController.loadDiscoverSections(forceRefresh = true)
                awaitCondition { harness.uiController.uiState.value.discover.audiusTrending.items.isNotEmpty() }
                val firstOnline = harness.uiController.uiState.value.discover.audiusTrending.items.first()
                harness.container.playbackCoordinator.playSingleTrack(firstOnline)
                awaitCondition { harness.player.lastResolvedStreamUrl != null }
            }

            runSkikoComposeUiTest(size = Size(412f, 915f)) {
                setContent {
                    SonoraApp(
                        uiController = harness.uiController,
                        callbacks = PlatformUiCallbacks(isDesktop = false),
                    )
                }
                waitForIdle()

                onNodeWithText("Discover").assertIsDisplayed()
                onNodeWithText("Play").assertIsDisplayed()

                onNodeWithContentDescription("Search", useUnmergedTree = true).performClick()
                waitForIdle()
                onNodeWithText("All").assertIsDisplayed()
                onNodeWithText("My Library").assertIsDisplayed()

                onNodeWithContentDescription("Library", useUnmergedTree = true).performClick()
                waitForIdle()
                onNodeWithText("Your Library").assertIsDisplayed()
                onNodeWithText("All Songs").assertIsDisplayed()

                harness.uiController.setNowPlayingExpanded(true)
                waitForIdle()
                onNodeWithText("STREAMING FROM AUDIUS").assertIsDisplayed()
            }
        } finally {
            harness.close()
        }
    }

    /**
     * Opt-in live visual screenshot generator for multi-resolution UI review.
     * Runs only when SONORA_CAPTURE_UI_DIR env var is set; reads existing desktop session
     * in read-only mode (temp SQLite DB, autoSyncEnabled = false) against the live local backend.
     */
    @Test
    fun captureLiveVisualVerificationScreenshots() {
        val outDirPath = System.getenv("SONORA_CAPTURE_UI_DIR")?.takeIf { it.isNotBlank() } ?: return
        val outDir = File(outDirPath).apply { mkdirs() }

        val realSession = DesktopSettingsStore().loadSession().copy(autoSyncEnabled = false)
        assertTrue(
            !realSession.accessToken.isNullOrBlank(),
            "Expected active desktop session in settings.json for live visual verification",
        )

        val dbFile = File.createTempFile("sonora_visual_capture_", ".db").apply { delete() }
        val db = DesktopLocalDatabase(dbFile)
        val settings = ReadOnlySessionStore(realSession)
        val player = VisualRecordingPlayerController()
        val container = SonoraAppContainer(db, settings, player, EmptyVisualImporter())
        val controller = SonoraUiController(container = container, searchDebounceMs = 20L)

        try {
            runBlocking {
                // Fetch real live Discover shelves from http://localhost:8080
                controller.loadDiscoverSections(forceRefresh = true)
                awaitCondition(timeoutMs = 25_000L) {
                    val d = controller.uiState.value.discover
                    d.audiusTrending.loadedOnce && !d.audiusTrending.isLoading &&
                        d.jamendoPopular.loadedOnce && !d.jamendoPopular.isLoading &&
                        d.archiveCollections.loadedOnce && !d.archiveCollections.isLoading
                }

                val discover = controller.uiState.value.discover
                val realTracks = (discover.audiusTrending.items.take(4) + discover.jamendoPopular.items.take(4))
                assertTrue(realTracks.isNotEmpty(), "Expected live provider tracks from backend")

                // Populate temp local DB strictly with real fetched tracks + a realistic playlist so Library & Sidebar look authentic
                val libraryTracks = realTracks.mapIndexed { idx, t ->
                    t.copy(isLiked = idx % 2 == 0, addedAt = System.currentTimeMillis() - idx * 60_000L)
                }
                container.libraryRepository.upsertImportedTracks(libraryTracks)
                val pl1 = container.libraryRepository.createPlaylist("Late Night Focus", "Curated streaming favorites")
                val pl2 = container.libraryRepository.createPlaylist("Weekend Discovery", "Audius & Jamendo picks")
                libraryTracks.take(4).forEach { container.libraryRepository.addTrackToPlaylist(pl1.id, it.id) }
                libraryTracks.drop(2).take(4).forEach { container.libraryRepository.addTrackToPlaylist(pl2.id, it.id) }

                // Start playing the first real track (resolved through live backend) and simulate mid-song progress
                val activeTrack = libraryTracks.first()
                container.playbackCoordinator.playTracks(libraryTracks, startIndex = 0)
                awaitCondition(timeoutMs = 15_000L) {
                    container.playbackCoordinator.snapshot.value.currentTrack != null
                }
                player.emitProgress(
                    positionMs = (activeTrack.durationMs.coerceAtLeast(180_000L) * 0.38).toLong(),
                    durationMs = activeTrack.durationMs.coerceAtLeast(180_000L),
                )
            }

            fun captureAt(
                filename: String,
                width: Int,
                height: Int,
                isDesktop: Boolean,
                prepare: () -> Unit,
            ) {
                prepare()
                runSkikoComposeUiTest(size = Size(width.toFloat(), height.toFloat())) {
                    setContent {
                        SonoraApp(
                            uiController = controller,
                            callbacks = PlatformUiCallbacks(isDesktop = isDesktop),
                        )
                    }
                    // Allow async remote artwork fetches & decoding to complete before snapping
                    waitForIdle()
                    Thread.sleep(2_500L)
                    mainClock.advanceTimeBy(1_000L)
                    waitForIdle()
                    val skiaBitmap = captureToImage().asSkiaBitmap()
                    val pngBytes = Image.makeFromBitmap(skiaBitmap)
                        .encodeToData(EncodedImageFormat.PNG)!!.bytes
                    File(outDir, filename).writeBytes(pngBytes)
                }
            }

            // 1. Home across all 4 required desktop viewports
            captureAt("home_1668x855.png", 1668, 855, true) {
                controller.setNowPlayingExpanded(false)
                controller.navigateTo(NavRoute.Home)
            }
            captureAt("home_1920x1080.png", 1920, 1080, true) {
                controller.setNowPlayingExpanded(false)
                controller.navigateTo(NavRoute.Home)
            }
            captureAt("home_1440x900.png", 1440, 900, true) {
                controller.setNowPlayingExpanded(false)
                controller.navigateTo(NavRoute.Home)
            }
            captureAt("home_1280x720.png", 1280, 720, true) {
                controller.setNowPlayingExpanded(false)
                controller.navigateTo(NavRoute.Home)
            }

            // 2. Search screen with real live query results (comparing directly with original before_redesign.png!)
            runBlocking {
                controller.selectSearchSourceFilter(SearchSourceFilter.ALL)
                controller.updateSearchQuery("chill")
                awaitCondition(timeoutMs = 20_000L) {
                    !controller.uiState.value.isSearchingOnline &&
                        controller.uiState.value.onlineSearchTracks.isNotEmpty()
                }
            }
            captureAt("search_1668x855.png", 1668, 855, true) {
                controller.setNowPlayingExpanded(false)
                controller.navigateTo(NavRoute.Search)
            }

            // 3. Library screen (Songs table view)
            captureAt("library_1668x855.png", 1668, 855, true) {
                controller.setNowPlayingExpanded(false)
                controller.selectLibraryTab(LibraryTab.SONGS)
                controller.navigateTo(NavRoute.Library)
            }

            // 4. Full-screen Now Playing
            captureAt("now_playing_1668x855.png", 1668, 855, true) {
                controller.setNowPlayingExpanded(true)
            }

            // 5. Android Mobile viewport (412 x 915) — Home, Search & Now Playing
            captureAt("mobile_home_412x915.png", 412, 915, false) {
                controller.setNowPlayingExpanded(false)
                controller.navigateTo(NavRoute.Home)
            }
            captureAt("mobile_search_412x915.png", 412, 915, false) {
                controller.setNowPlayingExpanded(false)
                controller.navigateTo(NavRoute.Search)
            }
            captureAt("mobile_now_playing_412x915.png", 412, 915, false) {
                controller.setNowPlayingExpanded(true)
            }
        } finally {
            container.shutdown()
            db.close()
            dbFile.delete()
            File(dbFile.absolutePath + "-wal").delete()
            File(dbFile.absolutePath + "-shm").delete()
        }
    }

    private suspend fun awaitCondition(timeoutMs: Long = 8_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            delay(30L)
        }
        assertTrue(predicate(), "Timed out waiting for condition after ${timeoutMs}ms")
    }

    private data class DeterministicHarness(
        val server: HttpServer,
        val dbFile: File,
        val db: DesktopLocalDatabase,
        val player: VisualRecordingPlayerController,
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

    private fun createDeterministicHarness(includeLocalTrack: Boolean): DeterministicHarness {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val baseUrl = "http://127.0.0.1:${server.address.port}"

        server.createContext("/api/catalog/trending") { ex ->
            val q = ex.requestURI.rawQuery.orEmpty()
            val provider = if (q.contains("provider=jamendo")) "jamendo" else "audius"
            val tracks = (1..6).joinToString(",") { idx ->
                """{
                    "provider":"$provider","externalId":"$provider-$idx",
                    "title":"Midnight Echo $idx","artist":"Artist $idx",
                    "album":"Nocturne $idx","durationMs":214000,"format":"MP3","bitrateKbps":320,
                    "license":{"name":"CC BY 4.0","attribution":"Artist $idx — $provider"}
                }"""
            }
            ex.sendJson(
                200,
                """{"genre":null,"limit":12,"offset":0,"providersQueried":["$provider"],"tracks":[$tracks],"errors":[]}""",
            )
        }

        server.createContext("/api/catalog/collections/search") { ex ->
            val cols = (1..4).joinToString(",") { idx ->
                """{"provider":"internet_archive","externalId":"arch-$idx","title":"Live Session 197$idx","artist":"Archive Ensemble","year":197$idx,"tracks":[]}"""
            }
            ex.sendJson(
                200,
                """{"query":"live","limit":10,"offset":0,"providersQueried":["internet_archive"],"collections":[$cols],"errors":[]}""",
            )
        }

        server.createContext("/api/catalog/search") { ex ->
            val tracks = (1..5).joinToString(",") { idx ->
                val p = if (idx % 2 == 1) "audius" else "jamendo"
                """{"provider":"$p","externalId":"sr-$idx","title":"Midnight Horizon $idx","artist":"Artist $idx","album":"Afterglow","durationMs":205000,"format":"MP3","recordingVersion":"ORIGINAL","matchTier":"BEST_MATCH","relevanceScore":84.0}"""
            }
            ex.sendJson(
                200,
                """{"query":"midnight","limit":20,"offset":0,"providersQueried":["audius","jamendo"],"tracks":[$tracks],"errors":[],"exactMatchFound":true}""",
            )
        }

        server.createContext("/api/catalog/audius/tracks/audius-1/stream-url") { ex ->
            ex.sendJson(
                200,
                """{"provider":"audius","externalId":"audius-1","streamUrl":"https://cdn.audius.example/stream/audius-1","format":"MP3","mimeType":"audio/mpeg","bitrateKbps":320,"directCdn":true,"requiredHeaders":{}}""",
            )
        }

        server.start()

        val dbFile = File.createTempFile("sonora_redesign_ui_", ".db").apply { delete() }
        val db = DesktopLocalDatabase(dbFile)
        val settings = ReadOnlySessionStore(
            UserSession(
                serverUrl = baseUrl,
                accessToken = "redesign-test-jwt",
                userId = "u-redesign",
                username = "tester",
                deviceId = "dev-redesign",
                autoSyncEnabled = false,
            ),
        )
        val player = VisualRecordingPlayerController()
        val container = SonoraAppContainer(db, settings, player, EmptyVisualImporter())
        if (includeLocalTrack) {
            container.libraryRepository.upsertImportedTracks(
                listOf(
                    Track(
                        id = "local-midnight-1",
                        title = "Midnight Drift",
                        artist = "Local Synth",
                        album = "Analog Dreams",
                        durationMs = 228_000L,
                        format = AudioFormat.FLAC,
                        sourceType = AudioSourceType.LOCAL,
                        localUri = "C:\\Music\\midnight_drift.flac",
                        addedAt = 1_000L,
                    ),
                ),
            )
        }
        val uiController = SonoraUiController(container = container, searchDebounceMs = 10L)
        return DeterministicHarness(server, dbFile, db, player, container, uiController)
    }

    private fun HttpExchange.sendJson(status: Int, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        responseHeaders.add("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }
}

private class ReadOnlySessionStore(private var session: UserSession) : SettingsStore {
    override fun loadSession(): UserSession = session
    override fun saveSession(session: UserSession) { this.session = session }
    override fun clearAuthTokens() { session = session.copy(accessToken = null) }
}

private class VisualRecordingPlayerController : AudioPlayerController {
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
        _events.tryEmit(PlayerEngineEvent.BufferingChanged(false))
        _events.tryEmit(PlayerEngineEvent.PlayingChanged(autoPlay))
    }
    fun emitProgress(positionMs: Long, durationMs: Long) {
        _events.tryEmit(PlayerEngineEvent.BufferingChanged(false))
        _events.tryEmit(PlayerEngineEvent.PositionUpdate(positionMs, durationMs))
        _events.tryEmit(PlayerEngineEvent.PlayingChanged(true))
    }
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun setVolume(volume: Float) = Unit
    override fun stop() = Unit
    override fun release() = Unit
}

private class EmptyVisualImporter : LocalAudioImporter {
    override suspend fun scanDefaultMusicFolders(): List<Track> = emptyList()
    override suspend fun importFromPathOrUri(uriOrPath: String): List<Track> = emptyList()
}
