package com.sonora.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.Album
import com.sonora.music.core.model.Artist
import com.sonora.music.core.model.LibrarySortOrder
import com.sonora.music.core.model.PlaybackSnapshot
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.SearchResults
import com.sonora.music.core.model.Track
import com.sonora.music.ui.components.AlbumCard
import com.sonora.music.ui.components.ArtistCard
import com.sonora.music.ui.components.ArtworkBox
import com.sonora.music.ui.components.EmptyLibraryBanner
import com.sonora.music.ui.components.PlaylistCard
import com.sonora.music.ui.components.SonoraBrandMark
import com.sonora.music.ui.components.TrackRow
import com.sonora.music.ui.state.LibraryTab
import com.sonora.music.ui.state.NavRoute
import com.sonora.music.ui.state.PlatformUiCallbacks
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors

@Composable
fun HomeScreen(
    tracks: List<Track>,
    albums: List<Album>,
    playlists: List<Playlist>,
    likedCount: Int,
    recentlyPlayed: List<Track>,
    recentlyAdded: List<Track>,
    snapshot: PlaybackSnapshot,
    uiController: SonoraUiController,
    callbacks: PlatformUiCallbacks,
    isWide: Boolean,
) {
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isWide) {
                        SonoraBrandMark(size = 34.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Column {
                        Text(
                            text = "Welcome back",
                            style = MaterialTheme.typography.headlineLarge,
                            color = SonoraColors.TextPrimary,
                        )
                        Text(
                            text = "${tracks.size} songs · ${albums.size} albums · ${playlists.size} playlists",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SonoraColors.TextSecondary,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = callbacks.onImportFilesOrFolder,
                        shape = RoundedCornerShape(22.dp),
                        color = SonoraColors.SurfaceElevated,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import", style = MaterialTheme.typography.labelLarge, color = SonoraColors.TextPrimary)
                        }
                    }
                    if (!isWide) {
                        Surface(
                            onClick = { uiController.navigateTo(NavRoute.SettingsSync) },
                            shape = RoundedCornerShape(22.dp),
                            color = SonoraColors.SurfaceElevated,
                        ) {
                            Icon(
                                Icons.Filled.CloudSync,
                                contentDescription = "Sync",
                                tint = SonoraColors.ElectricViolet,
                                modifier = Modifier.padding(8.dp).size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        // Quick-access 2x2 tiles
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QuickTile(
                        title = "Liked Songs",
                        subtitle = "$likedCount tracks",
                        icon = Icons.Filled.Favorite,
                        accent = SonoraColors.RoseHeart,
                        onClick = { uiController.navigateTo(NavRoute.LikedSongs) },
                        modifier = Modifier.weight(1f),
                    )
                    QuickTile(
                        title = "Recently Played",
                        subtitle = "${recentlyPlayed.size} tracks",
                        icon = Icons.Filled.History,
                        accent = SonoraColors.AuroraTeal,
                        onClick = { uiController.navigateTo(NavRoute.RecentlyPlayed) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QuickTile(
                        title = "Recently Added",
                        subtitle = "${recentlyAdded.size} tracks",
                        icon = Icons.Filled.NewReleases,
                        accent = SonoraColors.ElectricViolet,
                        onClick = { uiController.navigateTo(NavRoute.RecentlyAdded) },
                        modifier = Modifier.weight(1f),
                    )
                    QuickTile(
                        title = "Shuffle All",
                        subtitle = if (tracks.isEmpty()) "Import music" else "${tracks.size} songs",
                        icon = Icons.Filled.Shuffle,
                        accent = SonoraColors.AmberBadge,
                        onClick = {
                            if (tracks.isNotEmpty()) {
                                if (!snapshot.shuffleEnabled) {
                                    uiController.container.playbackCoordinator.toggleShuffle()
                                }
                                uiController.container.playbackCoordinator.playTracks(tracks, 0)
                            } else {
                                callbacks.onImportFilesOrFolder()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (tracks.isEmpty()) {
            item {
                EmptyLibraryBanner(
                    onImportLocal = callbacks.onImportFilesOrFolder,
                    onScanDefault = callbacks.onScanDefaultLibrary,
                    onOpenSync = { uiController.navigateTo(NavRoute.SettingsSync) },
                )
            }
        }

        if (recentlyPlayed.isNotEmpty()) {
            item {
                SectionHeader("Recently Played", actionLabel = "See all") {
                    uiController.navigateTo(NavRoute.RecentlyPlayed)
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recentlyPlayed.take(12), key = { "rp_${it.id}" }) { track ->
                        TrackShelfCard(
                            track = track,
                            uiController = uiController,
                            onClick = { uiController.container.playbackCoordinator.playTracks(recentlyPlayed, recentlyPlayed.indexOf(track)) },
                        )
                    }
                }
            }
        }

        if (recentlyAdded.isNotEmpty()) {
            item {
                SectionHeader("Recently Added", actionLabel = "See all") {
                    uiController.navigateTo(NavRoute.RecentlyAdded)
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recentlyAdded.take(12), key = { "ra_${it.id}" }) { track ->
                        TrackShelfCard(
                            track = track,
                            uiController = uiController,
                            onClick = { uiController.container.playbackCoordinator.playTracks(recentlyAdded, recentlyAdded.indexOf(track)) },
                        )
                    }
                }
            }
        }

        if (playlists.isNotEmpty()) {
            item {
                SectionHeader("Your Playlists", actionLabel = "New") {
                    uiController.setCreatePlaylistDialogOpen(true)
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(playlists, key = { it.id }) { pl ->
                        val cover = pl.trackIds.firstNotNullOfOrNull { tracksById[it]?.coverArtPath }
                        PlaylistCard(
                            playlist = pl,
                            coverArtPath = cover,
                            uiController = uiController,
                            onClick = { uiController.navigateTo(NavRoute.PlaylistDetail(pl.id)) },
                            onPlayClick = {
                                val plTracks = uiController.container.libraryRepository.getTracksForPlaylist(pl)
                                if (plTracks.isNotEmpty()) uiController.container.playbackCoordinator.playTracks(plTracks, 0)
                            },
                            modifier = Modifier.width(164.dp),
                        )
                    }
                }
            }
        }

        if (albums.isNotEmpty()) {
            item {
                SectionHeader("Albums in Your Library", actionLabel = "Browse") {
                    uiController.selectLibraryTab(LibraryTab.ALBUMS)
                    uiController.navigateTo(NavRoute.Library)
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(albums.take(12), key = { it.id }) { album ->
                        AlbumCard(
                            album = album,
                            uiController = uiController,
                            onClick = { uiController.navigateTo(NavRoute.AlbumDetail(album.id)) },
                            onPlayClick = { uiController.container.playbackCoordinator.playTracks(album.tracks, 0) },
                            modifier = Modifier.width(164.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = SonoraColors.SurfaceElevated,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.85f), accent.copy(alpha = 0.35f)))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = SonoraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SonoraColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TrackShelfCard(
    track: Track,
    uiController: SonoraUiController,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .width(152.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = SonoraColors.SurfaceElevated,
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            ArtworkBox(
                coverArtPath = track.coverArtPath,
                seed = "${track.album}:${track.artist}",
                uiController = uiController,
                modifier = Modifier.fillMaxWidth().height(132.dp),
                cornerRadius = 10.dp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = SonoraColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = SonoraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = SonoraColors.TextPrimary,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, color = SonoraColors.AuroraTeal)
            }
        }
    }
}

@Composable
fun SearchScreen(
    query: String,
    results: SearchResults,
    snapshot: PlaybackSnapshot,
    tracksById: Map<String, Track>,
    uiController: SonoraUiController,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Text(
            text = "Search",
            style = MaterialTheme.typography.headlineLarge,
            color = SonoraColors.TextPrimary,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { uiController.updateSearchQuery(it) },
            placeholder = { Text("Songs, albums, artists, genres, playlists...", color = SonoraColors.TextMuted) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = SonoraColors.AuroraTeal) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { uiController.updateSearchQuery("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = "Clear", tint = SonoraColors.TextSecondary)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SonoraColors.AuroraTeal,
                unfocusedBorderColor = SonoraColors.Divider,
                focusedContainerColor = SonoraColors.SurfaceElevated,
                unfocusedContainerColor = SonoraColors.SurfaceElevated,
                focusedTextColor = SonoraColors.TextPrimary,
                unfocusedTextColor = SonoraColors.TextPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))

        if (query.isBlank()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = SonoraColors.TextMuted, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Find anything in your library", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextSecondary)
                    Text("Searches both local audio files and your Sonora server.", style = MaterialTheme.typography.bodyMedium, color = SonoraColors.TextMuted)
                }
            }
        } else if (results.isEmpty) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                Text("No matches for \"$query\"", style = MaterialTheme.typography.titleMedium, color = SonoraColors.TextSecondary)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (results.tracks.isNotEmpty()) {
                    item {
                        Text("Songs (${results.tracks.size})", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                    }
                    itemsIndexed(results.tracks, key = { _, t -> "sr_t_${t.id}" }) { idx, track ->
                        TrackRow(
                            track = track,
                            isCurrentTrack = snapshot.currentTrack?.id == track.id,
                            isPlaying = snapshot.isPlaying,
                            uiController = uiController,
                            onClick = { uiController.container.playbackCoordinator.playTracks(results.tracks, idx) },
                            onToggleLike = { uiController.toggleLikeAndAutoSync(track.id) },
                            onMoreClick = { uiController.openTrackOptions(track) },
                        )
                    }
                }
                if (results.albums.isNotEmpty()) {
                    item {
                        Text("Albums", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(results.albums, key = { it.id }) { album ->
                                AlbumCard(
                                    album = album,
                                    uiController = uiController,
                                    onClick = { uiController.navigateTo(NavRoute.AlbumDetail(album.id)) },
                                    onPlayClick = { uiController.container.playbackCoordinator.playTracks(album.tracks, 0) },
                                    modifier = Modifier.width(156.dp),
                                )
                            }
                        }
                    }
                }
                if (results.artists.isNotEmpty()) {
                    item {
                        Text("Artists", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(results.artists, key = { it.id }) { artist ->
                                ArtistCard(
                                    artist = artist,
                                    uiController = uiController,
                                    onClick = { uiController.navigateTo(NavRoute.ArtistDetail(artist.id)) },
                                    modifier = Modifier.width(148.dp),
                                )
                            }
                        }
                    }
                }
                if (results.playlists.isNotEmpty()) {
                    item {
                        Text("Playlists", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(results.playlists, key = { it.id }) { pl ->
                                val cover = pl.trackIds.firstNotNullOfOrNull { tracksById[it]?.coverArtPath }
                                PlaylistCard(
                                    playlist = pl,
                                    coverArtPath = cover,
                                    uiController = uiController,
                                    onClick = { uiController.navigateTo(NavRoute.PlaylistDetail(pl.id)) },
                                    onPlayClick = {
                                        val plTracks = uiController.container.libraryRepository.getTracksForPlaylist(pl)
                                        if (plTracks.isNotEmpty()) uiController.container.playbackCoordinator.playTracks(plTracks, 0)
                                    },
                                    modifier = Modifier.width(156.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(
    selectedTab: LibraryTab,
    sortOrder: LibrarySortOrder,
    tracks: List<Track>,
    albums: List<Album>,
    artists: List<Artist>,
    playlists: List<Playlist>,
    snapshot: PlaybackSnapshot,
    uiController: SonoraUiController,
    callbacks: PlatformUiCallbacks,
) {
    var sortMenuOpen by remember { mutableStateOf(false) }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }

    val sortedTracks = remember(tracks, sortOrder) {
        when (sortOrder) {
            LibrarySortOrder.RECENTLY_ADDED -> tracks.sortedByDescending { it.addedAt }
            LibrarySortOrder.TITLE -> tracks.sortedBy { it.title.lowercase() }
            LibrarySortOrder.ARTIST -> tracks.sortedWith(compareBy<Track> { it.artist.lowercase() }.thenBy { it.title.lowercase() })
            LibrarySortOrder.ALBUM -> tracks.sortedWith(compareBy<Track> { it.album.lowercase() }.thenBy { it.trackNumber })
            LibrarySortOrder.DURATION -> tracks.sortedByDescending { it.durationMs }
        }
    }
    val likedTracks = remember(sortedTracks) { sortedTracks.filter { it.isLiked } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Your Library", style = MaterialTheme.typography.headlineLarge, color = SonoraColors.TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = callbacks.onImportFilesOrFolder) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import", color = SonoraColors.TextPrimary)
                }
                Button(
                    onClick = { uiController.setCreatePlaylistDialogOpen(true) },
                    colors = ButtonDefaults.buttonColors(containerColor = SonoraColors.AuroraTeal, contentColor = Color(0xFF041A15)),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Playlist", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Filter chips + sort menu
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(LibraryTab.entries) { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { uiController.selectLibraryTab(tab) },
                        label = { Text(tab.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SonoraColors.AuroraTeal,
                            selectedLabelColor = Color(0xFF041A15),
                            containerColor = SonoraColors.SurfaceElevated,
                            labelColor = SonoraColors.TextSecondary,
                        ),
                    )
                }
            }
            if (selectedTab == LibraryTab.SONGS || selectedTab == LibraryTab.LIKED) {
                Box {
                    TextButton(onClick = { sortMenuOpen = true }) {
                        Text(sortOrder.label, color = SonoraColors.AuroraTeal)
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false },
                        containerColor = SonoraColors.SurfaceCard,
                    ) {
                        LibrarySortOrder.entries.forEach { order ->
                            DropdownMenuItem(
                                text = { Text(order.label, color = SonoraColors.TextPrimary) },
                                onClick = {
                                    uiController.setSortOrder(order)
                                    sortMenuOpen = false
                                },
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        when (selectedTab) {
            LibraryTab.SONGS -> {
                if (sortedTracks.isEmpty()) {
                    EmptyLibraryBanner(
                        onImportLocal = callbacks.onImportFilesOrFolder,
                        onScanDefault = callbacks.onScanDefaultLibrary,
                        onOpenSync = { uiController.navigateTo(NavRoute.SettingsSync) },
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(sortedTracks, key = { _, t -> t.id }) { idx, track ->
                            TrackRow(
                                track = track,
                                isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                isPlaying = snapshot.isPlaying,
                                uiController = uiController,
                                indexLabel = "${idx + 1}",
                                onClick = { uiController.container.playbackCoordinator.playTracks(sortedTracks, idx) },
                                onToggleLike = { uiController.toggleLikeAndAutoSync(track.id) },
                                onMoreClick = { uiController.openTrackOptions(track) },
                            )
                        }
                    }
                }
            }

            LibraryTab.LIKED -> {
                if (likedTracks.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text("Tap the heart on any song to build your Liked Songs.", color = SonoraColors.TextSecondary)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(likedTracks, key = { _, t -> "lk_${t.id}" }) { idx, track ->
                            TrackRow(
                                track = track,
                                isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                isPlaying = snapshot.isPlaying,
                                uiController = uiController,
                                indexLabel = "${idx + 1}",
                                onClick = { uiController.container.playbackCoordinator.playTracks(likedTracks, idx) },
                                onToggleLike = { uiController.toggleLikeAndAutoSync(track.id) },
                                onMoreClick = { uiController.openTrackOptions(track) },
                            )
                        }
                    }
                }
            }

            LibraryTab.ALBUMS -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 158.dp),
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(albums, key = { it.id }) { album ->
                        AlbumCard(
                            album = album,
                            uiController = uiController,
                            onClick = { uiController.navigateTo(NavRoute.AlbumDetail(album.id)) },
                            onPlayClick = { uiController.container.playbackCoordinator.playTracks(album.tracks, 0) },
                        )
                    }
                }
            }

            LibraryTab.ARTISTS -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 150.dp),
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(artists, key = { it.id }) { artist ->
                        ArtistCard(
                            artist = artist,
                            uiController = uiController,
                            onClick = { uiController.navigateTo(NavRoute.ArtistDetail(artist.id)) },
                        )
                    }
                }
            }

            LibraryTab.PLAYLISTS -> {
                if (playlists.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("No playlists yet", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextSecondary)
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { uiController.setCreatePlaylistDialogOpen(true) },
                                colors = ButtonDefaults.buttonColors(containerColor = SonoraColors.AuroraTeal, contentColor = Color(0xFF041A15)),
                            ) {
                                Text("Create Your First Playlist")
                            }
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 160.dp),
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(playlists, key = { it.id }) { pl ->
                            val cover = pl.trackIds.firstNotNullOfOrNull { tracksById[it]?.coverArtPath }
                            PlaylistCard(
                                playlist = pl,
                                coverArtPath = cover,
                                uiController = uiController,
                                onClick = { uiController.navigateTo(NavRoute.PlaylistDetail(pl.id)) },
                                onPlayClick = {
                                    val plTracks = uiController.container.libraryRepository.getTracksForPlaylist(pl)
                                    if (plTracks.isNotEmpty()) uiController.container.playbackCoordinator.playTracks(plTracks, 0)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
