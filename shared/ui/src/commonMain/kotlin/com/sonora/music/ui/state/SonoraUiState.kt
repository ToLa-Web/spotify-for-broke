package com.sonora.music.ui.state

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.sonora.music.core.di.SonoraAppContainer
import com.sonora.music.core.library.SearchEngine
import com.sonora.music.core.model.CatalogProviderError
import com.sonora.music.core.model.CombinedSearchResults
import com.sonora.music.core.model.ExternalCatalogCollection
import com.sonora.music.core.model.ExternalCatalogTrack
import com.sonora.music.core.model.LibrarySortOrder
import com.sonora.music.core.model.MusicProviderId
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.SearchResults
import com.sonora.music.core.model.Track
import com.sonora.music.ui.platform.decodeImageBitmap
import com.sonora.music.ui.platform.extractDominantColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface NavRoute {
    data object Home : NavRoute
    data object Search : NavRoute
    data object Library : NavRoute
    data object SettingsSync : NavRoute
    data object LikedSongs : NavRoute
    data object RecentlyPlayed : NavRoute
    data object RecentlyAdded : NavRoute
    data class AlbumDetail(val albumId: String) : NavRoute
    data class ArtistDetail(val artistId: String) : NavRoute
    data class PlaylistDetail(val playlistId: String) : NavRoute
    data class TrackDetail(val track: Track) : NavRoute
    data class OnlineCollectionDetail(
        val provider: String,
        val externalId: String,
        val previewTitle: String = "",
        val previewArtist: String = "",
        val previewArtworkUrl: String? = null,
    ) : NavRoute
}

