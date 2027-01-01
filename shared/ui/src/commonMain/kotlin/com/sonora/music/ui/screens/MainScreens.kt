package com.sonora.music.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.Album
import com.sonora.music.core.model.Artist
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.CatalogProviderError
import com.sonora.music.core.model.ExternalCatalogCollection
import com.sonora.music.core.model.LibrarySortOrder
import com.sonora.music.core.model.MusicProviderId
import com.sonora.music.core.model.PlaybackSnapshot
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.SearchMatchTier
import com.sonora.music.core.model.SearchResults
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
import com.sonora.music.ui.components.AlbumCard
import com.sonora.music.ui.components.ArtistCard
import com.sonora.music.ui.components.ArtworkBox
import com.sonora.music.ui.components.EmptyDiscoverSectionCard
import com.sonora.music.ui.components.EmptyLibraryBanner
import com.sonora.music.ui.components.FeaturedSpotlightBanner
import com.sonora.music.ui.components.LoadMoreShelfCard
import com.sonora.music.ui.components.OnlineCollectionCard
import com.sonora.music.ui.components.OnlineTrackCard
import com.sonora.music.ui.components.PlaylistCard
import com.sonora.music.ui.components.ProviderErrorCard
import com.sonora.music.ui.components.SignInDiscoverPrompt
import com.sonora.music.ui.components.SkeletonCardRow
import com.sonora.music.ui.components.SkeletonTrackList
import com.sonora.music.ui.components.SonoraBrandMark
import com.sonora.music.ui.components.SubtleProviderCaption
import com.sonora.music.ui.components.TrackRow
import com.sonora.music.ui.components.VersionTag
import com.sonora.music.ui.state.DiscoverUiState
import com.sonora.music.ui.state.LibraryTab
import com.sonora.music.ui.state.NavRoute
import com.sonora.music.ui.state.PlatformUiCallbacks
import com.sonora.music.ui.state.SearchSourceFilter
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.SonoraRadii
import com.sonora.music.ui.theme.SonoraSizes
import com.sonora.music.ui.theme.SonoraSpacing
import kotlinx.coroutines.launch

/**
 * Computes responsive music card widths so wide desktop monitors comfortably show
 * 5–6 generously proportioned cards (Apple Music / Spotify density) instead of 9+ cramped cards.
 */
