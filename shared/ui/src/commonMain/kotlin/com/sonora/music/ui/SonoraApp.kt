package com.sonora.music.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.sonora.music.ui.components.CompactMiniPlayer
import com.sonora.music.ui.components.DesktopPlaybackBar
import com.sonora.music.ui.components.QueuePanel
import com.sonora.music.ui.components.SonoraBrandMark
import com.sonora.music.ui.screens.CollectionDetailScreen
import com.sonora.music.ui.screens.HomeScreen
import com.sonora.music.ui.screens.LibraryScreen
import com.sonora.music.ui.screens.NowPlayingScreen
import com.sonora.music.ui.screens.SearchScreen
import com.sonora.music.ui.screens.SettingsSyncScreen
import com.sonora.music.ui.state.NavRoute
import com.sonora.music.ui.state.PlatformUiCallbacks
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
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
                                    snapshot = snapshot,
                                    uiController = uiController,
                                    callbacks = callbacks,
                                    isWide = isWide,
                                )

                                NavRoute.Search -> SearchScreen(
                                    query = uiState.searchQuery,
                                    results = uiState.searchResults,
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
                    onToggleLike = { uiController.toggleLikeAndAutoSync(it) },
                    onVolumeChange = { container.playbackCoordinator.setVolume(it) },
                    onToggleMute = { container.playbackCoordinator.toggleMute() },
                    onOpenQueue = { uiController.setQueueVisible(true) },
                    onAddToPlaylist = { snapshot.currentTrack?.let { uiController.openAddToPlaylist(it) } },
                    onMoreOptions = { snapshot.currentTrack?.let { uiController.openTrackOptions(it) } },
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
                TrackOptionsDialog(
                    track = target,
                    canUpload = target.sourceType == AudioSourceType.LOCAL && session.isAuthenticated && callbacks.onUploadTrackToServer != null,
                    onDismiss = { uiController.openTrackOptions(null) },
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
                        uiController.toggleLikeAndAutoSync(target.id)
                        uiController.openTrackOptions(null)
                    },
                    onAddToPlaylist = { uiController.openAddToPlaylist(target) },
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
    isAuthenticated: Boolean,
    username: String?,
    onSelectRoute: (NavRoute) -> Unit,
    onCreatePlaylist: () -> Unit,
    onImportLocal: () -> Unit,
) {
    Surface(
        modifier = Modifier.width(248.dp).fillMaxHeight(),
        color = SonoraColors.SidebarBg,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            ) {
                SonoraBrandMark(size = 34.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Sonora", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                    Text("Personal Hi-Fi", style = MaterialTheme.typography.labelSmall, color = SonoraColors.AuroraTeal)
                }
            }

            Spacer(Modifier.height(10.dp))

            SidebarNavItem("Home", Icons.Filled.Home, currentRoute == NavRoute.Home) { onSelectRoute(NavRoute.Home) }
            SidebarNavItem("Search", Icons.Filled.Search, currentRoute == NavRoute.Search) { onSelectRoute(NavRoute.Search) }
            SidebarNavItem("Your Library", Icons.Filled.LibraryMusic, currentRoute == NavRoute.Library) { onSelectRoute(NavRoute.Library) }

            HorizontalDivider(color = SonoraColors.Divider, modifier = Modifier.padding(vertical = 10.dp))

            SidebarNavItem("Liked Songs", Icons.Filled.Favorite, currentRoute == NavRoute.LikedSongs, SonoraColors.RoseHeart) {
                onSelectRoute(NavRoute.LikedSongs)
            }
            SidebarNavItem("Recently Played", Icons.Filled.History, currentRoute == NavRoute.RecentlyPlayed) {
                onSelectRoute(NavRoute.RecentlyPlayed)
            }
            SidebarNavItem("Recently Added", Icons.Filled.NewReleases, currentRoute == NavRoute.RecentlyAdded) {
                onSelectRoute(NavRoute.RecentlyAdded)
            }

            HorizontalDivider(color = SonoraColors.Divider, modifier = Modifier.padding(vertical = 10.dp))

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("PLAYLISTS", style = MaterialTheme.typography.labelSmall, color = SonoraColors.TextMuted)
                TextButton(onClick = onCreatePlaylist) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(16.dp))
                    Text("New", color = SonoraColors.AuroraTeal, style = MaterialTheme.typography.labelSmall)
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(playlists, key = { it.id }) { pl ->
                    val active = (currentRoute as? NavRoute.PlaylistDetail)?.playlistId == pl.id
                    SidebarNavItem(pl.name, Icons.AutoMirrored.Filled.PlaylistPlay, active) {
                        onSelectRoute(NavRoute.PlaylistDetail(pl.id))
                    }
                }
            }

            HorizontalDivider(color = SonoraColors.Divider, modifier = Modifier.padding(vertical = 8.dp))

            SidebarNavItem("Import Local Audio", Icons.Filled.FolderOpen, false, SonoraColors.AuroraTeal, onClick = onImportLocal)
            SidebarNavItem(
                label = if (isAuthenticated) "Sync · ${username ?: "Connected"}" else "Server & Sync",
                icon = Icons.Filled.CloudSync,
                selected = currentRoute == NavRoute.SettingsSync,
                iconTint = if (isAuthenticated) SonoraColors.AuroraTeal else SonoraColors.ElectricViolet,
                onClick = { onSelectRoute(NavRoute.SettingsSync) },
            )
        }
    }
}

@Composable
private fun SidebarNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    iconTint: Color? = null,
    onClick: () -> Unit,
) {
    val bg = if (selected) SonoraColors.SurfaceElevated else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint ?: if (selected) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) SonoraColors.TextPrimary else SonoraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TrackOptionsDialog(
    track: Track,
    canUpload: Boolean,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onUpload: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SonoraColors.SurfaceCard,
        title = {
            Column {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = SonoraColors.TextPrimary)
                Text("${track.artist} · ${track.qualityLabel}", style = MaterialTheme.typography.bodyMedium, color = SonoraColors.TextSecondary)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DialogActionRow("Play Next", Icons.AutoMirrored.Filled.QueueMusic, onPlayNext)
                DialogActionRow("Add to Queue", Icons.AutoMirrored.Filled.PlaylistPlay, onAddToQueue)
                DialogActionRow(
                    if (track.isLiked) "Remove from Liked Songs" else "Add to Liked Songs",
                    if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    onToggleLike,
                )
                DialogActionRow("Add to Playlist", Icons.AutoMirrored.Filled.PlaylistAdd, onAddToPlaylist)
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
