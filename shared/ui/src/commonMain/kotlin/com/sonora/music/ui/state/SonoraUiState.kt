package com.sonora.music.ui.state

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.sonora.music.core.di.SonoraAppContainer
import com.sonora.music.core.library.SearchEngine
import com.sonora.music.core.model.LibrarySortOrder
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.SearchResults
import com.sonora.music.core.model.Track
import com.sonora.music.ui.platform.decodeImageBitmap
import com.sonora.music.ui.platform.extractDominantColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
}

enum class LibraryTab(val label: String) {
    SONGS("Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    PLAYLISTS("Playlists"),
    LIKED("Liked"),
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

data class UiNavigationState(
    val route: NavRoute = NavRoute.Home,
    val backStack: List<NavRoute> = emptyList(),
    val libraryTab: LibraryTab = LibraryTab.SONGS,
    val sortOrder: LibrarySortOrder = LibrarySortOrder.RECENTLY_ADDED,
    val searchQuery: String = "",
    val searchResults: SearchResults = SearchResults(),
    val isNowPlayingExpanded: Boolean = false,
    val isQueueVisible: Boolean = false,
    val trackOptionsTarget: Track? = null,
    val addToPlaylistTarget: Track? = null,
    val createPlaylistDialogOpen: Boolean = false,
    val renamePlaylistTarget: Playlist? = null,
    val snackbarMessage: String? = null,
    val isImporting: Boolean = false,
)

class SonoraUiController(
    val container: SonoraAppContainer,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val _uiState = MutableStateFlow(UiNavigationState())
    val uiState: StateFlow<UiNavigationState> = _uiState.asStateFlow()

    private val artCacheMutex = Mutex()
    private val artCache = LinkedHashMap<String, CachedArtwork>(80, 0.75f, true)

    fun navigateTo(route: NavRoute, clearBackStack: Boolean = false) {
        _uiState.update { current ->
            if (current.route == route) return@update current
            current.copy(
                route = route,
                backStack = if (clearBackStack) emptyList() else (current.backStack + current.route).takeLast(12),
                isNowPlayingExpanded = false,
            )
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

    fun updateSearchQuery(query: String) {
        val repo = container.libraryRepository
        val results = SearchEngine.search(
            query = query,
            tracks = repo.tracks.value,
            albums = repo.albums.value,
            artists = repo.artists.value,
            playlists = repo.playlists.value,
        )
        _uiState.update { it.copy(searchQuery = query, searchResults = results) }
    }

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

    fun openTrackOptions(track: Track?) {
        _uiState.update { it.copy(trackOptionsTarget = track) }
    }

    fun openAddToPlaylist(track: Track?) {
        _uiState.update { it.copy(addToPlaylistTarget = track, trackOptionsTarget = null) }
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

    fun toggleLikeAndAutoSync(trackId: String) {
        val nowLiked = container.libraryRepository.toggleLike(trackId)
        showMessage(if (nowLiked) "Added to Liked Songs" else "Removed from Liked Songs")
        triggerAutoSyncIfEnabled()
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
        container.libraryRepository.addTrackToPlaylist(playlistId, track.id)
        val playlistName = container.libraryRepository.playlists.value.firstOrNull { it.id == playlistId }?.name ?: "playlist"
        showMessage("Added \"${track.title}\" to $playlistName")
        triggerAutoSyncIfEnabled()
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        container.libraryRepository.removeTrackFromPlaylist(playlistId, trackId)
        triggerAutoSyncIfEnabled()
    }

    fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        container.libraryRepository.reorderPlaylistTrack(playlistId, fromIndex, toIndex)
        triggerAutoSyncIfEnabled()
    }

    fun saveCurrentQueueAsPlaylist(name: String) {
        val ids = container.playbackCoordinator.snapshot.value.queue.map { it.id }
        if (ids.isEmpty()) return
        createPlaylist(name = name, description = "Saved from Up Next queue", initialTrackIds = ids)
    }

    fun triggerAutoSyncIfEnabled() {
        val session = container.syncEngine.session.value
        if (session.isAuthenticated && session.autoSyncEnabled) {
            scope.launch {
                container.syncEngine.syncNow()
            }
        }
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
}