internal fun computeResponsiveCardWidth(availableWidth: Dp, horizontalPadding: Dp): Dp {
    val contentWidth = (minOf(availableWidth, SonoraSizes.contentMaxWidth) - horizontalPadding * 2).coerceAtLeast(300.dp)
    val gap = 12.dp
    return when {
        contentWidth >= 1220.dp -> ((contentWidth - gap * 5) / 6f).coerceIn(196.dp, 232.dp)
        contentWidth >= 900.dp -> ((contentWidth - gap * 4) / 5f).coerceIn(180.dp, 218.dp)
        contentWidth >= 620.dp -> ((contentWidth - gap * 3) / 4f).coerceIn(168.dp, 198.dp)
        else -> 158.dp
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    tracks: List<Track>,
    albums: List<Album>,
    playlists: List<Playlist>,
    likedCount: Int,
    recentlyPlayed: List<Track>,
    recentlyAdded: List<Track>,
    discover: DiscoverUiState,
    session: UserSession,
    snapshot: PlaybackSnapshot,
    uiController: SonoraUiController,
    callbacks: PlatformUiCallbacks,
    isWide: Boolean,
) {
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val likedTracks = remember(tracks) { tracks.filter { it.isLiked } }
    val featuredPicks = remember(discover.audiusTrending.items, discover.jamendoPopular.items, recentlyPlayed, tracks) {
        buildList {
            discover.audiusTrending.items.firstOrNull()?.let { add(it) }
            discover.jamendoPopular.items.firstOrNull()?.let { add(it) }
            if (isEmpty()) {
                recentlyPlayed.firstOrNull()?.let { add(it) } ?: tracks.firstOrNull()?.let { add(it) }
            }
        }
    }
    var selectedFeaturedIndex by remember { mutableIntStateOf(0) }
    val safeFeaturedIndex = if (featuredPicks.isEmpty()) 0 else selectedFeaturedIndex.coerceIn(0, featuredPicks.lastIndex)

    LaunchedEffect(session.isAuthenticated, session.serverUrl) {
        if (session.isAuthenticated) {
            uiController.loadDiscoverSections(forceRefresh = false)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val horizontalPad = if (isWide) SonoraSpacing.pageHorizontalDesktop else SonoraSpacing.pageHorizontalCompact
        val cardWidth = computeResponsiveCardWidth(maxWidth, horizontalPad)
        val audiusRowState = rememberLazyListState()
        val jamendoRowState = rememberLazyListState()
        val archiveRowState = rememberLazyListState()
        val recentPlayedRowState = rememberLazyListState()
        val recentAddedRowState = rememberLazyListState()
        val likedRowState = rememberLazyListState()
        val playlistRowState = rememberLazyListState()
        val albumRowState = rememberLazyListState()

        PullToRefreshBox(
            isRefreshing = discover.isRefreshing,
            onRefresh = { uiController.loadDiscoverSections(forceRefresh = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = SonoraSizes.contentMaxWidth)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = if (isWide) 20.dp else 14.dp),
                    verticalArrangement = Arrangement.spacedBy(if (isWide) 22.dp else 20.dp),
                ) {
                    // Editorial Page Header (no misleading "0 songs · 0 albums · 0 playlists")
                    item(key = "home_header") {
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
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Discover",
                                        style = MaterialTheme.typography.headlineLarge,
                                        color = SonoraColors.TextPrimary,
                                    )
                                    val subtitle = when {
                                        session.isAuthenticated && tracks.isNotEmpty() ->
                                            "Audius, Jamendo & Internet Archive · ${tracks.size} in your library"
                                        session.isAuthenticated ->
                                            "Trending music & live collections across Audius, Jamendo and Internet Archive"
                                        tracks.isNotEmpty() ->
                                            "${tracks.size} ${if (tracks.size == 1) "song" else "songs"} in your personal library"
                                        else ->
                                            "Import local music or connect your Sonora server to stream online"
                                    }
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SonoraColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (session.isAuthenticated) {
                                    Surface(
                                        onClick = { uiController.loadDiscoverSections(forceRefresh = true) },
                                        shape = RoundedCornerShape(SonoraRadii.pill),
                                        color = SonoraColors.SurfaceElevated,
                                        border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = if (isWide) 12.dp else 9.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(
                                                Icons.Filled.Refresh,
                                                contentDescription = "Refresh discovery",
                                                tint = SonoraColors.TextSecondary,
                                                modifier = Modifier.size(17.dp),
                                            )
                                            if (isWide) {
                                                Text("Refresh", style = MaterialTheme.typography.labelLarge, color = SonoraColors.TextPrimary)
                                            }
                                        }
                                    }
                                }
                                if (!isWide) {
                                    Surface(
                                        onClick = callbacks.onImportFilesOrFolder,
                                        shape = RoundedCornerShape(SonoraRadii.pill),
                                        color = SonoraColors.SurfaceElevated,
                                    ) {
                                        Icon(
                                            Icons.Filled.FolderOpen,
                                            contentDescription = "Import",
                                            tint = SonoraColors.AuroraTeal,
                                            modifier = Modifier.padding(9.dp).size(19.dp),
                                        )
                                    }
                                    Surface(
                                        onClick = { uiController.navigateTo(NavRoute.SettingsSync) },
                                        shape = RoundedCornerShape(SonoraRadii.pill),
                                        color = SonoraColors.SurfaceElevated,
                                    ) {
                                        Icon(
                                            Icons.Filled.CloudSync,
                                            contentDescription = "Sync",
                                            tint = if (session.isAuthenticated) SonoraColors.AuroraTeal else SonoraColors.ElectricViolet,
                                            modifier = Modifier.padding(9.dp).size(19.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Featured Editorial Spotlight (real provider tracks, zero fake promotional content)
                    if (featuredPicks.isNotEmpty()) {
                        item(key = "home_featured") {
                            val activeFeatured = featuredPicks[safeFeaturedIndex]
                            val upNext = remember(activeFeatured.id, discover.audiusTrending.items, discover.jamendoPopular.items) {
                                val pool = when (activeFeatured.sourceType) {
                                    AudioSourceType.JAMENDO -> discover.jamendoPopular.items
                                    else -> discover.audiusTrending.items
                                }
                                pool.filter { it.id != activeFeatured.id }.take(3)
                            }
                            FeaturedSpotlightBanner(
                                featuredTracks = featuredPicks,
                                selectedIndex = safeFeaturedIndex,
                                onSelectIndex = { selectedFeaturedIndex = it },
                                uiController = uiController,
                                isWide = isWide,
                                onPlay = { uiController.container.playbackCoordinator.playSingleTrack(it) },
                                onOpenDetails = { uiController.navigateTo(NavRoute.TrackDetail(it)) },
                                onToggleLike = { uiController.toggleLikeTrack(it) },
                                upNextTracks = upNext,
                            )
                        }
                    }

                    // Sleek, Low-Height Quick Access Strip (Liked Songs, Recently Played, Recently Added, Your Playlists)
                    item(key = "home_quick_access") {
                        if (isWide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CompactQuickShortcut(
                                    title = "Liked Songs",
                                    count = likedCount,
                                    icon = Icons.Filled.Favorite,
                                    accent = SonoraColors.RoseHeart,
                                    onClick = { uiController.navigateTo(NavRoute.LikedSongs) },
                                    modifier = Modifier.weight(1f),
                                )
                                CompactQuickShortcut(
                                    title = "Recently Played",
                                    count = recentlyPlayed.size,
                                    icon = Icons.Filled.History,
                                    accent = SonoraColors.AuroraTeal,
                                    onClick = { uiController.navigateTo(NavRoute.RecentlyPlayed) },
                                    modifier = Modifier.weight(1f),
                                )
                                CompactQuickShortcut(
                                    title = "Recently Added",
                                    count = recentlyAdded.size,
                                    icon = Icons.Filled.NewReleases,
                                    accent = SonoraColors.ElectricViolet,
                                    onClick = { uiController.navigateTo(NavRoute.RecentlyAdded) },
                                    modifier = Modifier.weight(1f),
                                )
                                CompactQuickShortcut(
                                    title = "Your Playlists",
                                    count = playlists.size,
                                    icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                                    accent = SonoraColors.AmberBadge,
                                    onClick = {
                                        uiController.selectLibraryTab(LibraryTab.PLAYLISTS)
                                        uiController.navigateTo(NavRoute.Library)
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    CompactQuickShortcut(
                                        title = "Liked Songs",
                                        count = likedCount,
                                        icon = Icons.Filled.Favorite,
                                        accent = SonoraColors.RoseHeart,
                                        onClick = { uiController.navigateTo(NavRoute.LikedSongs) },
                                        modifier = Modifier.weight(1f),
                                    )
                                    CompactQuickShortcut(
                                        title = "Recently Played",
                                        count = recentlyPlayed.size,
                                        icon = Icons.Filled.History,
                                        accent = SonoraColors.AuroraTeal,
                                        onClick = { uiController.navigateTo(NavRoute.RecentlyPlayed) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    CompactQuickShortcut(
                                        title = "Recently Added",
                                        count = recentlyAdded.size,
                                        icon = Icons.Filled.NewReleases,
                                        accent = SonoraColors.ElectricViolet,
                                        onClick = { uiController.navigateTo(NavRoute.RecentlyAdded) },
                                        modifier = Modifier.weight(1f),
                                    )
                                    CompactQuickShortcut(
                                        title = "Your Playlists",
                                        count = playlists.size,
                                        icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                                        accent = SonoraColors.AmberBadge,
                                        onClick = {
                                            uiController.selectLibraryTab(LibraryTab.PLAYLISTS)
                                            uiController.navigateTo(NavRoute.Library)
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    // Online Discovery Shelves
                    if (!session.isAuthenticated) {
                        item(key = "home_signin_prompt") {
                            SignInDiscoverPrompt(
                                onConnectServer = { uiController.navigateTo(NavRoute.SettingsSync) },
                            )
                        }
                    } else {
                        // 1. Audius Trending
                        item(key = "shelf_audius") {
                            val section = discover.audiusTrending
                            EditorialShelfHeader(
                                title = "Audius Trending",
                                listState = audiusRowState,
                                showScrollArrows = isWide && section.items.isNotEmpty(),
                                actionLabel = "See all",
                                onAction = {
                                    uiController.selectSearchSourceFilter(SearchSourceFilter.AUDIUS)
                                    uiController.navigateTo(NavRoute.Search)
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                            when {
                                section.isLoading && section.items.isEmpty() -> SkeletonCardRow(cardWidth = cardWidth)
                                section.error != null && section.items.isEmpty() -> ProviderErrorCard(
                                    providerLabel = "Audius",
                                    message = section.error,
                                    onRetry = { uiController.retryDiscoverProvider(MusicProviderId.AUDIUS) },
                                )
                                section.items.isEmpty() -> EmptyDiscoverSectionCard(
                                    message = "No trending Audius tracks available right now.",
                                    onRetry = { uiController.retryDiscoverProvider(MusicProviderId.AUDIUS) },
                                )
                                else -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (section.error != null) {
                                            ProviderErrorCard(
                                                providerLabel = "Audius",
                                                message = section.error,
                                                onRetry = { uiController.retryDiscoverProvider(MusicProviderId.AUDIUS) },
                                            )
                                        }
                                        LazyRow(
                                            state = audiusRowState,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            itemsIndexed(section.items, key = { idx, t -> "aud_${t.id}_$idx" }) { idx, track ->
                                                OnlineTrackCard(
                                                    track = track,
                                                    isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                                    uiController = uiController,
                                                    cardWidth = cardWidth,
                                                    showHoverOnlyPlay = isWide,
                                                    onCardClick = { uiController.navigateTo(NavRoute.TrackDetail(track)) },
                                                    onPlayClick = { uiController.container.playbackCoordinator.playTracks(section.items, idx) },
                                                    onMoreClick = { uiController.openTrackOptions(track) },
                                                )
                                            }
                                            if (section.hasMore || section.isLoadingMore || section.loadMoreError != null) {
                                                item(key = "aud_load_more") {
                                                    LoadMoreShelfCard(
                                                        isLoading = section.isLoadingMore,
                                                        error = section.loadMoreError,
                                                        cardWidth = cardWidth,
                                                        onLoadMore = { uiController.loadMoreDiscoverProvider(MusicProviderId.AUDIUS) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 2. Jamendo Popular
                        item(key = "shelf_jamendo") {
                            val section = discover.jamendoPopular
                            EditorialShelfHeader(
                                title = "Jamendo Popular",
                                listState = jamendoRowState,
                                showScrollArrows = isWide && section.items.isNotEmpty(),
                                actionLabel = "See all",
                                onAction = {
                                    uiController.selectSearchSourceFilter(SearchSourceFilter.JAMENDO)
                                    uiController.navigateTo(NavRoute.Search)
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                            when {
                                section.isLoading && section.items.isEmpty() -> SkeletonCardRow(cardWidth = cardWidth)
                                section.error != null && section.items.isEmpty() -> ProviderErrorCard(
                                    providerLabel = "Jamendo",
                                    message = section.error,
                                    onRetry = { uiController.retryDiscoverProvider(MusicProviderId.JAMENDO) },
                                )
                                section.items.isEmpty() -> EmptyDiscoverSectionCard(
                                    message = "No popular Jamendo tracks available right now.",
                                    onRetry = { uiController.retryDiscoverProvider(MusicProviderId.JAMENDO) },
                                )
                                else -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (section.error != null) {
                                            ProviderErrorCard(
                                                providerLabel = "Jamendo",
                                                message = section.error,
                                                onRetry = { uiController.retryDiscoverProvider(MusicProviderId.JAMENDO) },
                                            )
                                        }
                                        LazyRow(
                                            state = jamendoRowState,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            itemsIndexed(section.items, key = { idx, t -> "jam_${t.id}_$idx" }) { idx, track ->
                                                OnlineTrackCard(
                                                    track = track,
                                                    isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                                    uiController = uiController,
                                                    cardWidth = cardWidth,
                                                    showHoverOnlyPlay = isWide,
                                                    onCardClick = { uiController.navigateTo(NavRoute.TrackDetail(track)) },
                                                    onPlayClick = { uiController.container.playbackCoordinator.playTracks(section.items, idx) },
                                                    onMoreClick = { uiController.openTrackOptions(track) },
                                                )
                                            }
                                            if (section.hasMore || section.isLoadingMore || section.loadMoreError != null) {
                                                item(key = "jam_load_more") {
                                                    LoadMoreShelfCard(
                                                        isLoading = section.isLoadingMore,
                                                        error = section.loadMoreError,
                                                        cardWidth = cardWidth,
                                                        onLoadMore = { uiController.loadMoreDiscoverProvider(MusicProviderId.JAMENDO) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 3. Internet Archive Music Collections
                        item(key = "shelf_archive") {
                            val section = discover.archiveCollections
                            EditorialShelfHeader(
                                title = "Internet Archive Collections",
                                listState = archiveRowState,
                                showScrollArrows = isWide && section.items.isNotEmpty(),
                                actionLabel = "Explore",
                                onAction = {
                                    uiController.selectSearchSourceFilter(SearchSourceFilter.INTERNET_ARCHIVE)
                                    uiController.navigateTo(NavRoute.Search)
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                            when {
                                section.isLoading && section.items.isEmpty() -> SkeletonCardRow(cardWidth = cardWidth)
                                section.error != null && section.items.isEmpty() -> ProviderErrorCard(
                                    providerLabel = "Internet Archive",
                                    message = section.error,
                                    onRetry = { uiController.retryDiscoverProvider(MusicProviderId.INTERNET_ARCHIVE) },
                                )
                                section.items.isEmpty() -> EmptyDiscoverSectionCard(
                                    message = "No Internet Archive collections loaded yet.",
                                    onRetry = { uiController.retryDiscoverProvider(MusicProviderId.INTERNET_ARCHIVE) },
                                )
                                else -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (section.error != null) {
                                            ProviderErrorCard(
                                                providerLabel = "Internet Archive",
                                                message = section.error,
                                                onRetry = { uiController.retryDiscoverProvider(MusicProviderId.INTERNET_ARCHIVE) },
                                            )
                                        }
                                        LazyRow(
                                            state = archiveRowState,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            items(section.items, key = { "ia_${it.externalId}" }) { col ->
                                                OnlineCollectionCard(
                                                    collection = col,
                                                    uiController = uiController,
                                                    cardWidth = cardWidth,
                                                    onClick = {
                                                        uiController.navigateTo(
                                                            NavRoute.OnlineCollectionDetail(
                                                                provider = col.provider,
                                                                externalId = col.externalId,
                                                                previewTitle = col.title,
                                                                previewArtist = col.artist,
                                                                previewArtworkUrl = col.artworkUrl,
                                                            ),
                                                        )
                                                    },
                                                )
                                            }
                                            if (section.hasMore || section.isLoadingMore || section.loadMoreError != null) {
                                                item(key = "ia_load_more") {
                                                    LoadMoreShelfCard(
                                                        isLoading = section.isLoadingMore,
                                                        error = section.loadMoreError,
                                                        cardWidth = cardWidth,
                                                        onLoadMore = { uiController.loadMoreDiscoverProvider(MusicProviderId.INTERNET_ARCHIVE) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Show local library onboarding banner only when both library AND online discovery are absent
                    if (tracks.isEmpty() && !session.isAuthenticated) {
                        item(key = "home_empty_banner") {
                            EmptyLibraryBanner(
                                onImportLocal = callbacks.onImportFilesOrFolder,
                                onScanDefault = callbacks.onScanDefaultLibrary,
                                onOpenSync = { uiController.navigateTo(NavRoute.SettingsSync) },
                            )
                        }
                    }

                    if (recentlyPlayed.isNotEmpty()) {
                        item(key = "shelf_recent_played") {
                            EditorialShelfHeader(
                                title = "Recently Played",
                                listState = recentPlayedRowState,
                                showScrollArrows = isWide,
                                actionLabel = "See all",
                                onAction = { uiController.navigateTo(NavRoute.RecentlyPlayed) },
                            )
                            Spacer(Modifier.height(10.dp))
                            LazyRow(
                                state = recentPlayedRowState,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(recentlyPlayed.take(12), key = { _, t -> "rp_${t.id}" }) { idx, track ->
                                    OnlineTrackCard(
                                        track = track,
                                        isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                        uiController = uiController,
                                        cardWidth = cardWidth,
                                        showHoverOnlyPlay = isWide,
                                        onCardClick = { uiController.navigateTo(NavRoute.TrackDetail(track)) },
                                        onPlayClick = { uiController.container.playbackCoordinator.playTracks(recentlyPlayed, idx) },
                                        onMoreClick = { uiController.openTrackOptions(track) },
                                    )
                                }
                            }
                        }
                    }

                    if (recentlyAdded.isNotEmpty()) {
                        item(key = "shelf_recent_added") {
                            EditorialShelfHeader(
                                title = "Recently Added",
                                listState = recentAddedRowState,
                                showScrollArrows = isWide,
                                actionLabel = "See all",
                                onAction = { uiController.navigateTo(NavRoute.RecentlyAdded) },
                            )
                            Spacer(Modifier.height(10.dp))
                            LazyRow(
                                state = recentAddedRowState,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(recentlyAdded.take(12), key = { _, t -> "ra_${t.id}" }) { idx, track ->
                                    OnlineTrackCard(
                                        track = track,
                                        isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                        uiController = uiController,
                                        cardWidth = cardWidth,
                                        showHoverOnlyPlay = isWide,
                                        onCardClick = { uiController.navigateTo(NavRoute.TrackDetail(track)) },
                                        onPlayClick = { uiController.container.playbackCoordinator.playTracks(recentlyAdded, idx) },
                                        onMoreClick = { uiController.openTrackOptions(track) },
                                    )
                                }
                            }
                        }
                    }

                    if (likedTracks.isNotEmpty()) {
                        item(key = "shelf_liked") {
                            EditorialShelfHeader(
                                title = "Your Liked Songs",
                                listState = likedRowState,
                                showScrollArrows = isWide,
                                actionLabel = "See all",
                                onAction = { uiController.navigateTo(NavRoute.LikedSongs) },
                            )
                            Spacer(Modifier.height(10.dp))
                            LazyRow(
                                state = likedRowState,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(likedTracks.take(12), key = { _, t -> "lk_${t.id}" }) { idx, track ->
                                    OnlineTrackCard(
                                        track = track,
                                        isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                        uiController = uiController,
                                        cardWidth = cardWidth,
                                        showHoverOnlyPlay = isWide,
                                        onCardClick = { uiController.navigateTo(NavRoute.TrackDetail(track)) },
                                        onPlayClick = { uiController.container.playbackCoordinator.playTracks(likedTracks, idx) },
                                        onMoreClick = { uiController.openTrackOptions(track) },
                                    )
                                }
                            }
                        }
                    }

                    if (playlists.isNotEmpty()) {
                        item(key = "shelf_playlists") {
                            EditorialShelfHeader(
                                title = "Your Playlists",
                                listState = playlistRowState,
                                showScrollArrows = isWide,
                                actionLabel = "New Playlist",
                                onAction = { uiController.setCreatePlaylistDialogOpen(true) },
                            )
                            Spacer(Modifier.height(10.dp))
                            LazyRow(
                                state = playlistRowState,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(playlists, key = { it.id }) { pl ->
                                    val cover = pl.trackIds.firstNotNullOfOrNull { tracksById[it]?.effectiveArtworkUrlOrPath }
                                    PlaylistCard(
                                        playlist = pl,
                                        coverArtPath = cover,
                                        uiController = uiController,
                                        onClick = { uiController.navigateTo(NavRoute.PlaylistDetail(pl.id)) },
                                        onPlayClick = {
                                            val plTracks = uiController.container.libraryRepository.getTracksForPlaylist(pl)
                                            if (plTracks.isNotEmpty()) uiController.container.playbackCoordinator.playTracks(plTracks, 0)
                                        },
                                        modifier = Modifier.width(cardWidth),
                                    )
                                }
                            }
                        }
                    }

                    if (albums.isNotEmpty()) {
                        item(key = "shelf_albums") {
                            EditorialShelfHeader(
                                title = "Albums in Your Library",
                                listState = albumRowState,
                                showScrollArrows = isWide,
                                actionLabel = "Browse",
                                onAction = {
                                    uiController.selectLibraryTab(LibraryTab.ALBUMS)
                                    uiController.navigateTo(NavRoute.Library)
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                            LazyRow(
                                state = albumRowState,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(albums.take(12), key = { it.id }) { album ->
                                    AlbumCard(
                                        album = album,
                                        uiController = uiController,
                                        onClick = { uiController.navigateTo(NavRoute.AlbumDetail(album.id)) },
                                        onPlayClick = { uiController.container.playbackCoordinator.playTracks(album.tracks, 0) },
                                        modifier = Modifier.width(cardWidth),
                                    )
                                }
                            }
                        }
                    }

                    item(key = "home_bottom_spacer") {
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactQuickShortcut(
    title: String,
    count: Int,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hover = remember { MutableInteractionSource() }
    val isHovered by hover.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = if (isHovered) SonoraColors.SurfaceCard else SonoraColors.SurfaceElevated,
        animationSpec = tween(140),
        label = "quickShortcutBg",
    )

    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(SonoraRadii.md))
            .hoverable(hover)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(SonoraRadii.md),
        color = bg,
        border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(SonoraRadii.sm))
                    .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.85f), accent.copy(alpha = 0.35f)))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = SonoraColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (count > 0) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = SonoraColors.TextMuted,
                )
            }
        }
    }
}

@Composable
private fun EditorialShelfHeader(
    title: String,
    listState: LazyListState,
    showScrollArrows: Boolean,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = SonoraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (showScrollArrows) {
                val canPrev = listState.canScrollBackward
                val canNext = listState.canScrollForward
                IconButton(
                    onClick = {
                        scope.launch {
                            listState.animateScrollToItem((listState.firstVisibleItemIndex - 3).coerceAtLeast(0))
                        }
                    },
                    enabled = canPrev,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        Icons.Filled.ChevronLeft,
                        contentDescription = "Scroll $title left",
                        tint = if (canPrev) SonoraColors.TextPrimary else SonoraColors.TextMuted.copy(alpha = 0.35f),
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = {
                        scope.launch {
                            val total = listState.layoutInfo.totalItemsCount
                            if (total > 0) {
                                listState.animateScrollToItem((listState.firstVisibleItemIndex + 3).coerceAtMost(total - 1))
                            }
                        }
                    },
                    enabled = canNext,
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = "Scroll $title right",
                        tint = if (canNext) SonoraColors.TextPrimary else SonoraColors.TextMuted.copy(alpha = 0.35f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) {
                    Text(actionLabel, color = SonoraColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    query: String,
    sourceFilter: SearchSourceFilter,
    results: SearchResults,
    onlineTracks: List<Track>,
    onlineCollections: List<ExternalCatalogCollection>,
    providerErrors: List<CatalogProviderError>,
    isSearchingOnline: Boolean,
    exactMatchFound: Boolean = false,
    hasMoreOnlineResults: Boolean,
    isLoadingMoreOnline: Boolean,
    loadMoreError: String?,
    snapshot: PlaybackSnapshot,
    tracksById: Map<String, Track>,
    uiController: SonoraUiController,
) {
    val hasAnyResult = !results.isEmpty || onlineTracks.isNotEmpty() || onlineCollections.isNotEmpty()
    val combinedAllTracks = remember(results.tracks, onlineTracks) { results.tracks + onlineTracks }
    val bestMatches = remember(combinedAllTracks) {
        combinedAllTracks.filter { it.matchTier == SearchMatchTier.BEST_MATCH }
    }
    val otherVersions = remember(combinedAllTracks) {
        combinedAllTracks.filter { it.matchTier == SearchMatchTier.OTHER_VERSION }
    }
    val similarSongs = remember(combinedAllTracks) {
        combinedAllTracks.filter { it.matchTier == SearchMatchTier.SIMILAR }
    }
    val hasVerifiedBestMatch = exactMatchFound && bestMatches.isNotEmpty()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 820.dp
        val isSplitDesktop = maxWidth >= 960.dp
        val horizontalPad = if (isWide) SonoraSpacing.pageHorizontalDesktop else SonoraSpacing.pageHorizontalCompact
        val cardWidth = computeResponsiveCardWidth(maxWidth, horizontalPad)

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = SonoraSizes.contentMaxWidth)
                    .fillMaxSize()
                    .padding(horizontal = horizontalPad, vertical = if (isWide) 24.dp else 16.dp),
            ) {
                Text(
                    text = "Search",
                    style = MaterialTheme.typography.headlineLarge,
                    color = SonoraColors.TextPrimary,
                )
                Spacer(Modifier.height(14.dp))

                // Prominent, cleanly proportioned Search field
                OutlinedTextField(
                    value = query,
                    onValueChange = { uiController.updateSearchQuery(it) },
                    placeholder = {
                        Text(
                            "Artists, songs, albums, or live concerts...",
                            color = SonoraColors.TextMuted,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = SonoraColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { uiController.updateSearchQuery("") }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Clear", tint = SonoraColors.TextSecondary)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(SonoraRadii.pill),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SonoraColors.AuroraTeal.copy(alpha = 0.7f),
                        unfocusedBorderColor = SonoraColors.SubtleBorder,
                        focusedContainerColor = SonoraColors.SurfaceElevated,
                        unfocusedContainerColor = SonoraColors.SurfaceElevated,
                        focusedTextColor = SonoraColors.TextPrimary,
                        unfocusedTextColor = SonoraColors.TextPrimary,
                    ),
                    modifier = if (isWide) {
                        Modifier.widthIn(max = 640.dp).fillMaxWidth()
                    } else {
                        Modifier.fillMaxWidth()
                    },
                )

                Spacer(Modifier.height(14.dp))

                // Clean, restrained pill filter chips (All, My Library, Audius, Jamendo, Internet Archive)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(SearchSourceFilter.entries, key = { it.name }) { filter ->
                        EditorialFilterPill(
                            label = filter.label,
                            selected = sourceFilter == filter,
                            onClick = { uiController.selectSearchSourceFilter(filter) },
                        )
                    }
                }

                if (isSearchingOnline) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(2.dp)),
                        color = SonoraColors.AuroraTeal,
                        trackColor = Color.White.copy(alpha = 0.08f),
                    )
                }

                Spacer(Modifier.height(18.dp))

                if (query.isBlank()) {
                    // Editorial quick-explore genres/moods (trigger live catalog searches, zero fake music)
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        item {
                            Text(
                                text = "Browse Ideas",
                                style = MaterialTheme.typography.headlineMedium,
                                color = SonoraColors.TextPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Search across your personal library, Audius, Jamendo, and Internet Archive.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SonoraColors.TextSecondary,
                            )
                        }
                        item {
                            val quickTopics = listOf(
                                Triple("Electronic", Color(0xFF3E2D73), Color(0xFF1A1733)),
                                Triple("Ambient", Color(0xFF114D56), Color(0xFF10202C)),
                                Triple("Lo-Fi", Color(0xFF5D3450), Color(0xFF1D1524)),
                                Triple("Indie", Color(0xFF1C4A7A), Color(0xFF101C30)),
                                Triple("Jazz", Color(0xFF6B481F), Color(0xFF1E1712)),
                                Triple("Acoustic", Color(0xFF1D5744), Color(0xFF111F1D)),
                                Triple("Live Concert", Color(0xFF6D2E3B), Color(0xFF1E1318)),
                                Triple("Synthwave", Color(0xFF472C75), Color(0xFF18142C)),
                            )
                            val chunkSize = if (isWide) 4 else 2
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                quickTopics.chunked(chunkSize).forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        rowItems.forEach { (topic, c1, c2) ->
                                            Surface(
                                                onClick = { uiController.updateSearchQuery(topic.lowercase()) },
                                                shape = RoundedCornerShape(SonoraRadii.md),
                                                modifier = Modifier.weight(1f).height(84.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(Brush.linearGradient(listOf(c1, c2)))
                                                        .padding(16.dp),
                                                    contentAlignment = Alignment.BottomStart,
                                                ) {
                                                    Text(
                                                        text = topic,
                                                        style = MaterialTheme.typography.titleLarge,
                                                        color = SonoraColors.TextPrimary,
                                                    )
                                                }
                                            }
                                        }
                                        repeat(chunkSize - rowItems.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (providerErrors.isNotEmpty()) {
                            items(providerErrors, key = { "err_${it.provider}_${it.code}" }) { err ->
                                if (err.code == "UNAUTHENTICATED") {
                                    SignInDiscoverPrompt(
                                        onConnectServer = { uiController.navigateTo(NavRoute.SettingsSync) },
                                    )
                                } else {
                                    val label = MusicProviderId.fromId(err.provider)?.displayName ?: err.provider
                                    ProviderErrorCard(
                                        providerLabel = label,
                                        message = err.message,
                                        onRetry = { uiController.retrySearch() },
                                    )
                                }
                            }
                        }

                        if (isSearchingOnline && !hasAnyResult) {
                            item { SkeletonTrackList(count = 6) }
                        } else if (!isSearchingOnline && !hasAnyResult) {
                            item {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "No results for \"$query\"",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = SonoraColors.TextPrimary,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "Try a different keyword or switch the source filter above.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = SonoraColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }

                        // Honest notice when no reliable exact match exists across providers
                        if (!isSearchingOnline && combinedAllTracks.isNotEmpty() && !hasVerifiedBestMatch) {
                            item(key = "sr_no_exact_notice") {
                                Surface(
                                    shape = RoundedCornerShape(SonoraRadii.md),
                                    color = SonoraColors.SurfaceElevated,
                                    border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Info,
                                            contentDescription = null,
                                            tint = SonoraColors.TextSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = "No exact match found across available providers — showing alternate versions or similar songs.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = SonoraColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }

                        // 1. Best Matches (only shown when results pass relevance & artist verification)
                        if (hasVerifiedBestMatch) {
                            if (isSplitDesktop) {
                                item(key = "sr_top_split") {
                                    val lead = bestMatches.first()
                                    val quickList = bestMatches.take(4)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Column(modifier = Modifier.width(340.dp)) {
                                            Text(
                                                text = "Top Result",
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = SonoraColors.TextPrimary,
                                            )
                                            Spacer(Modifier.height(12.dp))
                                            TopSearchResultCard(
                                                track = lead,
                                                uiController = uiController,
                                                onCardClick = { uiController.navigateTo(NavRoute.TrackDetail(lead)) },
                                                onPlayClick = { playOrOpenSearchTrack(lead, bestMatches, 0, uiController) },
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Best Matches",
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = SonoraColors.TextPrimary,
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            quickList.forEachIndexed { idx, track ->
                                                TrackRow(
                                                    track = track,
                                                    isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                                    isPlaying = snapshot.isPlaying,
                                                    uiController = uiController,
                                                    onClick = { playOrOpenSearchTrack(track, bestMatches, idx, uiController) },
                                                    onToggleLike = { uiController.toggleLikeTrack(track) },
                                                    onMoreClick = { uiController.openTrackOptions(track) },
                                                )
                                            }
                                        }
                                    }
                                }
                                val remainingBest = bestMatches.drop(4)
                                if (remainingBest.isNotEmpty()) {
                                    itemsIndexed(remainingBest, key = { idx, t -> "sr_best_rem_${t.id}_$idx" }) { idx, track ->
                                        TrackRow(
                                            track = track,
                                            isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                            isPlaying = snapshot.isPlaying,
                                            uiController = uiController,
                                            showAlbumColumn = isWide,
                                            onClick = { playOrOpenSearchTrack(track, bestMatches, idx + 4, uiController) },
                                            onToggleLike = { uiController.toggleLikeTrack(track) },
                                            onMoreClick = { uiController.openTrackOptions(track) },
                                        )
                                    }
                                }
                            } else {
                                item(key = "sr_best_hdr") {
                                    Text(
                                        text = "Best Matches",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = SonoraColors.TextPrimary,
                                    )
                                }
                                itemsIndexed(bestMatches, key = { idx, t -> "sr_best_${t.id}_$idx" }) { idx, track ->
                                    TrackRow(
                                        track = track,
                                        isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                        isPlaying = snapshot.isPlaying,
                                        uiController = uiController,
                                        showAlbumColumn = isWide,
                                        onClick = { playOrOpenSearchTrack(track, bestMatches, idx, uiController) },
                                        onToggleLike = { uiController.toggleLikeTrack(track) },
                                        onMoreClick = { uiController.openTrackOptions(track) },
                                    )
                                }
                            }
                        }

                        // 2. Other Versions (Covers, Remixes, Instrumentals, Karaoke, Live, Acoustic, Extended)
                        if (otherVersions.isNotEmpty()) {
                            item(key = "sr_other_hdr") {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Other Versions",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = SonoraColors.TextPrimary,
                                    )
                                    Text(
                                        text = "Covers, remixes, instrumentals, live & alternate recordings",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SonoraColors.TextMuted,
                                    )
                                }
                            }
                            itemsIndexed(otherVersions, key = { idx, t -> "sr_ver_${t.id}_$idx" }) { idx, track ->
                                TrackRow(
                                    track = track,
                                    isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                    isPlaying = snapshot.isPlaying,
                                    uiController = uiController,
                                    showAlbumColumn = isWide,
                                    onClick = { playOrOpenSearchTrack(track, otherVersions, idx, uiController) },
                                    onToggleLike = { uiController.toggleLikeTrack(track) },
                                    onMoreClick = { uiController.openTrackOptions(track) },
                                )
                            }
                        }

                        // 3. Similar Songs (Partial title or different-artist results)
                        if (similarSongs.isNotEmpty()) {
                            item(key = "sr_similar_hdr") {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Similar Songs",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = SonoraColors.TextPrimary,
                                    )
                                    Text(
                                        text = "Related titles and recordings across your selected sources",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SonoraColors.TextMuted,
                                    )
                                }
                            }
                            itemsIndexed(similarSongs, key = { idx, t -> "sr_sim_${t.id}_$idx" }) { idx, track ->
                                TrackRow(
                                    track = track,
                                    isCurrentTrack = snapshot.currentTrack?.id == track.id,
                                    isPlaying = snapshot.isPlaying,
                                    uiController = uiController,
                                    showAlbumColumn = isWide,
                                    onClick = { playOrOpenSearchTrack(track, similarSongs, idx, uiController) },
                                    onToggleLike = { uiController.toggleLikeTrack(track) },
                                    onMoreClick = { uiController.openTrackOptions(track) },
                                )
                            }
                        }

                        // Search Pagination Load More
                        if (onlineTracks.isNotEmpty() && (hasMoreOnlineResults || isLoadingMoreOnline || loadMoreError != null)) {
                            item(key = "sr_load_more") {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (loadMoreError != null) {
                                        Text(
                                            text = loadMoreError,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = SonoraColors.AmberBadge,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { uiController.loadMoreSearch() },
                                        enabled = !isLoadingMoreOnline,
                                        shape = RoundedCornerShape(SonoraRadii.pill),
                                        border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
                                    ) {
                                        if (isLoadingMoreOnline) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = SonoraColors.AuroraTeal,
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("Loading more...", color = SonoraColors.TextPrimary)
                                        } else {
                                            Text(
                                                text = if (loadMoreError != null) "Retry Load More" else "Load More Results",
                                                color = SonoraColors.TextPrimary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (onlineCollections.isNotEmpty()) {
                            item(key = "sr_collections") {
                                Text("Internet Archive Collections", style = MaterialTheme.typography.headlineMedium, color = SonoraColors.TextPrimary)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(onlineCollections, key = { "sr_col_${it.externalId}" }) { col ->
                                        OnlineCollectionCard(
                                            collection = col,
                                            uiController = uiController,
                                            cardWidth = cardWidth,
                                            onClick = {
                                                uiController.navigateTo(
                                                    NavRoute.OnlineCollectionDetail(
                                                        provider = col.provider,
                                                        externalId = col.externalId,
                                                        previewTitle = col.title,
                                                        previewArtist = col.artist,
                                                        previewArtworkUrl = col.artworkUrl,
                                                    ),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (results.albums.isNotEmpty()) {
                            item(key = "sr_albums") {
                                Text("Albums", style = MaterialTheme.typography.headlineMedium, color = SonoraColors.TextPrimary)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(results.albums, key = { it.id }) { album ->
                                        AlbumCard(
                                            album = album,
                                            uiController = uiController,
                                            onClick = { uiController.navigateTo(NavRoute.AlbumDetail(album.id)) },
                                            onPlayClick = { uiController.container.playbackCoordinator.playTracks(album.tracks, 0) },
                                            modifier = Modifier.width(cardWidth),
                                        )
                                    }
                                }
                            }
                        }

                        if (results.artists.isNotEmpty()) {
                            item(key = "sr_artists") {
                                Text("Artists", style = MaterialTheme.typography.headlineMedium, color = SonoraColors.TextPrimary)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(results.artists, key = { it.id }) { artist ->
                                        ArtistCard(
                                            artist = artist,
                                            uiController = uiController,
                                            onClick = { uiController.navigateTo(NavRoute.ArtistDetail(artist.id)) },
                                            modifier = Modifier.width(cardWidth),
                                        )
                                    }
                                }
                            }
                        }

                        if (results.playlists.isNotEmpty()) {
                            item(key = "sr_playlists") {
                                Text("Playlists", style = MaterialTheme.typography.headlineMedium, color = SonoraColors.TextPrimary)
                                Spacer(Modifier.height(10.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(results.playlists, key = { it.id }) { pl ->
                                        val cover = pl.trackIds.firstNotNullOfOrNull { tracksById[it]?.effectiveArtworkUrlOrPath }
                                        PlaylistCard(
                                            playlist = pl,
                                            coverArtPath = cover,
                                            uiController = uiController,
                                            onClick = { uiController.navigateTo(NavRoute.PlaylistDetail(pl.id)) },
                                            onPlayClick = {
                                                val plTracks = uiController.container.libraryRepository.getTracksForPlaylist(pl)
                                                if (plTracks.isNotEmpty()) uiController.container.playbackCoordinator.playTracks(plTracks, 0)
                                            },
                                            modifier = Modifier.width(cardWidth),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun isUnexpandedArchiveCollection(track: Track): Boolean =
    track.isCollectionItem ||
        (track.sourceType == AudioSourceType.INTERNET_ARCHIVE &&
            track.externalId != null &&
            !track.externalId!!.contains("::"))

private fun playOrOpenSearchTrack(
    track: Track,
    list: List<Track>,
    index: Int,
    uiController: SonoraUiController,
) {
    if (isUnexpandedArchiveCollection(track) && track.externalId != null) {
        uiController.navigateTo(
            NavRoute.OnlineCollectionDetail(
                provider = track.effectiveProviderId ?: MusicProviderId.INTERNET_ARCHIVE.id,
                externalId = track.externalId!!,
                previewTitle = track.title,
                previewArtist = track.artist,
                previewArtworkUrl = track.effectiveArtworkUrlOrPath,
            ),
        )
    } else {
        // Never enqueue unexpanded multi-track collection containers into the playback queue
        val playable = list.filterNot(::isUnexpandedArchiveCollection)
        val playableIdx = playable.indexOfFirst { it.id == track.id }
        if (playableIdx >= 0) {
            uiController.container.playbackCoordinator.playTracks(playable, playableIdx)
        } else {
            uiController.container.playbackCoordinator.playSingleTrack(track)
        }
    }
}

@Composable
private fun TopSearchResultCard(
    track: Track,
    uiController: SonoraUiController,
    onCardClick: () -> Unit,
    onPlayClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val isHovered by hover.collectIsHoveredAsState()
    val bg by animateColorAsState(
        if (isHovered) SonoraColors.SurfaceCard else SonoraColors.SurfaceElevated,
        tween(150),
        label = "topResultBg",
    )
    val playAlpha by animateFloatAsState(if (isHovered) 1f else 0.92f, tween(150), label = "topResultPlayAlpha")
    val playOffsetY by animateDpAsState(if (isHovered) 0.dp else 4.dp, tween(150), label = "topResultPlayY")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SonoraRadii.lg))
            .hoverable(hover)
            .clickable(onClick = onCardClick),
        shape = RoundedCornerShape(SonoraRadii.lg),
        color = bg,
        border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
    ) {
        Box(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ArtworkBox(
                    coverArtPath = track.effectiveArtworkUrlOrPath,
                    seed = "${track.album}:${track.artist}:${track.id}",
                    uiController = uiController,
                    modifier = Modifier
                        .size(96.dp)
                        .shadow(12.dp, RoundedCornerShape(SonoraRadii.md)),
                    cornerRadius = SonoraRadii.md,
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = SonoraColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = SonoraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SubtleProviderCaption(sourceType = track.sourceType)
                        VersionTag(version = track.recordingVersion)
                    }
                }
            }
            Surface(
                onClick = onPlayClick,
                shape = CircleShape,
                color = Color.White,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(y = playOffsetY)
                    .alpha(playAlpha)
                    .size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Play ${track.title}",
                        tint = Color(0xFF0A0B0F),
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorialFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val isHovered by hover.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = when {
            selected -> Color.White
            isHovered -> Color.White.copy(alpha = 0.13f)
            else -> Color.White.copy(alpha = 0.07f)
        },
        animationSpec = tween(140),
        label = "pillBg",
    )
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(SonoraRadii.pill))
            .hoverable(hover)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(SonoraRadii.pill),
        color = bg,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Color(0xFF0A0B0F) else SonoraColors.TextPrimary.copy(alpha = 0.88f),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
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
    recentlyPlayedCount: Int,
    recentlyAddedCount: Int,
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
    val localTracks = remember(sortedTracks) { sortedTracks.filter { !it.isExternal } }
    val onlineTracks = remember(sortedTracks) { sortedTracks.filter { it.isExternal } }
    val likedTracks = remember(sortedTracks) { sortedTracks.filter { it.isLiked } }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 820.dp
        val horizontalPad = if (isWide) SonoraSpacing.pageHorizontalDesktop else SonoraSpacing.pageHorizontalCompact

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = SonoraSizes.contentMaxWidth)
                    .fillMaxSize()
                    .padding(horizontal = horizontalPad, vertical = if (isWide) 24.dp else 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("Your Library", style = MaterialTheme.typography.headlineLarge, color = SonoraColors.TextPrimary)
                        Text(
                            text = "${localTracks.size} local · ${onlineTracks.size} saved online · ${playlists.size} playlists",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SonoraColors.TextSecondary,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = callbacks.onImportFilesOrFolder,
                            shape = RoundedCornerShape(SonoraRadii.pill),
                            border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = SonoraColors.TextPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import", color = SonoraColors.TextPrimary)
                        }
                        Button(
                            onClick = { uiController.setCreatePlaylistDialogOpen(true) },
                            shape = RoundedCornerShape(SonoraRadii.pill),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0A0B0F)),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Playlist", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Compact recent shortcut bar on mobile (on desktop these live in the sidebar)
                if (!isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CompactQuickShortcut(
                            title = "Recently Played",
                            count = recentlyPlayedCount,
                            icon = Icons.Filled.History,
                            accent = SonoraColors.AuroraTeal,
                            onClick = { uiController.navigateTo(NavRoute.RecentlyPlayed) },
                            modifier = Modifier.weight(1f),
                        )
                        CompactQuickShortcut(
                            title = "Recently Added",
                            count = recentlyAddedCount,
                            icon = Icons.Filled.NewReleases,
                            accent = SonoraColors.ElectricViolet,
                            onClick = { uiController.navigateTo(NavRoute.RecentlyAdded) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // Segmented filter pills + sort menu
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
                            EditorialFilterPill(
                                label = tab.label,
                                selected = selectedTab == tab,
                                onClick = { uiController.selectLibraryTab(tab) },
                            )
                        }
                    }
                    val showSort = selectedTab in setOf(LibraryTab.SONGS, LibraryTab.LOCAL, LibraryTab.ONLINE, LibraryTab.LIKED)
                    if (showSort) {
                        Spacer(Modifier.width(8.dp))
                        Box {
                            TextButton(onClick = { sortMenuOpen = true }) {
                                Text("Sort: ${sortOrder.label}", color = SonoraColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
                            }
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                                containerColor = SonoraColors.SurfaceCard,
                            ) {
                                LibrarySortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                order.label,
                                                color = if (order == sortOrder) SonoraColors.AuroraTeal else SonoraColors.TextPrimary,
                                            )
                                        },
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

                Spacer(Modifier.height(14.dp))

                when (selectedTab) {
                    LibraryTab.SONGS -> {
                        if (sortedTracks.isEmpty()) {
                            EmptyLibraryBanner(
                                onImportLocal = callbacks.onImportFilesOrFolder,
                                onScanDefault = callbacks.onScanDefaultLibrary,
                                onOpenSync = { uiController.navigateTo(NavRoute.SettingsSync) },
                            )
                        } else {
                            LibraryTrackList(
                                tracks = sortedTracks,
                                keyPrefix = "all",
                                isWide = isWide,
                                snapshot = snapshot,
                                uiController = uiController,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    LibraryTab.LOCAL -> {
                        if (localTracks.isEmpty()) {
                            EmptyLibraryBanner(
                                onImportLocal = callbacks.onImportFilesOrFolder,
                                onScanDefault = callbacks.onScanDefaultLibrary,
                                onOpenSync = { uiController.navigateTo(NavRoute.SettingsSync) },
                            )
                        } else {
                            LibraryTrackList(
                                tracks = localTracks,
                                keyPrefix = "loc",
                                isWide = isWide,
                                snapshot = snapshot,
                                uiController = uiController,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    LibraryTab.ONLINE -> {
                        if (onlineTracks.isEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("No saved online tracks yet", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "Like or save songs from Audius, Jamendo, or Internet Archive to keep them here.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SonoraColors.TextSecondary,
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    Button(
                                        onClick = { uiController.navigateTo(NavRoute.Search) },
                                        shape = RoundedCornerShape(SonoraRadii.pill),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0A0B0F)),
                                    ) {
                                        Text("Search Online Music", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        } else {
                            LibraryTrackList(
                                tracks = onlineTracks,
                                keyPrefix = "onl",
                                isWide = isWide,
                                snapshot = snapshot,
                                uiController = uiController,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    LibraryTab.LIKED -> {
                        if (likedTracks.isEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                Text("Tap the heart on any local or online song to build your Liked Songs.", color = SonoraColors.TextSecondary)
                            }
                        } else {
                            LibraryTrackList(
                                tracks = likedTracks,
                                keyPrefix = "lk",
                                isWide = isWide,
                                snapshot = snapshot,
                                uiController = uiController,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    LibraryTab.ALBUMS -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = if (isWide) 196.dp else 156.dp),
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
                            columns = GridCells.Adaptive(minSize = if (isWide) 184.dp else 150.dp),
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
                                    Text("No playlists yet", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        onClick = { uiController.setCreatePlaylistDialogOpen(true) },
                                        shape = RoundedCornerShape(SonoraRadii.pill),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0A0B0F)),
                                    ) {
                                        Text("Create Your First Playlist", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = if (isWide) 196.dp else 156.dp),
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(playlists, key = { it.id }) { pl ->
                                    val cover = pl.trackIds.firstNotNullOfOrNull { tracksById[it]?.effectiveArtworkUrlOrPath }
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
    }
}

@Composable
private fun LibraryTrackList(
    tracks: List<Track>,
    keyPrefix: String,
    isWide: Boolean,
    snapshot: PlaybackSnapshot,
    uiController: SonoraUiController,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("#", style = MaterialTheme.typography.labelSmall, color = SonoraColors.TextMuted, modifier = Modifier.width(36.dp))
                Spacer(Modifier.width(58.dp))
                Text("TITLE", style = MaterialTheme.typography.labelSmall, color = SonoraColors.TextMuted, modifier = Modifier.weight(0.48f))
                Spacer(Modifier.width(16.dp))
                Text("ALBUM", style = MaterialTheme.typography.labelSmall, color = SonoraColors.TextMuted, modifier = Modifier.weight(0.32f))
                Spacer(Modifier.width(12.dp))
                Text("SOURCE", style = MaterialTheme.typography.labelSmall, color = SonoraColors.TextMuted, modifier = Modifier.weight(0.20f))
                Spacer(Modifier.width(50.dp))
                Text("TIME", style = MaterialTheme.typography.labelSmall, color = SonoraColors.TextMuted, modifier = Modifier.width(42.dp))
                Spacer(Modifier.width(32.dp))
            }
            HorizontalDivider(color = SonoraColors.Divider)
            Spacer(Modifier.height(4.dp))
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(tracks, key = { _, t -> "${keyPrefix}_${t.id}" }) { idx, track ->
                TrackRow(
                    track = track,
                    isCurrentTrack = snapshot.currentTrack?.id == track.id,
                    isPlaying = snapshot.isPlaying,
                    uiController = uiController,
                    indexLabel = "${idx + 1}",
                    showAlbumColumn = isWide,
                    onClick = { uiController.container.playbackCoordinator.playTracks(tracks, idx) },
                    onToggleLike = { uiController.toggleLikeTrack(track) },
                    onMoreClick = { uiController.openTrackOptions(track) },
                )
            }
        }
    }
}
