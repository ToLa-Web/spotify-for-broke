package com.sonora.music.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.Track
import com.sonora.music.ui.components.ArtworkBox
import com.sonora.music.ui.components.CompactMiniPlayer
import com.sonora.music.ui.components.DesktopPlaybackBar
import com.sonora.music.ui.components.ProviderBadge
import com.sonora.music.ui.components.QueuePanel
import com.sonora.music.ui.components.SonoraBrandMark
import com.sonora.music.ui.screens.CollectionDetailScreen
import com.sonora.music.ui.screens.HomeScreen
import com.sonora.music.ui.screens.LibraryScreen
import com.sonora.music.ui.screens.NowPlayingScreen
import com.sonora.music.ui.screens.OnlineCollectionDetailScreen
import com.sonora.music.ui.screens.SearchScreen
import com.sonora.music.ui.screens.SettingsSyncScreen
import com.sonora.music.ui.screens.TrackDetailScreen
import com.sonora.music.ui.state.NavRoute
import com.sonora.music.ui.state.PlatformUiCallbacks
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.SonoraRadii
import com.sonora.music.ui.theme.SonoraSizes
import com.sonora.music.ui.theme.SonoraTheme

@Composable
fun SonoraApp(
    uiController: SonoraUiController,
    callbacks: PlatformUiCallbacks,
) {
    val container = uiController.container
    val uiState by uiController.uiState.collectAsState()
    val tracks by container.libraryRepository.tracks.collectAsState()
    val albums by container.libraryRepository.albums.collectAsState()
    val artists by container.libraryRepository.artists.collectAsState()
    val playlists by container.libraryRepository.playlists.collectAsState()
    val likedIds by container.libraryRepository.likedTrackIds.collectAsState()
    val recentlyPlayed by container.libraryRepository.recentlyPlayed.collectAsState()
    val recentlyAdded by container.libraryRepository.recentlyAdded.collectAsState()
    val snapshot by container.playbackCoordinator.snapshot.collectAsState()
    val session by container.syncEngine.session.collectAsState()
    val syncSummary by container.syncEngine.syncSummary.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        uiController.clearMessage()
    }

    SonoraTheme {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(SonoraColors.ObsidianBg),
        ) {
            val isWide = maxWidth >= 860.dp

            Scaffold(
                containerColor = SonoraColors.ObsidianBg,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (isWide) {
                        DesktopPlaybackBar(
                            snapshot = snapshot,
                            isQueueVisible = uiState.isQueueVisible,
                            uiController = uiController,
                            onExpandNowPlaying = { uiController.setNowPlayingExpanded(true) },
                            onTogglePlayPause = { container.playbackCoordinator.togglePlayPause() },
                            onNext = { container.playbackCoordinator.nextTrack() },
                            onPrevious = { container.playbackCoordinator.previousTrack() },
                            onToggleShuffle = { container.playbackCoordinator.toggleShuffle() },
                            onCycleRepeat = { container.playbackCoordinator.cycleRepeatMode() },
                            onSeek = { container.playbackCoordinator.seekTo(it) },
                            onVolumeChange = { container.playbackCoordinator.setVolume(it) },
                            onToggleMute = { container.playbackCoordinator.toggleMute() },
                            onToggleQueue = { uiController.toggleQueueVisible() },
                            onToggleLike = { uiController.toggleLikeAndAutoSync(it) },
                            onOpenTrackDetails = {
                                snapshot.currentTrack?.let { uiController.navigateTo(NavRoute.TrackDetail(it)) }
                            },
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SonoraColors.ObsidianBg)
                                .navigationBarsPadding(),
                        ) {
                            CompactMiniPlayer(
                                snapshot = snapshot,
                                uiController = uiController,
                                onExpand = { uiController.setNowPlayingExpanded(true) },
                                onTogglePlayPause = { container.playbackCoordinator.togglePlayPause() },
                                onToggleLike = { uiController.toggleLikeAndAutoSync(it) },
                                onNext = { container.playbackCoordinator.nextTrack() },
                                onPrevious = { container.playbackCoordinator.previousTrack() },
                            )
                            CompactBottomNavBar(
                                currentRoute = uiState.route,
                                onSelectRoute = { uiController.navigateTo(it, clearBackStack = true) },
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .let { if (!isWide) it.statusBarsPadding() else it },
                ) {
                    if (isWide) {
                        DesktopSidebar(
                            currentRoute = uiState.route,
                            playlists = playlists,
                            tracksById = tracksById,
                            uiController = uiController,
                            isAuthenticated = session.isAuthenticated,
                            username = session.username,
                            onSelectRoute = { uiController.navigateTo(it, clearBackStack = true) },
                            onCreatePlaylist = { uiController.setCreatePlaylistDialogOpen(true) },
                            onImportLocal = callbacks.onImportFilesOrFolder,
                        )
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (uiState.isImporting) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(3.dp),
                                    color = SonoraColors.AuroraTeal,
                                    trackColor = SonoraColors.SurfaceHighlight,
                                )
                            }
                            when (val route = uiState.route) {
                                NavRoute.Home -> HomeScreen(
                                    tracks = tracks,
                                    albums = albums,
                                    playlists = playlists,
                                    likedCount = likedIds.size,
                                    recentlyPlayed = recentlyPlayed,
                                    recentlyAdded = recentlyAdded,
                                    discover = uiState.discover,
                                    session = session,
                                    snapshot = snapshot,
                                    uiController = uiController,
                                    callbacks = callbacks,
                                    isWide = isWide,
                                )

                                NavRoute.Search -> SearchScreen(
                                    query = uiState.searchQuery,
                                    sourceFilter = uiState.searchSourceFilter,
                                    results = uiState.searchResults,
                                    onlineTracks = uiState.onlineSearchTracks,
                                    onlineCollections = uiState.onlineSearchCollections,
                                    providerErrors = uiState.searchProviderErrors,
                                    isSearchingOnline = uiState.isSearchingOnline,
                                    exactMatchFound = uiState.searchExactMatchFound,
                                    hasMoreOnlineResults = uiState.hasMoreSearchResults,
                                    isLoadingMoreOnline = uiState.isLoadingMoreSearch,
                                    loadMoreError = uiState.loadMoreSearchError,
                                    snapshot = snapshot,
                                    tracksById = tracksById,
                                    uiController = uiController,
                                )

                                NavRoute.Library -> LibraryScreen(
                                    selectedTab = uiState.libraryTab,
                                    sortOrder = uiState.sortOrder,
                                    tracks = tracks,
                                    albums = albums,
                                    artists = artists,
                                    playlists = playlists,
                                    recentlyPlayedCount = recentlyPlayed.size,
                                    recentlyAddedCount = recentlyAdded.size,
                                    snapshot = snapshot,
                                    uiController = uiController,
                                    callbacks = callbacks,
                                )

                                NavRoute.LikedSongs -> CollectionDetailScreen(
                                    title = "Liked Songs",
                                    subtitle = "Synchronized across your devices",
                                    coverArtPath = tracks.firstOrNull { it.isLiked }?.coverArtPath,
                                    coverSeed = "liked-songs",
                                    tracks = tracks.filter { it.isLiked },
                                    snapshot = snapshot,
                                    uiController = uiController,
                                    onBack = { uiController.navigateBack() },
                                )

                                NavRoute.RecentlyPlayed -> CollectionDetailScreen(
                                    title = "Recently Played",
                                    subtitle = "Your listening history",
                                    coverArtPath = recentlyPlayed.firstOrNull()?.coverArtPath,
                                    coverSeed = "recently-played",
                                    tracks = recentlyPlayed,
                                    snapshot = snapshot,
                                    uiController = uiController,
                                    onBack = { uiController.navigateBack() },
                                )

                                NavRoute.RecentlyAdded -> CollectionDetailScreen(
                                    title = "Recently Added",
                                    subtitle = "Newest additions to your library",
                                    coverArtPath = recentlyAdded.firstOrNull()?.coverArtPath,
                                    coverSeed = "recently-added",
                                    tracks = recentlyAdded,
                                    snapshot = snapshot,
                                    uiController = uiController,
                                    onBack = { uiController.navigateBack() },
                                )

                                is NavRoute.AlbumDetail -> {
                                    val album = albums.firstOrNull { it.id == route.albumId }
                                    CollectionDetailScreen(
                                        title = album?.title ?: "Album",
                                        subtitle = buildString {
                                            append(album?.artist ?: "Unknown Artist")
                                            if ((album?.year ?: 0) > 0) append(" · ${album?.year}")
                                        },
                                        coverArtPath = album?.coverArtPath,
                                        coverSeed = route.albumId,
                                        tracks = album?.tracks ?: emptyList(),
                                        snapshot = snapshot,
                                        uiController = uiController,
                                        onBack = { uiController.navigateBack() },
                                    )
                                }

                                is NavRoute.ArtistDetail -> {
                                    val artist = artists.firstOrNull { it.id == route.artistId }
                                    CollectionDetailScreen(
                                        title = artist?.name ?: "Artist",
                                        subtitle = "${artist?.albumCount ?: 0} albums",
                                        coverArtPath = artist?.coverArtPath,
                                        coverSeed = route.artistId,
                                        tracks = artist?.tracks ?: emptyList(),
                                        snapshot = snapshot,
                                        uiController = uiController,
                                        onBack = { uiController.navigateBack() },
                                    )
                                }

                                is NavRoute.PlaylistDetail -> {
                                    val playlist = playlists.firstOrNull { it.id == route.playlistId }
                                    val plTracks = playlist?.let { container.libraryRepository.getTracksForPlaylist(it) } ?: emptyList()
                                    CollectionDetailScreen(
                                        title = playlist?.name ?: "Playlist",
                                        subtitle = playlist?.description?.ifBlank { "Personal playlist" } ?: "Playlist",
                                        coverArtPath = plTracks.firstOrNull()?.coverArtPath,
                                        coverSeed = "pl:${route.playlistId}",
                                        tracks = plTracks,
                                        snapshot = snapshot,
                                        uiController = uiController,
                                        onBack = { uiController.navigateBack() },
                                        playlistActions = playlist,
                                    )
                                }

                                NavRoute.SettingsSync -> SettingsSyncScreen(
                                    session = session,
                                    syncSummary = syncSummary,
                                    uiController = uiController,
                                    callbacks = callbacks,
                                )

                                is NavRoute.TrackDetail -> TrackDetailScreen(
                                    track = route.track,
                                    detailState = uiState.trackDetail,
                                    localAlbums = albums,
                                    uiController = uiController,
                                    onBack = { uiController.navigateBack() },
                                )

                                is NavRoute.OnlineCollectionDetail -> OnlineCollectionDetailScreen(
                                    route = route,
                                    state = uiState.onlineCollectionDetail,
                                    snapshot = snapshot,
                                    uiController = uiController,
                                    onBack = { uiController.navigateBack() },
                                )
                            }
                        }
                    }

                    if (isWide && uiState.isQueueVisible) {
                        QueuePanel(
                            snapshot = snapshot,
                            uiController = uiController,
                            onClose = { uiController.setQueueVisible(false) },
                            onJumpToIndex = { container.playbackCoordinator.jumpToQueueIndex(it) },
                            onMoveItem = { from, to -> container.playbackCoordinator.moveQueueItem(from, to) },
                            onRemoveItem = { container.playbackCoordinator.removeFromQueue(it) },
                            onClearUpcoming = { container.playbackCoordinator.clearUpcomingQueue() },
                            onSaveAsPlaylist = { uiController.saveCurrentQueueAsPlaylist("Queue Mix") },
                            modifier = Modifier.width(340.dp),
                        )
                    }
                }
            }

            // Full-Screen Now Playing overlay
            AnimatedVisibility(
                visible = uiState.isNowPlayingExpanded && snapshot.currentTrack != null,
                enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
            ) {
                NowPlayingScreen(
                    snapshot = snapshot,
                    uiController = uiController,
                    isWideLayout = isWide,
                    onDismiss = { uiController.setNowPlayingExpanded(false) },
                    onTogglePlayPause = { container.playbackCoordinator.togglePlayPause() },
                    onNext = { container.playbackCoordinator.nextTrack() },
                    onPrevious = { container.playbackCoordinator.previousTrack() },
                    onSeek = { container.playbackCoordinator.seekTo(it) },
                    onToggleShuffle = { container.playbackCoordinator.toggleShuffle() },
                    onCycleRepeat = { container.playbackCoordinator.cycleRepeatMode() },
                    onToggleLike = { snapshot.currentTrack?.let { uiController.toggleLikeTrack(it) } },
                    onVolumeChange = { container.playbackCoordinator.setVolume(it) },
                    onToggleMute = { container.playbackCoordinator.toggleMute() },
                    onOpenQueue = { uiController.setQueueVisible(true) },
                    onAddToPlaylist = { snapshot.currentTrack?.let { uiController.openAddToPlaylist(it) } },
                    onMoreOptions = { snapshot.currentTrack?.let { uiController.openTrackOptions(it) } },
                    onOpenDetails = {
                        snapshot.currentTrack?.let { track ->
                            uiController.navigateTo(NavRoute.TrackDetail(track))
                        }
                    },
                )
            }

            // Compact Queue overlay on mobile
            if (!isWide && uiState.isQueueVisible) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    QueuePanel(
                        snapshot = snapshot,
                        uiController = uiController,
                        onClose = { uiController.setQueueVisible(false) },
                        onJumpToIndex = { container.playbackCoordinator.jumpToQueueIndex(it) },
                        onMoveItem = { from, to -> container.playbackCoordinator.moveQueueItem(from, to) },
                        onRemoveItem = { container.playbackCoordinator.removeFromQueue(it) },
                        onClearUpcoming = { container.playbackCoordinator.clearUpcomingQueue() },
                        onSaveAsPlaylist = { uiController.saveCurrentQueueAsPlaylist("Queue Mix") },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Track options dialog
            uiState.trackOptionsTarget?.let { target ->
                val playlistContextId = uiState.trackOptionsPlaylistId
                TrackOptionsDialog(
                    track = target,
                    canUpload = target.sourceType == AudioSourceType.LOCAL && session.isAuthenticated && callbacks.onUploadTrackToServer != null,
                    canSaveExternal = target.isExternal && target.remoteId.isNullOrBlank() && session.isAuthenticated,
                    canRemoveFromPlaylist = playlistContextId != null,
                    onDismiss = { uiController.openTrackOptions(null) },
                    onViewDetails = {
                        uiController.openTrackOptions(null)
                        uiController.navigateTo(NavRoute.TrackDetail(target))
                    },
                    onPlayNext = {
                        container.playbackCoordinator.playNextInQueue(target)
                        uiController.showMessage("Playing \"${target.title}\" next")
                        uiController.openTrackOptions(null)
                    },
                    onAddToQueue = {
                        container.playbackCoordinator.addToQueue(target)
                        uiController.showMessage("Added \"${target.title}\" to queue")
                        uiController.openTrackOptions(null)
                    },
                    onToggleLike = {
                        uiController.toggleLikeTrack(target)
                        uiController.openTrackOptions(null)
                    },
                    onSaveToLibrary = {
                        uiController.saveExternalTrackToLibrary(target)
                        uiController.openTrackOptions(null)
                    },
                    onAddToPlaylist = { uiController.openAddToPlaylist(target) },
                    onRemoveFromPlaylist = {
                        if (playlistContextId != null) {
                            uiController.removeTrackFromPlaylist(playlistContextId, target.id)
                        }
                        uiController.openTrackOptions(null)
                    },
                    onUpload = {
                        callbacks.onUploadTrackToServer?.invoke(target)
                        uiController.openTrackOptions(null)
                    },
                )
            }

            // Add-to-playlist picker dialog
            uiState.addToPlaylistTarget?.let { target ->
                AddToPlaylistDialog(
                    track = target,
                    playlists = playlists,
                    onDismiss = { uiController.openAddToPlaylist(null) },
                    onSelectPlaylist = { pl ->
                        uiController.addTrackToPlaylist(pl.id, target)
                        uiController.openAddToPlaylist(null)
                    },
                    onCreateNew = {
                        uiController.openAddToPlaylist(null)
                        uiController.setCreatePlaylistDialogOpen(true)
                    },
                )
            }

            // Create playlist dialog
            if (uiState.createPlaylistDialogOpen) {
                PlaylistEditorDialog(
                    title = "Create Playlist",
                    initialName = "",
                    initialDescription = "",
                    confirmLabel = "Create",
                    onDismiss = { uiController.setCreatePlaylistDialogOpen(false) },
                    onConfirm = { name, desc ->
                        uiController.createPlaylist(name, desc)
                        uiController.setCreatePlaylistDialogOpen(false)
                    },
                )
            }

            // Rename playlist dialog
            uiState.renamePlaylistTarget?.let { pl ->
                PlaylistEditorDialog(
                    title = "Edit Playlist",
                    initialName = pl.name,
                    initialDescription = pl.description,
                    confirmLabel = "Save",
                    onDismiss = { uiController.openRenamePlaylist(null) },
                    onConfirm = { name, desc ->
                        uiController.renamePlaylist(pl.id, name, desc)
                        uiController.openRenamePlaylist(null)
                    },
                )
            }
        }
    }
}