enum class LibraryTab(val label: String) {
    SONGS("All Songs"),
    LOCAL("Local"),
    ONLINE("Online"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    PLAYLISTS("Playlists"),
    LIKED("Liked"),
}

enum class SearchSourceFilter(
    val label: String,
    val providerId: String? = null,
) {
    ALL("All"),
    MY_LIBRARY("My Library"),
    AUDIUS("Audius", MusicProviderId.AUDIUS.id),
    JAMENDO("Jamendo", MusicProviderId.JAMENDO.id),
    INTERNET_ARCHIVE("Internet Archive", MusicProviderId.INTERNET_ARCHIVE.id),
}

data class PlatformUiCallbacks(
    val isDesktop: Boolean = false,
    val onImportFilesOrFolder: () -> Unit = {},
    val onScanDefaultLibrary: () -> Unit = {},
    val onUploadTrackToServer: ((Track) -> Unit)? = null,
)

data class CachedArtwork(
    val bitmap: ImageBitmap?,
    val dominantColor: Color?,
)

data class DiscoverSectionState<T>(
    val items: List<T> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val nextOffset: Int = 0,
    val hasMore: Boolean = false,
    val error: String? = null,
    val loadMoreError: String? = null,
    val loadedOnce: Boolean = false,
)

data class DiscoverUiState(
    val isRefreshing: Boolean = false,
    val audiusTrending: DiscoverSectionState<Track> = DiscoverSectionState(),
    val jamendoPopular: DiscoverSectionState<Track> = DiscoverSectionState(),
    val archiveCollections: DiscoverSectionState<ExternalCatalogCollection> = DiscoverSectionState(),
)

data class OnlineCollectionDetailState(
    val key: String = "",
    val isLoading: Boolean = false,
    val collection: ExternalCatalogCollection? = null,
    val tracks: List<Track> = emptyList(),
    val error: String? = null,
)

data class TrackDetailState(
    val key: String = "",
    val isLoading: Boolean = false,
    val details: ExternalCatalogTrack? = null,
    val error: String? = null,
)

data class UiNavigationState(
    val route: NavRoute = NavRoute.Home,
    val backStack: List<NavRoute> = emptyList(),
    val libraryTab: LibraryTab = LibraryTab.SONGS,
    val sortOrder: LibrarySortOrder = LibrarySortOrder.RECENTLY_ADDED,
    val searchQuery: String = "",
    val searchSourceFilter: SearchSourceFilter = SearchSourceFilter.ALL,
    val searchResults: SearchResults = SearchResults(),
    val onlineSearchTracks: List<Track> = emptyList(),
    val onlineSearchCollections: List<ExternalCatalogCollection> = emptyList(),
    val searchProviderErrors: List<CatalogProviderError> = emptyList(),
    val isSearchingOnline: Boolean = false,
    val searchExactMatchFound: Boolean = false,
    val searchOffset: Int = 0,
    val hasMoreSearchResults: Boolean = false,
    val isLoadingMoreSearch: Boolean = false,
    val loadMoreSearchError: String? = null,
    val discover: DiscoverUiState = DiscoverUiState(),
    val onlineCollectionDetail: OnlineCollectionDetailState = OnlineCollectionDetailState(),
    val trackDetail: TrackDetailState = TrackDetailState(),
    val isNowPlayingExpanded: Boolean = false,
    val isQueueVisible: Boolean = false,
    val trackOptionsTarget: Track? = null,
    val trackOptionsPlaylistId: String? = null,
    val addToPlaylistTarget: Track? = null,
    val createPlaylistDialogOpen: Boolean = false,
    val renamePlaylistTarget: Playlist? = null,
    val snackbarMessage: String? = null,
    val isImporting: Boolean = false,
)

class SonoraUiController(
    val container: SonoraAppContainer,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val searchDebounceMs: Long = 320L,
) {
    private val _uiState = MutableStateFlow(UiNavigationState())
    val uiState: StateFlow<UiNavigationState> = _uiState.asStateFlow()

    private val artCacheMutex = Mutex()
    private val artCache = LinkedHashMap<String, CachedArtwork>(80, 0.75f, true)

    private var discoverJob: Job? = null
    private val discoverLoadMoreJobs = mutableMapOf<MusicProviderId, Job>()
    private var searchJob: Job? = null
    private var searchLoadMoreJob: Job? = null
    private var collectionDetailJob: Job? = null
    private var trackDetailJob: Job? = null

    init {
        observeLibraryChangesForReconciliation()
    }

    private fun observeLibraryChangesForReconciliation() {
        scope.launch {
            container.libraryRepository.tracks.collect { libraryTracks ->
                val byId = libraryTracks.associateBy { it.id }
                val byExternalKey = libraryTracks.mapNotNull { t ->
                    val prov = t.effectiveProviderId
                    val extId = t.externalId
                    if (prov != null && !extId.isNullOrBlank()) (prov to extId) to t else null
                }.toMap()

                fun reconcile(track: Track): Track {
                    val saved = byId[track.id] ?: run {
                        val prov = track.effectiveProviderId
                        val extId = track.externalId
                        if (prov != null && !extId.isNullOrBlank()) byExternalKey[prov to extId] else null
                    } ?: return track
                    return saved.copy(
                        recordingVersion = if (track.recordingVersion != com.sonora.music.core.model.RecordingVersion.UNKNOWN) track.recordingVersion else saved.recordingVersion,
                        vocalType = if (track.vocalType != com.sonora.music.core.model.VocalType.UNKNOWN) track.vocalType else saved.vocalType,
                        matchTier = track.matchTier,
                        relevanceScore = track.relevanceScore,
                        matchReason = track.matchReason ?: saved.matchReason,
                        isCollectionItem = track.isCollectionItem,
                    )
                }

                _uiState.update { state ->
                    val currentRoute = state.route
                    val updatedRoute = if (currentRoute is NavRoute.TrackDetail) {
                        currentRoute.copy(track = reconcile(currentRoute.track))
                    } else {
                        currentRoute
                    }
                    val updatedLocalSearch = if (state.searchQuery.isNotBlank() &&
                        (state.searchSourceFilter == SearchSourceFilter.ALL || state.searchSourceFilter == SearchSourceFilter.MY_LIBRARY)
                    ) {
                        SearchEngine.search(
                            query = state.searchQuery,
                            tracks = libraryTracks,
                            albums = container.libraryRepository.albums.value,
                            artists = container.libraryRepository.artists.value,
                            playlists = container.libraryRepository.playlists.value,
                        )
                    } else {
                        state.searchResults
                    }

                    state.copy(
                        route = updatedRoute,
                        searchResults = updatedLocalSearch,
                        onlineSearchTracks = state.onlineSearchTracks.map(::reconcile),
                        discover = state.discover.copy(
                            audiusTrending = state.discover.audiusTrending.copy(
                                items = state.discover.audiusTrending.items.map(::reconcile),
                            ),
                            jamendoPopular = state.discover.jamendoPopular.copy(
                                items = state.discover.jamendoPopular.items.map(::reconcile),
                            ),
                        ),
                        onlineCollectionDetail = state.onlineCollectionDetail.copy(
                            tracks = state.onlineCollectionDetail.tracks.map(::reconcile),
                        ),
                        trackOptionsTarget = state.trackOptionsTarget?.let(::reconcile),
                    )
                }
            }
        }
    }

    fun navigateTo(route: NavRoute, clearBackStack: Boolean = false) {
        _uiState.update { current ->
            if (current.route == route) return@update current
            current.copy(
                route = route,
                backStack = if (clearBackStack) emptyList() else (current.backStack + current.route).takeLast(16),
                isNowPlayingExpanded = false,
            )
        }
        when (route) {
            is NavRoute.OnlineCollectionDetail -> loadOnlineCollectionDetail(route.provider, route.externalId)
            is NavRoute.TrackDetail -> loadTrackDetailsIfExternal(route.track)
            else -> Unit
        }
    }

    fun navigateBack(): Boolean {
        val current = _uiState.value
        if (current.isNowPlayingExpanded) {
            _uiState.update { it.copy(isNowPlayingExpanded = false) }
            return true
        }
        if (current.isQueueVisible) {
            _uiState.update { it.copy(isQueueVisible = false) }
            return true
        }
        if (current.backStack.isEmpty()) return false
        val previous = current.backStack.last()
        _uiState.update {
            it.copy(
                route = previous,
                backStack = it.backStack.dropLast(1),
            )
        }
        return true
    }

    fun selectLibraryTab(tab: LibraryTab) {
        _uiState.update { it.copy(libraryTab = tab) }
    }

    fun setSortOrder(order: LibrarySortOrder) {
        _uiState.update { it.copy(sortOrder = order) }
    }

    // -------------------------------------------------------------------------
    // Discover / Home online sections
    // -------------------------------------------------------------------------

    fun loadDiscoverSections(forceRefresh: Boolean = false) {
        val session = container.syncEngine.session.value
        if (!session.isAuthenticated) {
            _uiState.update {
                it.copy(
                    discover = DiscoverUiState(
                        isRefreshing = false,
                        audiusTrending = DiscoverSectionState(loadedOnce = true),
                        jamendoPopular = DiscoverSectionState(loadedOnce = true),
                        archiveCollections = DiscoverSectionState(loadedOnce = true),
                    ),
                )
            }
            return
        }

        val currentDiscover = _uiState.value.discover
        val alreadyLoaded = currentDiscover.audiusTrending.loadedOnce &&
            currentDiscover.jamendoPopular.loadedOnce &&
            currentDiscover.archiveCollections.loadedOnce
        if (!forceRefresh && alreadyLoaded) return

        discoverJob?.cancel()
        discoverLoadMoreJobs.values.forEach { it.cancel() }
        discoverLoadMoreJobs.clear()
        discoverJob = scope.launch {
            _uiState.update { state ->
                state.copy(
                    discover = state.discover.copy(
                        isRefreshing = forceRefresh,
                        audiusTrending = state.discover.audiusTrending.copy(isLoading = true, isLoadingMore = false, error = null, loadMoreError = null),
                        jamendoPopular = state.discover.jamendoPopular.copy(isLoading = true, isLoadingMore = false, error = null, loadMoreError = null),
                        archiveCollections = state.discover.archiveCollections.copy(isLoading = true, isLoadingMore = false, error = null, loadMoreError = null),
                    ),
                )
            }

            val audiusDeferred = async {
                container.catalogRepository.getTrendingTracks(
                    providers = listOf(MusicProviderId.AUDIUS.id),
                    limit = DISCOVER_TRACK_PAGE_SIZE,
                    offset = 0,
                    forceRefresh = forceRefresh,
                )
            }
            val jamendoDeferred = async {
                container.catalogRepository.getTrendingTracks(
                    providers = listOf(MusicProviderId.JAMENDO.id),
                    limit = DISCOVER_TRACK_PAGE_SIZE,
                    offset = 0,
                    forceRefresh = forceRefresh,
                )
            }
            val archiveDeferred = async {
                container.catalogRepository.searchCollections(
                    query = DEFAULT_ARCHIVE_DISCOVERY_QUERY,
                    providers = listOf(MusicProviderId.INTERNET_ARCHIVE.id),
                    limit = DISCOVER_COLLECTION_PAGE_SIZE,
                    offset = 0,
                    forceRefresh = forceRefresh,
                )
            }

            val audiusRes = audiusDeferred.await()
            val jamendoRes = jamendoDeferred.await()
            val archiveRes = archiveDeferred.await()

            _uiState.update { state ->
                state.copy(
                    discover = DiscoverUiState(
                        isRefreshing = false,
                        audiusTrending = audiusRes.fold(
                            onSuccess = { page ->
                                val unique = deduplicateTracks(page.tracks)
                                DiscoverSectionState(
                                    items = unique,
                                    isLoading = false,
                                    nextOffset = DISCOVER_TRACK_PAGE_SIZE,
                                    hasMore = page.tracks.size >= DISCOVER_TRACK_PAGE_SIZE / 2,
                                    error = page.errors.firstOrNull()?.message,
                                    loadedOnce = true,
                                )
                            },
                            onFailure = { err ->
                                state.discover.audiusTrending.copy(
                                    isLoading = false,
                                    error = err.message ?: "Audius is currently unavailable",
                                    loadedOnce = true,
                                )
                            },
                        ),
                        jamendoPopular = jamendoRes.fold(
                            onSuccess = { page ->
                                val unique = deduplicateTracks(page.tracks)
                                DiscoverSectionState(
                                    items = unique,
                                    isLoading = false,
                                    nextOffset = DISCOVER_TRACK_PAGE_SIZE,
                                    hasMore = page.tracks.size >= DISCOVER_TRACK_PAGE_SIZE / 2,
                                    error = page.errors.firstOrNull()?.message,
                                    loadedOnce = true,
                                )
                            },
                            onFailure = { err ->
                                state.discover.jamendoPopular.copy(
                                    isLoading = false,
                                    error = err.message ?: "Jamendo is currently unavailable",
                                    loadedOnce = true,
                                )
                            },
                        ),
                        archiveCollections = archiveRes.fold(
                            onSuccess = { page ->
                                val unique = deduplicateCollections(page.collections)
                                DiscoverSectionState(
                                    items = unique,
                                    isLoading = false,
                                    nextOffset = DISCOVER_COLLECTION_PAGE_SIZE,
                                    hasMore = page.collections.size >= DISCOVER_COLLECTION_PAGE_SIZE / 2,
                                    error = page.errors.firstOrNull()?.message,
                                    loadedOnce = true,
                                )
                            },
                            onFailure = { err ->
                                state.discover.archiveCollections.copy(
                                    isLoading = false,
                                    error = err.message ?: "Internet Archive is currently unavailable",
                                    loadedOnce = true,
                                )
                            },
                        ),
                    ),
                )
            }
        }
    }

    fun retryDiscoverProvider(providerId: MusicProviderId) {
        if (!container.syncEngine.session.value.isAuthenticated) {
            showMessage("Sign in to your Sonora server to load ${providerId.displayName}")
            return
        }
        discoverLoadMoreJobs.remove(providerId)?.cancel()
        scope.launch {
            when (providerId) {
                MusicProviderId.AUDIUS -> {
                    _uiState.update { it.copy(discover = it.discover.copy(audiusTrending = it.discover.audiusTrending.copy(isLoading = true, isLoadingMore = false, error = null, loadMoreError = null))) }
                    val res = container.catalogRepository.getTrendingTracks(providers = listOf(providerId.id), limit = DISCOVER_TRACK_PAGE_SIZE, offset = 0, forceRefresh = true)
                    _uiState.update { state ->
                        state.copy(
                            discover = state.discover.copy(
                                audiusTrending = res.fold(
                                    onSuccess = {
                                        DiscoverSectionState(
                                            items = deduplicateTracks(it.tracks),
                                            isLoading = false,
                                            nextOffset = DISCOVER_TRACK_PAGE_SIZE,
                                            hasMore = it.tracks.size >= DISCOVER_TRACK_PAGE_SIZE / 2,
                                            error = it.errors.firstOrNull()?.message,
                                            loadedOnce = true,
                                        )
                                    },
                                    onFailure = { state.discover.audiusTrending.copy(isLoading = false, error = it.message ?: "Failed to load Audius", loadedOnce = true) },
                                ),
                            ),
                        )
                    }
                }

                MusicProviderId.JAMENDO -> {
                    _uiState.update { it.copy(discover = it.discover.copy(jamendoPopular = it.discover.jamendoPopular.copy(isLoading = true, isLoadingMore = false, error = null, loadMoreError = null))) }
                    val res = container.catalogRepository.getTrendingTracks(providers = listOf(providerId.id), limit = DISCOVER_TRACK_PAGE_SIZE, offset = 0, forceRefresh = true)
                    _uiState.update { state ->
                        state.copy(
                            discover = state.discover.copy(
                                jamendoPopular = res.fold(
                                    onSuccess = {
                                        DiscoverSectionState(
                                            items = deduplicateTracks(it.tracks),
                                            isLoading = false,
                                            nextOffset = DISCOVER_TRACK_PAGE_SIZE,
                                            hasMore = it.tracks.size >= DISCOVER_TRACK_PAGE_SIZE / 2,
                                            error = it.errors.firstOrNull()?.message,
                                            loadedOnce = true,
                                        )
                                    },
                                    onFailure = { state.discover.jamendoPopular.copy(isLoading = false, error = it.message ?: "Failed to load Jamendo", loadedOnce = true) },
                                ),
                            ),
                        )
                    }
                }

                MusicProviderId.INTERNET_ARCHIVE -> {
                    _uiState.update { it.copy(discover = it.discover.copy(archiveCollections = it.discover.archiveCollections.copy(isLoading = true, isLoadingMore = false, error = null, loadMoreError = null))) }
                    val res = container.catalogRepository.searchCollections(
                        query = DEFAULT_ARCHIVE_DISCOVERY_QUERY,
                        providers = listOf(providerId.id),
                        limit = DISCOVER_COLLECTION_PAGE_SIZE,
                        offset = 0,
                        forceRefresh = true,
                    )
                    _uiState.update { state ->
                        state.copy(
                            discover = state.discover.copy(
                                archiveCollections = res.fold(
                                    onSuccess = {
                                        DiscoverSectionState(
                                            items = deduplicateCollections(it.collections),
                                            isLoading = false,
                                            nextOffset = DISCOVER_COLLECTION_PAGE_SIZE,
                                            hasMore = it.collections.size >= DISCOVER_COLLECTION_PAGE_SIZE / 2,
                                            error = it.errors.firstOrNull()?.message,
                                            loadedOnce = true,
                                        )
                                    },
                                    onFailure = { state.discover.archiveCollections.copy(isLoading = false, error = it.message ?: "Failed to load Internet Archive", loadedOnce = true) },
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun loadMoreDiscoverProvider(providerId: MusicProviderId) {
        if (!container.syncEngine.session.value.isAuthenticated) return
        val discover = _uiState.value.discover
        when (providerId) {
            MusicProviderId.AUDIUS -> {
                val sec = discover.audiusTrending
                if (sec.isLoading || sec.isLoadingMore || !sec.hasMore) return
                val offset = sec.nextOffset
                discoverLoadMoreJobs[providerId]?.cancel()
                discoverLoadMoreJobs[providerId] = scope.launch {
                    _uiState.update { s -> s.copy(discover = s.discover.copy(audiusTrending = s.discover.audiusTrending.copy(isLoadingMore = true, loadMoreError = null))) }
                    val res = container.catalogRepository.getTrendingTracks(
                        providers = listOf(providerId.id),
                        limit = DISCOVER_TRACK_PAGE_SIZE,
                        offset = offset,
                    )
                    _uiState.update { s ->
                        val cur = s.discover.audiusTrending
                        s.copy(
                            discover = s.discover.copy(
                                audiusTrending = res.fold(
                                    onSuccess = { page ->
                                        val merged = deduplicateTracks(cur.items + page.tracks)
                                        val added = merged.size - cur.items.size
                                        val pageErr = page.errors.firstOrNull()?.message
                                        cur.copy(
                                            items = merged,
                                            isLoadingMore = false,
                                            nextOffset = offset + DISCOVER_TRACK_PAGE_SIZE,
                                            hasMore = pageErr == null && added > 0 && page.tracks.size >= DISCOVER_TRACK_PAGE_SIZE / 2,
                                            loadMoreError = pageErr,
                                        )
                                    },
                                    onFailure = { err ->
                                        cur.copy(isLoadingMore = false, loadMoreError = err.message ?: "Could not load more")
                                    },
                                ),
                            ),
                        )
                    }
                }
            }

            MusicProviderId.JAMENDO -> {
                val sec = discover.jamendoPopular
                if (sec.isLoading || sec.isLoadingMore || !sec.hasMore) return
                val offset = sec.nextOffset
                discoverLoadMoreJobs[providerId]?.cancel()
                discoverLoadMoreJobs[providerId] = scope.launch {
                    _uiState.update { s -> s.copy(discover = s.discover.copy(jamendoPopular = s.discover.jamendoPopular.copy(isLoadingMore = true, loadMoreError = null))) }
                    val res = container.catalogRepository.getTrendingTracks(
                        providers = listOf(providerId.id),
                        limit = DISCOVER_TRACK_PAGE_SIZE,
                        offset = offset,
                    )
                    _uiState.update { s ->
                        val cur = s.discover.jamendoPopular
                        s.copy(
                            discover = s.discover.copy(
                                jamendoPopular = res.fold(
                                    onSuccess = { page ->
                                        val merged = deduplicateTracks(cur.items + page.tracks)
                                        val added = merged.size - cur.items.size
                                        val pageErr = page.errors.firstOrNull()?.message
                                        cur.copy(
                                            items = merged,
                                            isLoadingMore = false,
                                            nextOffset = offset + DISCOVER_TRACK_PAGE_SIZE,
                                            hasMore = pageErr == null && added > 0 && page.tracks.size >= DISCOVER_TRACK_PAGE_SIZE / 2,
                                            loadMoreError = pageErr,
                                        )
                                    },
                                    onFailure = { err ->
                                        cur.copy(isLoadingMore = false, loadMoreError = err.message ?: "Could not load more")
                                    },
                                ),
                            ),
                        )
                    }
                }
            }

            MusicProviderId.INTERNET_ARCHIVE -> {
                val sec = discover.archiveCollections
                if (sec.isLoading || sec.isLoadingMore || !sec.hasMore) return
                val offset = sec.nextOffset
                discoverLoadMoreJobs[providerId]?.cancel()
                discoverLoadMoreJobs[providerId] = scope.launch {
                    _uiState.update { s -> s.copy(discover = s.discover.copy(archiveCollections = s.discover.archiveCollections.copy(isLoadingMore = true, loadMoreError = null))) }
                    val res = container.catalogRepository.searchCollections(
                        query = DEFAULT_ARCHIVE_DISCOVERY_QUERY,
                        providers = listOf(providerId.id),
                        limit = DISCOVER_COLLECTION_PAGE_SIZE,
                        offset = offset,
                    )
                    _uiState.update { s ->
                        val cur = s.discover.archiveCollections
                        s.copy(
                            discover = s.discover.copy(
                                archiveCollections = res.fold(
                                    onSuccess = { page ->
                                        val merged = deduplicateCollections(cur.items + page.collections)
                                        val added = merged.size - cur.items.size
                                        val pageErr = page.errors.firstOrNull()?.message
                                        cur.copy(
                                            items = merged,
                                            isLoadingMore = false,
                                            nextOffset = offset + DISCOVER_COLLECTION_PAGE_SIZE,
                                            hasMore = pageErr == null && added > 0 && page.collections.size >= DISCOVER_COLLECTION_PAGE_SIZE / 2,
                                            loadMoreError = pageErr,
                                        )
                                    },
                                    onFailure = { err ->
                                        cur.copy(isLoadingMore = false, loadMoreError = err.message ?: "Could not load more")
                                    },
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Debounced multi-source Search
    // -------------------------------------------------------------------------

    fun updateSearchQuery(query: String) {
        executeSearch(query = query, filter = _uiState.value.searchSourceFilter, immediate = false)
    }

    fun selectSearchSourceFilter(filter: SearchSourceFilter) {
        executeSearch(query = _uiState.value.searchQuery, filter = filter, immediate = true)
    }

    fun retrySearch() {
        executeSearch(query = _uiState.value.searchQuery, filter = _uiState.value.searchSourceFilter, immediate = true)
    }

    private fun executeSearch(query: String, filter: SearchSourceFilter, immediate: Boolean) {
        searchJob?.cancel()
        searchLoadMoreJob?.cancel()

        val includeLocal = filter == SearchSourceFilter.ALL || filter == SearchSourceFilter.MY_LIBRARY
        val includeOnline = filter != SearchSourceFilter.MY_LIBRARY
        val providers = filter.providerId?.let { listOf(it) }
        val repo = container.libraryRepository
        val localResults = if (includeLocal && query.isNotBlank()) {
            SearchEngine.search(
                query = query,
                tracks = repo.tracks.value,
                albums = repo.albums.value,
                artists = repo.artists.value,
                playlists = repo.playlists.value,
            )
        } else {
            SearchResults(query = query)
        }

        if (query.isBlank() || !includeOnline) {
            val localExact = localResults.tracks.any { it.matchTier == com.sonora.music.core.model.SearchMatchTier.BEST_MATCH }
            _uiState.update {
                it.copy(
                    searchQuery = query,
                    searchSourceFilter = filter,
                    searchResults = localResults,
                    onlineSearchTracks = emptyList(),
                    onlineSearchCollections = emptyList(),
                    searchProviderErrors = emptyList(),
                    isSearchingOnline = false,
                    searchExactMatchFound = localExact,
                    searchOffset = 0,
                    hasMoreSearchResults = false,
                    isLoadingMoreSearch = false,
                    loadMoreSearchError = null,
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                searchQuery = query,
                searchSourceFilter = filter,
                searchResults = localResults,
                onlineSearchTracks = emptyList(),
                onlineSearchCollections = emptyList(),
                searchProviderErrors = emptyList(),
                isSearchingOnline = true,
                searchExactMatchFound = false,
                searchOffset = 0,
                hasMoreSearchResults = false,
                isLoadingMoreSearch = false,
                loadMoreSearchError = null,
            )
        }

        val capturedQuery = query.trim()
        searchJob = scope.launch {
            if (!immediate && searchDebounceMs > 0L) {
                delay(searchDebounceMs)
            }

            val combinedDeferred = async {
                container.catalogRepository.searchCombined(
                    query = capturedQuery,
                    includeLocal = includeLocal,
                    includeOnline = true,
                    providers = providers,
                    limit = SEARCH_PAGE_SIZE,
                    offset = 0,
                )
            }

            val queryCollections = filter == SearchSourceFilter.ALL || filter == SearchSourceFilter.INTERNET_ARCHIVE
            val collectionsDeferred = if (queryCollections && container.syncEngine.session.value.isAuthenticated) {
                async {
                    container.catalogRepository.searchCollections(
                        query = capturedQuery,
                        providers = listOf(MusicProviderId.INTERNET_ARCHIVE.id),
                        limit = 8,
                        offset = 0,
                    )
                }
            } else {
                null
            }

            val combined: CombinedSearchResults = combinedDeferred.await()
            val collectionsRes = collectionsDeferred?.await()
            val collections = deduplicateCollections(collectionsRes?.getOrNull()?.collections ?: emptyList())

            val dedupedOnlineTracks = deduplicateOnlineAgainstExisting(
                candidates = combined.onlineTracks,
                existingLocal = combined.local.tracks,
                existingOnline = emptyList(),
            )

            _uiState.update { state ->
                if (state.searchQuery.trim() != capturedQuery || state.searchSourceFilter != filter) {
                    return@update state
                }
                state.copy(
                    searchResults = combined.local,
                    onlineSearchTracks = dedupedOnlineTracks,
                    onlineSearchCollections = collections,
                    searchProviderErrors = combined.providerErrors,
                    isSearchingOnline = false,
                    searchExactMatchFound = combined.exactMatchFound ||
                        combined.local.tracks.any { it.matchTier == com.sonora.music.core.model.SearchMatchTier.BEST_MATCH } ||
                        dedupedOnlineTracks.any { it.matchTier == com.sonora.music.core.model.SearchMatchTier.BEST_MATCH },
                    searchOffset = SEARCH_PAGE_SIZE,
                    hasMoreSearchResults = combined.onlineTracks.size >= (SEARCH_PAGE_SIZE / 2),
                    isLoadingMoreSearch = false,
                    loadMoreSearchError = null,
                )
            }
        }
    }

    fun loadMoreSearch() {
        val snapshotState = _uiState.value
        val query = snapshotState.searchQuery.trim()
        val filter = snapshotState.searchSourceFilter
        if (query.isEmpty() || filter == SearchSourceFilter.MY_LIBRARY) return
        if (snapshotState.isSearchingOnline || snapshotState.isLoadingMoreSearch || !snapshotState.hasMoreSearchResults) return
        if (!container.syncEngine.session.value.isAuthenticated) return

        val nextOffset = snapshotState.searchOffset
        val providers = filter.providerId?.let { listOf(it) }
        searchLoadMoreJob?.cancel()
        searchLoadMoreJob = scope.launch {
            _uiState.update { it.copy(isLoadingMoreSearch = true, loadMoreSearchError = null) }
            val result = container.catalogRepository.searchOnlineTracks(
                query = query,
                providers = providers,
                limit = SEARCH_PAGE_SIZE,
                offset = nextOffset,
            )
            _uiState.update { state ->
                if (state.searchQuery.trim() != query || state.searchSourceFilter != filter) {
                    return@update state
                }
                result.fold(
                    onSuccess = { page ->
                        val appended = deduplicateOnlineAgainstExisting(
                            candidates = page.tracks,
                            existingLocal = state.searchResults.tracks,
                            existingOnline = state.onlineSearchTracks,
                        )
                        state.copy(
                            onlineSearchTracks = state.onlineSearchTracks + appended,
                            searchExactMatchFound = state.searchExactMatchFound ||
                                page.exactMatchFound ||
                                appended.any { it.matchTier == com.sonora.music.core.model.SearchMatchTier.BEST_MATCH },
                            searchOffset = nextOffset + SEARCH_PAGE_SIZE,
                            hasMoreSearchResults = appended.isNotEmpty() && page.tracks.size >= (SEARCH_PAGE_SIZE / 2),
                            isLoadingMoreSearch = false,
                            loadMoreSearchError = if (appended.isEmpty() && page.errors.isNotEmpty()) page.errors.first().message else null,
                        )
                    },
                    onFailure = { err ->
                        state.copy(
                            isLoadingMoreSearch = false,
                            loadMoreSearchError = err.message ?: "Unable to load more search results",
                        )
                    },
                )
            }
        }
    }

    private fun deduplicateTracks(tracks: List<Track>): List<Track> {
        val seenIds = LinkedHashSet<String>()
        val seenExternalKeys = LinkedHashSet<Pair<String, String>>()
        val result = ArrayList<Track>(tracks.size)
        for (track in tracks) {
            val prov = track.effectiveProviderId
            val extId = track.externalId
            val extKey = if (prov != null && !extId.isNullOrBlank()) prov to extId else null
            if (extKey != null && !seenExternalKeys.add(extKey)) continue
            if (!seenIds.add(track.id)) continue
            result.add(track)
        }
        return result
    }

    private fun deduplicateCollections(collections: List<ExternalCatalogCollection>): List<ExternalCatalogCollection> {
        val seen = LinkedHashSet<Pair<String, String>>()
        return collections.filter { seen.add(it.provider.trim().lowercase() to it.externalId.trim()) }
    }

    private fun deduplicateOnlineAgainstExisting(
        candidates: List<Track>,
        existingLocal: List<Track>,
        existingOnline: List<Track>,
    ): List<Track> {
        val seenIds = LinkedHashSet<String>()
        val seenExternalKeys = LinkedHashSet<Pair<String, String>>()
        for (t in existingLocal) {
            seenIds.add(t.id)
            val p = t.effectiveProviderId
            val e = t.externalId
            if (p != null && !e.isNullOrBlank()) seenExternalKeys.add(p to e)
        }
        for (t in existingOnline) {
            seenIds.add(t.id)
            val p = t.effectiveProviderId
            val e = t.externalId
            if (p != null && !e.isNullOrBlank()) seenExternalKeys.add(p to e)
        }
        val result = mutableListOf<Track>()
        for (track in candidates) {
            val p = track.effectiveProviderId
            val e = track.externalId
            val extKey = if (p != null && !e.isNullOrBlank()) p to e else null
            if (extKey != null && extKey in seenExternalKeys) continue
            if (track.id in seenIds) continue
            seenIds.add(track.id)
            if (extKey != null) seenExternalKeys.add(extKey)
            result.add(track)
        }
        return result
    }

    // -------------------------------------------------------------------------
    // Online Collection & Track Details
    // -------------------------------------------------------------------------

    fun loadOnlineCollectionDetail(provider: String, externalId: String, forceRefresh: Boolean = false) {
        val key = "${provider.trim().lowercase()}::${externalId.trim()}"
        collectionDetailJob?.cancel()
        _uiState.update {
            it.copy(
                onlineCollectionDetail = OnlineCollectionDetailState(
                    key = key,
                    isLoading = true,
                    collection = if (it.onlineCollectionDetail.key == key) it.onlineCollectionDetail.collection else null,
                    tracks = if (it.onlineCollectionDetail.key == key) it.onlineCollectionDetail.tracks else emptyList(),
                    error = null,
                ),
            )
        }
        collectionDetailJob = scope.launch {
            val result = container.catalogRepository.getCollectionItems(provider, externalId, forceRefresh = forceRefresh)
            _uiState.update { state ->
                if (state.onlineCollectionDetail.key != key) return@update state
                result.fold(
                    onSuccess = { collection ->
                        val tracks = collection.tracks.map { item ->
                            val saved = container.database.getTrackByProviderAndExternalId(item.provider, item.externalId)
                                ?.let { dbTrack ->
                                    container.libraryRepository.tracks.value.firstOrNull { it.id == dbTrack.id } ?: dbTrack
                                }
                            item.toTrack(saved)
                        }
                        state.copy(
                            onlineCollectionDetail = OnlineCollectionDetailState(
                                key = key,
                                isLoading = false,
                                collection = collection,
                                tracks = tracks,
                                error = null,
                            ),
                        )
                    },
                    onFailure = { err ->
                        state.copy(
                            onlineCollectionDetail = state.onlineCollectionDetail.copy(
                                isLoading = false,
                                error = err.message ?: "Unable to load collection details",
                            ),
                        )
                    },
                )
            }
        }
    }

    fun loadTrackDetailsIfExternal(track: Track, forceRefresh: Boolean = false) {
        val provider = track.effectiveProviderId
        val externalId = track.externalId?.trim()?.takeIf { it.isNotEmpty() }
        if (!track.isExternal || provider == null || externalId == null) {
            _uiState.update { it.copy(trackDetail = TrackDetailState(key = track.id, isLoading = false)) }
            return
        }
        val key = "$provider::$externalId"
        trackDetailJob?.cancel()
        _uiState.update {
            it.copy(
                trackDetail = TrackDetailState(
                    key = key,
                    isLoading = true,
                    details = if (it.trackDetail.key == key) it.trackDetail.details else null,
                    error = null,
                ),
            )
        }
        trackDetailJob = scope.launch {
            val result = container.catalogRepository.getTrackDetails(provider, externalId, forceRefresh = forceRefresh)
            _uiState.update { state ->
                if (state.trackDetail.key != key) return@update state
                result.fold(
                    onSuccess = { details ->
                        state.copy(
                            trackDetail = TrackDetailState(
                                key = key,
                                isLoading = false,
                                details = details,
                                error = null,
                            ),
                        )
                    },
                    onFailure = { err ->
                        state.copy(
                            trackDetail = state.trackDetail.copy(
                                isLoading = false,
                                error = err.message,
                            ),
                        )
                    },
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // Now Playing, Queue, Dialogs
    // -------------------------------------------------------------------------

    fun setNowPlayingExpanded(expanded: Boolean) {
        _uiState.update { it.copy(isNowPlayingExpanded = expanded) }
    }

    fun toggleNowPlayingExpanded() {
        if (container.playbackCoordinator.snapshot.value.currentTrack != null) {
            _uiState.update { it.copy(isNowPlayingExpanded = !it.isNowPlayingExpanded) }
        }
    }

    fun toggleQueueVisible() {
        _uiState.update { it.copy(isQueueVisible = !it.isQueueVisible) }
    }

    fun setQueueVisible(visible: Boolean) {
        _uiState.update { it.copy(isQueueVisible = visible) }
    }

    fun openTrackOptions(track: Track?, playlistContextId: String? = null) {
        _uiState.update {
            it.copy(
                trackOptionsTarget = track,
                trackOptionsPlaylistId = if (track != null) playlistContextId else null,
            )
        }
    }

    fun openAddToPlaylist(track: Track?) {
        _uiState.update {
            it.copy(
                addToPlaylistTarget = track,
                trackOptionsTarget = null,
                trackOptionsPlaylistId = null,
            )
        }
    }

    fun setCreatePlaylistDialogOpen(open: Boolean) {
        _uiState.update { it.copy(createPlaylistDialogOpen = open) }
    }

    fun openRenamePlaylist(playlist: Playlist?) {
        _uiState.update { it.copy(renamePlaylistTarget = playlist) }
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun setImporting(importing: Boolean) {
        _uiState.update { it.copy(isImporting = importing) }
    }

    // -------------------------------------------------------------------------
    // Library & External Track Save / Like / Playlist Actions
    // -------------------------------------------------------------------------

    fun toggleLikeAndAutoSync(trackId: String) {
        val track = findTrackById(trackId)
        if (track != null && track.isExternal && track.remoteId.isNullOrBlank()) {
            toggleLikeTrack(track)
            return
        }
        val nowLiked = container.libraryRepository.toggleLike(trackId)
        showMessage(if (nowLiked) "Added to Liked Songs" else "Removed from Liked Songs")
        triggerAutoSyncIfEnabled()
    }

    fun toggleLikeTrack(track: Track) {
        if (!track.isExternal || !track.remoteId.isNullOrBlank()) {
            val nowLiked = container.libraryRepository.toggleLike(track.id)
            showMessage(if (nowLiked) "Added to Liked Songs" else "Removed from Liked Songs")
            triggerAutoSyncIfEnabled()
            return
        }
        scope.launch {
            container.catalogRepository.toggleLikeExternalTrack(track).fold(
                onSuccess = { nowLiked ->
                    showMessage(if (nowLiked) "Saved & added \"${track.title}\" to Liked Songs" else "Removed from Liked Songs")
                },
                onFailure = { err ->
                    showMessage(err.message ?: "Could not like track")
                },
            )
        }
    }

    fun saveExternalTrackToLibrary(track: Track) {
        if (!track.isExternal) return
        scope.launch {
            container.catalogRepository.ensureExternalTrackSaved(track, triggerSync = container.syncEngine.session.value.autoSyncEnabled)
                .onSuccess { saved ->
                    showMessage("Saved \"${saved.title}\" to Your Library")
                }
                .onFailure { err ->
                    showMessage(err.message ?: "Could not save track to library")
                }
        }
    }

    fun createPlaylist(name: String, description: String = "", initialTrackIds: List<String> = emptyList()) {
        val created = container.libraryRepository.createPlaylist(name, description, initialTrackIds)
        showMessage("Created playlist \"${created.name}\"")
        triggerAutoSyncIfEnabled()
    }

    fun renamePlaylist(playlistId: String, name: String, description: String) {
        container.libraryRepository.renamePlaylist(playlistId, name, description)
        showMessage("Updated playlist")
        triggerAutoSyncIfEnabled()
    }

    fun deletePlaylist(playlistId: String) {
        container.libraryRepository.deletePlaylist(playlistId)
        showMessage("Playlist deleted")
        if ((_uiState.value.route as? NavRoute.PlaylistDetail)?.playlistId == playlistId) {
            navigateTo(NavRoute.Library, clearBackStack = true)
        }
        triggerAutoSyncIfEnabled()
    }

    fun addTrackToPlaylist(playlistId: String, track: Track) {
        val playlistName = container.libraryRepository.playlists.value.firstOrNull { it.id == playlistId }?.name ?: "playlist"
        if (track.isExternal && track.remoteId.isNullOrBlank()) {
            scope.launch {
                container.catalogRepository.addExternalTrackToPlaylist(playlistId, track)
                    .onSuccess { saved ->
                        showMessage("Saved & added \"${saved.title}\" to $playlistName")
                    }
                    .onFailure { err ->
                        showMessage(err.message ?: "Could not add track to $playlistName")
                    }
            }
            return
        }
        container.libraryRepository.addTrackToPlaylist(playlistId, track.id)
        showMessage("Added \"${track.title}\" to $playlistName")
        triggerAutoSyncIfEnabled()
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        container.libraryRepository.removeTrackFromPlaylist(playlistId, trackId)
        showMessage("Removed song from playlist")
        triggerAutoSyncIfEnabled()
    }

    fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        container.libraryRepository.reorderPlaylistTrack(playlistId, fromIndex, toIndex)
        triggerAutoSyncIfEnabled()
    }

    fun saveCurrentQueueAsPlaylist(name: String) {
        val queue = container.playbackCoordinator.snapshot.value.queue
        if (queue.isEmpty()) return
        scope.launch {
            val resolvedIds = mutableListOf<String>()
            for (track in queue) {
                if (track.isExternal && track.remoteId.isNullOrBlank()) {
                    container.catalogRepository.ensureExternalTrackSaved(track).onSuccess { resolvedIds.add(it.id) }
                } else {
                    resolvedIds.add(track.id)
                }
            }
            if (resolvedIds.isNotEmpty()) {
                createPlaylist(name = name, description = "Saved from Up Next queue", initialTrackIds = resolvedIds)
            }
        }
    }

    fun triggerAutoSyncIfEnabled() {
        val session = container.syncEngine.session.value
        if (session.isAuthenticated && session.autoSyncEnabled) {
            scope.launch {
                container.syncEngine.syncNow()
            }
        }
    }

    private fun findTrackById(trackId: String): Track? {
        container.libraryRepository.tracks.value.firstOrNull { it.id == trackId }?.let { return it }
        container.playbackCoordinator.snapshot.value.currentTrack?.takeIf { it.id == trackId }?.let { return it }
        container.playbackCoordinator.snapshot.value.queue.firstOrNull { it.id == trackId }?.let { return it }
        val state = _uiState.value
        state.onlineSearchTracks.firstOrNull { it.id == trackId }?.let { return it }
        state.discover.audiusTrending.items.firstOrNull { it.id == trackId }?.let { return it }
        state.discover.jamendoPopular.items.firstOrNull { it.id == trackId }?.let { return it }
        state.onlineCollectionDetail.tracks.firstOrNull { it.id == trackId }?.let { return it }
        return null
    }

    suspend fun loadArtwork(coverArtPath: String?): CachedArtwork {
        if (coverArtPath.isNullOrBlank()) return CachedArtwork(null, null)
        artCacheMutex.withLock {
            artCache[coverArtPath]?.let { return it }
        }
        val dummyTrack = Track(id = coverArtPath, title = "", coverArtPath = coverArtPath)
        val bytes = runCatching { container.loadCoverArtBytes(dummyTrack) }.getOrNull()
        val decoded = if (bytes != null && bytes.isNotEmpty()) {
            CachedArtwork(
                bitmap = decodeImageBitmap(bytes),
                dominantColor = extractDominantColor(bytes),
            )
        } else {
            CachedArtwork(null, null)
        }
        artCacheMutex.withLock {
            if (artCache.size > 96) {
                val oldest = artCache.keys.firstOrNull()
                if (oldest != null) artCache.remove(oldest)
            }
            artCache[coverArtPath] = decoded
        }
        return decoded
    }

    companion object {
        private const val DEFAULT_ARCHIVE_DISCOVERY_QUERY = "live concert"
        internal const val DISCOVER_TRACK_PAGE_SIZE = 12
        internal const val DISCOVER_COLLECTION_PAGE_SIZE = 10
        internal const val SEARCH_PAGE_SIZE = 20
    }
}
