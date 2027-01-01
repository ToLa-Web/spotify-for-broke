package com.sonora.music.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.Album
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.PlaybackSnapshot
import com.sonora.music.core.model.RecordingVersion
import com.sonora.music.core.model.Track
import com.sonora.music.ui.components.ArtworkBox
import com.sonora.music.ui.components.FormatBadge
import com.sonora.music.ui.components.LicenseAttributionCard
import com.sonora.music.ui.components.ProviderBadge
import com.sonora.music.ui.components.ProviderErrorCard
import com.sonora.music.ui.components.SkeletonTrackList
import com.sonora.music.ui.components.TrackRow
import com.sonora.music.ui.components.VersionTag
import com.sonora.music.ui.state.NavRoute
import com.sonora.music.ui.state.OnlineCollectionDetailState
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.state.TrackDetailState
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.SonoraRadii
import com.sonora.music.ui.theme.SonoraSizes
import com.sonora.music.ui.theme.formatDuration

@Composable
fun TrackDetailScreen(
    track: Track,
    detailState: TrackDetailState,
    localAlbums: List<Album>,
    uiController: SonoraUiController,
    onBack: () -> Unit,
) {
    val details = detailState.details
    val resolvedTitle = details?.title?.ifBlank { track.title } ?: track.title
    val resolvedArtist = details?.artist?.ifBlank { track.artist } ?: track.artist
    val resolvedAlbum = details?.album?.ifBlank { track.album } ?: track.album
    val resolvedDurationMs = details?.durationMs?.takeIf { it > 0L } ?: track.durationMs
    val resolvedArtwork = details?.artworkUrl?.takeIf { it.isNotBlank() } ?: track.effectiveArtworkUrlOrPath
    val resolvedPageUrl = details?.pageUrl?.takeIf { it.isNotBlank() } ?: track.externalPageUrl
    val isSavedInLibrary = !track.isExternal || !track.remoteId.isNullOrBlank()
    val matchingLocalAlbum = remember(track, localAlbums) {
        if (track.isExternal) null
        else localAlbums.firstOrNull {
            it.title.equals(track.album, ignoreCase = true) && it.artist.equals(track.albumArtist.ifBlank { track.artist }, ignoreCase = true)
        }
    }
    val collectionAlbumId = details?.albumId?.takeIf { it.isNotBlank() }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = 960.dp),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = SonoraColors.TextPrimary)
                }
                Text(
                    text = "Track Details",
                    style = MaterialTheme.typography.titleLarge,
                    color = SonoraColors.TextPrimary,
                )
                IconButton(onClick = { uiController.openTrackOptions(track) }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = SonoraColors.TextPrimary)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtworkBox(
                    coverArtPath = resolvedArtwork,
                    seed = "$resolvedAlbum:$resolvedArtist:${track.id}",
                    uiController = uiController,
                    modifier = Modifier.size(126.dp),
                    cornerRadius = 18.dp,
                )
                Spacer(Modifier.width(18.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val resolvedVersion = details?.recordingVersion?.takeIf { it != RecordingVersion.UNKNOWN }
                        ?: track.recordingVersion
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ProviderBadge(sourceType = track.sourceType)
                        VersionTag(version = resolvedVersion)
                    }
                    Text(
                        text = resolvedTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        color = SonoraColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = resolvedArtist,
                        style = MaterialTheme.typography.titleMedium,
                        color = SonoraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FormatBadge(track.qualityLabel)
                        if (resolvedDurationMs > 0L) {
                            Text(
                                text = formatDuration(resolvedDurationMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = SonoraColors.TextMuted,
                            )
                        }
                    }
                }
            }
        }

        // Primary actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { uiController.container.playbackCoordinator.playSingleTrack(track) },
                        shape = RoundedCornerShape(SonoraRadii.pill),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF0A0B0F),
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play Now", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { uiController.toggleLikeTrack(track) },
                        shape = RoundedCornerShape(SonoraRadii.pill),
                    ) {
                        Icon(
                            imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            contentDescription = null,
                            tint = if (track.isLiked) SonoraColors.RoseHeart else SonoraColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (track.isLiked) "Liked" else "Like", color = SonoraColors.TextPrimary)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { uiController.openAddToPlaylist(track) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add to Playlist", color = SonoraColors.TextPrimary)
                    }
                    if (track.isExternal) {
                        OutlinedButton(
                            onClick = { if (!isSavedInLibrary) uiController.saveExternalTrackToLibrary(track) },
                            enabled = !isSavedInLibrary,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (isSavedInLibrary) Icons.Filled.BookmarkAdded else Icons.Filled.BookmarkBorder,
                                contentDescription = null,
                                tint = SonoraColors.AuroraTeal,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (isSavedInLibrary) "In Library" else "Save", color = SonoraColors.TextPrimary)
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                uiController.container.playbackCoordinator.playNextInQueue(track)
                                uiController.showMessage("Playing \"${track.title}\" next")
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play Next", color = SonoraColors.TextPrimary)
                        }
                    }
                }

                // Collection / Album navigation where supported
                if (collectionAlbumId != null && track.effectiveProviderId != null &&
                    (track.sourceType == AudioSourceType.INTERNET_ARCHIVE || track.sourceType == AudioSourceType.JAMENDO)
                ) {
                    OutlinedButton(
                        onClick = {
                            uiController.navigateTo(
                                NavRoute.OnlineCollectionDetail(
                                    provider = track.effectiveProviderId!!,
                                    externalId = collectionAlbumId,
                                    previewTitle = resolvedAlbum,
                                    previewArtist = resolvedArtist,
                                    previewArtworkUrl = resolvedArtwork,
                                ),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Album, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Collection: $resolvedAlbum", color = SonoraColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else if (matchingLocalAlbum != null) {
                    OutlinedButton(
                        onClick = { uiController.navigateTo(NavRoute.AlbumDetail(matchingLocalAlbum.id)) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Album, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open Album: ${matchingLocalAlbum.title}", color = SonoraColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Metadata summary card
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SonoraColors.SurfaceElevated,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Track Information", style = MaterialTheme.typography.titleMedium, color = SonoraColors.TextPrimary)
                    InfoRow("Album", resolvedAlbum.ifBlank { "Single" })
                    if (track.genre.isNotBlank() || (details?.genre?.isNotBlank() == true)) {
                        InfoRow("Genre", details?.genre?.ifBlank { track.genre } ?: track.genre)
                    }
                    val displayYear = details?.year?.takeIf { it > 0 } ?: track.year
                    if (displayYear > 0) {
                        InfoRow("Year", displayYear.toString())
                    }
                    InfoRow("Duration", formatDuration(resolvedDurationMs))
                    InfoRow("Audio Format", track.qualityLabel)
                    InfoRow("Provider", track.sourceType.displayLabel)
                }
            }
        }

        if (detailState.isLoading) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = SonoraColors.AuroraTeal)
                    Text("Loading full provider metadata & licensing...", style = MaterialTheme.typography.bodyMedium, color = SonoraColors.TextSecondary)
                }
            }
        }

        if (track.isExternal || !track.licenseInfo.isNullOrBlank()) {
            item {
                LicenseAttributionCard(
                    sourceType = track.sourceType,
                    licenseName = details?.license?.name,
                    attribution = details?.license?.attribution,
                    licenseUrl = details?.license?.url,
                    pageUrl = resolvedPageUrl,
                    downloadAllowed = details?.license?.downloadAllowed,
                    commercialUseAllowed = details?.license?.commercialUseAllowed,
                    rawLicenseFallback = track.licenseInfo,
                )
            }
        }
    }
    }
}