@Composable
private fun CompactBottomNavBar(
    currentRoute: NavRoute,
    onSelectRoute: (NavRoute) -> Unit,
) {
    NavigationBar(
        containerColor = SonoraColors.SurfaceDark,
        tonalElevation = 0.dp,
    ) {
        val items = listOf(
            Triple(NavRoute.Home, "Home", Icons.Filled.Home),
            Triple(NavRoute.Search, "Search", Icons.Filled.Search),
            Triple(NavRoute.Library, "Library", Icons.Filled.LibraryMusic),
            Triple(NavRoute.SettingsSync, "Sync", Icons.Filled.CloudSync),
        )
        items.forEach { (route, label, icon) ->
            val selected = currentRoute == route
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectRoute(route) },
                icon = { Icon(icon, contentDescription = label) },
                label = { Text(label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = SonoraColors.AuroraTeal,
                    selectedTextColor = SonoraColors.AuroraTeal,
                    unselectedIconColor = SonoraColors.TextMuted,
                    unselectedTextColor = SonoraColors.TextMuted,
                    indicatorColor = SonoraColors.AuroraTealDim,
                ),
            )
        }
    }
}

@Composable
private fun DesktopSidebar(
    currentRoute: NavRoute,
    playlists: List<Playlist>,
    tracksById: Map<String, Track>,
    uiController: SonoraUiController,
    isAuthenticated: Boolean,
    username: String?,
    onSelectRoute: (NavRoute) -> Unit,
    onCreatePlaylist: () -> Unit,
    onImportLocal: () -> Unit,
) {
    Surface(
        modifier = Modifier.width(SonoraSizes.sidebarWidth).fillMaxHeight(),
        color = SonoraColors.SidebarBg,
    ) {
        Row(modifier = Modifier.fillMaxHeight()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 14.dp, vertical = 16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    SonoraBrandMark(size = 32.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Sonora", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                        Text("Personal Hi-Fi", style = MaterialTheme.typography.labelSmall, color = SonoraColors.TextMuted)
                    }
                }

                Spacer(Modifier.height(14.dp))

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SidebarNavItem("Home", Icons.Filled.Home, currentRoute == NavRoute.Home) { onSelectRoute(NavRoute.Home) }
                    SidebarNavItem("Search", Icons.Filled.Search, currentRoute == NavRoute.Search) { onSelectRoute(NavRoute.Search) }
                    SidebarNavItem("Your Library", Icons.Filled.LibraryMusic, currentRoute == NavRoute.Library) { onSelectRoute(NavRoute.Library) }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = "LIBRARY",
                    style = MaterialTheme.typography.labelSmall,
                    color = SonoraColors.TextMuted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SidebarNavItem(
                        label = "Liked Songs",
                        icon = Icons.Filled.Favorite,
                        selected = currentRoute == NavRoute.LikedSongs,
                        activeTint = SonoraColors.RoseHeart,
                    ) {
                        onSelectRoute(NavRoute.LikedSongs)
                    }
                    SidebarNavItem("Recently Played", Icons.Filled.History, currentRoute == NavRoute.RecentlyPlayed) {
                        onSelectRoute(NavRoute.RecentlyPlayed)
                    }
                    SidebarNavItem("Recently Added", Icons.Filled.NewReleases, currentRoute == NavRoute.RecentlyAdded) {
                        onSelectRoute(NavRoute.RecentlyAdded)
                    }
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("PLAYLISTS", style = MaterialTheme.typography.labelSmall, color = SonoraColors.TextMuted)
                    IconButton(onClick = onCreatePlaylist, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = "New playlist",
                            tint = SonoraColors.TextSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (playlists.isEmpty()) {
                        item {
                            Text(
                                text = "Create a playlist to organize local and online tracks.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SonoraColors.TextMuted,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    } else {
                        items(playlists, key = { it.id }) { pl ->
                            val active = (currentRoute as? NavRoute.PlaylistDetail)?.playlistId == pl.id
                            val cover = pl.trackIds.firstNotNullOfOrNull { tracksById[it]?.effectiveArtworkUrlOrPath }
                            SidebarPlaylistItem(
                                playlist = pl,
                                coverArtPath = cover,
                                uiController = uiController,
                                selected = active,
                                onClick = { onSelectRoute(NavRoute.PlaylistDetail(pl.id)) },
                            )
                        }
                    }
                }

                HorizontalDivider(color = SonoraColors.Divider, modifier = Modifier.padding(vertical = 10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SidebarNavItem("Import Local Audio", Icons.Filled.FolderOpen, false, onClick = onImportLocal)
                    SidebarNavItem(
                        label = if (isAuthenticated) "Sync · ${username ?: "Connected"}" else "Server & Sync",
                        icon = Icons.Filled.CloudSync,
                        selected = currentRoute == NavRoute.SettingsSync,
                        trailingDotColor = if (isAuthenticated) SonoraColors.AuroraTeal else null,
                        onClick = { onSelectRoute(NavRoute.SettingsSync) },
                    )
                }
            }

            // Hairline vertical divider separating sidebar from canvas
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(SonoraColors.Divider),
            )
        }
    }
}

@Composable
private fun SidebarNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    activeTint: Color = SonoraColors.AuroraTeal,
    trailingDotColor: Color? = null,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val isHovered by hover.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = when {
            selected -> SonoraColors.ActiveOverlay
            isHovered -> SonoraColors.HoverOverlay
            else -> Color.Transparent
        },
        animationSpec = tween(140),
        label = "navItemBg",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SonoraRadii.sm))
            .background(bg)
            .hoverable(hover)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(SonoraRadii.pill))
                .background(if (selected) activeTint else Color.Transparent),
        )
        Spacer(Modifier.width(9.dp))
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                selected -> activeTint
                isHovered -> SonoraColors.TextPrimary
                else -> SonoraColors.TextSecondary
            },
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected || isHovered) SonoraColors.TextPrimary else SonoraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingDotColor != null) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(trailingDotColor),
            )
        }
    }
}

@Composable
private fun SidebarPlaylistItem(
    playlist: Playlist,
    coverArtPath: String?,
    uiController: SonoraUiController,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val isHovered by hover.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = when {
            selected -> SonoraColors.ActiveOverlay
            isHovered -> SonoraColors.HoverOverlay
            else -> Color.Transparent
        },
        animationSpec = tween(140),
        label = "plNavBg",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SonoraRadii.sm))
            .background(bg)
            .hoverable(hover)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkBox(
            coverArtPath = coverArtPath,
            seed = "pl:${playlist.id}:${playlist.name}",
            uiController = uiController,
            modifier = Modifier.size(26.dp),
            cornerRadius = 5.dp,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected || isHovered) SonoraColors.TextPrimary else SonoraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (playlist.trackIds.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = playlist.trackIds.size.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = SonoraColors.TextMuted,
            )
        }
    }
}