@Composable
fun OnlineCollectionDetailScreen(
    route: NavRoute.OnlineCollectionDetail,
    state: OnlineCollectionDetailState,
    snapshot: PlaybackSnapshot,
    uiController: SonoraUiController,
    onBack: () -> Unit,
) {
    val collection = state.collection
    val sourceType = AudioSourceType.fromProviderId(route.provider) ?: AudioSourceType.INTERNET_ARCHIVE
    val title = collection?.title?.ifBlank { route.previewTitle } ?: route.previewTitle.ifBlank { route.externalId }
    val artist = collection?.artist?.ifBlank { route.previewArtist } ?: route.previewArtist.ifBlank { sourceType.displayLabel }
    val artworkUrl = collection?.artworkUrl?.takeIf { it.isNotBlank() } ?: route.previewArtworkUrl
    val tracks = state.tracks

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = SonoraSizes.contentMaxWidth),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = SonoraColors.TextPrimary)
                }
                ProviderBadge(sourceType = sourceType)
                IconButton(onClick = { uiController.loadOnlineCollectionDetail(route.provider, route.externalId, forceRefresh = true) }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh collection", tint = SonoraColors.TextSecondary)
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtworkBox(
                    coverArtPath = artworkUrl,
                    seed = "${route.provider}:${route.externalId}:$title",
                    uiController = uiController,
                    modifier = Modifier.size(120.dp),
                    cornerRadius = 16.dp,
                )
                Spacer(Modifier.width(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = SonoraColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = buildString {
                            append(artist)
                            if ((collection?.year ?: 0) > 0) append(" · ${collection?.year}")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SonoraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val totalMs = remember(tracks) { tracks.sumOf { it.durationMs } }
                    Text(
                        text = if (tracks.isNotEmpty()) "${tracks.size} tracks · ${formatDuration(totalMs)}" else "Online collection",
                        style = MaterialTheme.typography.labelSmall,
                        color = SonoraColors.TextMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                if (tracks.isNotEmpty()) {
                                    uiController.container.playbackCoordinator.playTracks(tracks, 0)
                                }
                            },
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(SonoraRadii.pill),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF0A0B0F),
                            ),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = {
                                if (tracks.isNotEmpty()) {
                                    if (!snapshot.shuffleEnabled) {
                                        uiController.container.playbackCoordinator.toggleShuffle()
                                    }
                                    uiController.container.playbackCoordinator.playTracks(tracks, 0)
                                }
                            },
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(SonoraRadii.pill),
                        ) {
                            Icon(Icons.Filled.Shuffle, contentDescription = null, tint = SonoraColors.TextPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle", color = SonoraColors.TextPrimary)
                        }
                    }
                }
            }

            if (!collection?.description.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = collection!!.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SonoraColors.TextSecondary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = SonoraColors.Divider)
        }

        if (state.isLoading && tracks.isEmpty()) {
            item {
                SkeletonTrackList(count = 6)
            }
        } else if (state.error != null && tracks.isEmpty()) {
            item {
                ProviderErrorCard(
                    providerLabel = sourceType.displayLabel,
                    message = state.error,
                    onRetry = { uiController.loadOnlineCollectionDetail(route.provider, route.externalId, forceRefresh = true) },
                )
            }
        } else if (tracks.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("No playable audio tracks found in this collection.", color = SonoraColors.TextMuted)
                }
            }
        } else {
            itemsIndexed(tracks, key = { idx, t -> "oc_${t.id}_$idx" }) { idx, track ->
                TrackRow(
                    track = track,
                    isCurrentTrack = snapshot.currentTrack?.id == track.id,
                    isPlaying = snapshot.isPlaying,
                    uiController = uiController,
                    indexLabel = "${idx + 1}",
                    onClick = { uiController.container.playbackCoordinator.playTracks(tracks, idx) },
                    onToggleLike = { uiController.toggleLikeTrack(track) },
                    onMoreClick = { uiController.openTrackOptions(track) },
                )
            }
        }

        if (collection != null) {
            item {
                Spacer(Modifier.height(6.dp))
                LicenseAttributionCard(
                    sourceType = sourceType,
                    licenseName = collection.license.name,
                    attribution = collection.license.attribution,
                    licenseUrl = collection.license.url,
                    pageUrl = collection.pageUrl,
                    downloadAllowed = collection.license.downloadAllowed,
                    commercialUseAllowed = collection.license.commercialUseAllowed,
                )
            }
        }
    }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = SonoraColors.TextMuted)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = SonoraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