@Composable
private fun TrackOptionsDialog(
    track: Track,
    canUpload: Boolean,
    canSaveExternal: Boolean,
    canRemoveFromPlaylist: Boolean,
    onDismiss: () -> Unit,
    onViewDetails: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onSaveToLibrary: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onRemoveFromPlaylist: () -> Unit,
    onUpload: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SonoraColors.SurfaceCard,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = SonoraColors.TextPrimary)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProviderBadge(sourceType = track.sourceType, compact = true)
                    Text(
                        "${track.artist} · ${track.qualityLabel}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SonoraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DialogActionRow("Track Details & Licensing", Icons.Filled.Info, onViewDetails)
                DialogActionRow("Play Next", Icons.AutoMirrored.Filled.QueueMusic, onPlayNext)
                DialogActionRow("Add to Queue", Icons.AutoMirrored.Filled.PlaylistPlay, onAddToQueue)
                DialogActionRow(
                    if (track.isLiked) "Remove from Liked Songs" else "Add to Liked Songs",
                    if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    onToggleLike,
                )
                if (canSaveExternal) {
                    DialogActionRow("Save to Your Library", Icons.Filled.BookmarkBorder, onSaveToLibrary)
                }
                DialogActionRow("Add to Playlist", Icons.AutoMirrored.Filled.PlaylistAdd, onAddToPlaylist)
                if (canRemoveFromPlaylist) {
                    DialogActionRow("Remove from Playlist", Icons.Filled.Delete, onRemoveFromPlaylist)
                }
                if (canUpload) {
                    DialogActionRow("Upload to Sonora Server", Icons.Filled.CloudUpload, onUpload)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = SonoraColors.AuroraTeal) }
        },
    )
}

@Composable
private fun DialogActionRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = SonoraColors.TextPrimary)
    }
}

@Composable
private fun AddToPlaylistDialog(
    track: Track,
    playlists: List<Playlist>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Playlist) -> Unit,
    onCreateNew: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SonoraColors.SurfaceCard,
        title = { Text("Add \"${track.title}\" to Playlist", color = SonoraColors.TextPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (playlists.isEmpty()) {
                    Text("No playlists yet. Create one first!", color = SonoraColors.TextSecondary)
                } else {
                    playlists.forEach { pl ->
                        DialogActionRow("${pl.name} (${pl.trackIds.size})", Icons.AutoMirrored.Filled.PlaylistPlay) {
                            onSelectPlaylist(pl)
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onCreateNew) { Text("+ New Playlist", color = SonoraColors.AuroraTeal) }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = SonoraColors.TextSecondary) }
        },
    )
}

@Composable
private fun PlaylistEditorDialog(
    title: String,
    initialName: String,
    initialDescription: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var description by remember { mutableStateOf(initialDescription) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SonoraColors.SurfaceCard,
        title = { Text(title, color = SonoraColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = SonoraColors.TextSecondary) }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, description) },
                enabled = name.isNotBlank(),
            ) {
                Text(confirmLabel, color = SonoraColors.AuroraTeal, fontWeight = FontWeight.Bold)
            }
        },
    )
}
