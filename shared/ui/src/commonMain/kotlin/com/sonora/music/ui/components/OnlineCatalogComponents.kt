package com.sonora.music.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Copyright
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.ExternalCatalogCollection
import com.sonora.music.core.model.Track
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.SonoraRadii
import com.sonora.music.ui.theme.formatDuration

fun providerAccentColor(sourceType: AudioSourceType): Color = when (sourceType.normalized()) {
    AudioSourceType.AUDIUS -> SonoraColors.AudiusAccent
    AudioSourceType.JAMENDO -> SonoraColors.JamendoAccent
    AudioSourceType.INTERNET_ARCHIVE -> SonoraColors.AmberBadge
    AudioSourceType.PERSONAL_SERVER -> SonoraColors.ElectricViolet
    else -> SonoraColors.AuroraTeal
}

fun providerShortLabel(sourceType: AudioSourceType): String = when (sourceType.normalized()) {
    AudioSourceType.AUDIUS -> "Audius"
    AudioSourceType.JAMENDO -> "Jamendo"
    AudioSourceType.INTERNET_ARCHIVE -> "Internet Archive"
    AudioSourceType.PERSONAL_SERVER -> "Personal Server"
    else -> "Local"
}

fun providerIcon(sourceType: AudioSourceType): ImageVector = when (sourceType.normalized()) {
    AudioSourceType.AUDIUS -> Icons.Filled.GraphicEq
    AudioSourceType.JAMENDO -> Icons.Filled.Public
    AudioSourceType.INTERNET_ARCHIVE -> Icons.Filled.LibraryMusic
    AudioSourceType.PERSONAL_SERVER -> Icons.Filled.Cloud
    else -> Icons.Filled.Smartphone
}

/**
 * Quiet, restrained inline provider indicator (dot + muted label) used inside cards and rows
 * so lists and artwork remain clean and editorial.
 */
@Composable
fun SubtleProviderCaption(
    sourceType: AudioSourceType,
    extraSuffix: String? = null,
    modifier: Modifier = Modifier,
) {
    val accent = providerAccentColor(sourceType)
    val label = buildString {
        append(providerShortLabel(sourceType))
        if (!extraSuffix.isNullOrBlank()) {
            append(" · ")
            append(extraSuffix)
        }
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.85f)),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SonoraColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Refined pill badge reserved for headers, Track Details, Now Playing, and Featured Hero.
 */
@Composable
fun ProviderBadge(
    sourceType: AudioSourceType,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val accent = providerAccentColor(sourceType)
    val label = if (compact) providerShortLabel(sourceType) else sourceType.displayLabel
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(SonoraRadii.pill),
        color = Color.White.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.24f)),
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 8.dp else 10.dp,
                vertical = if (compact) 3.dp else 4.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 6.dp else 7.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = SonoraColors.TextPrimary.copy(alpha = 0.92f),
                maxLines = 1,
            )
        }
    }
}

/**
 * Editorial Discover hero spotlight powered by real live provider data & dominant artwork tint.
 */
@Composable
fun FeaturedSpotlightBanner(
    featuredTracks: List<Track>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    uiController: SonoraUiController,
    isWide: Boolean,
    onPlay: (Track) -> Unit,
    onOpenDetails: (Track) -> Unit,
    onToggleLike: (Track) -> Unit,
    upNextTracks: List<Track> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val track = featuredTracks.getOrNull(selectedIndex) ?: featuredTracks.firstOrNull() ?: return
    val fallbackPair = remember(track.id) { SonoraColors.gradientForSeed("${track.album}:${track.artist}") }
    var extractedColor by remember(track.effectiveArtworkUrlOrPath) { mutableStateOf<Color?>(null) }
    val tintColor by animateColorAsState(
        targetValue = extractedColor ?: fallbackPair.first,
        animationSpec = tween(480),
        label = "heroTint",
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SonoraRadii.xl),
        color = SonoraColors.SurfaceElevated,
        border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to tintColor.copy(alpha = 0.36f),
                            0.55f to SonoraColors.SurfaceElevated.copy(alpha = 0.94f),
                            1.0f to SonoraColors.SurfaceDark,
                        ),
                    ),
                )
                .padding(horizontal = if (isWide) 24.dp else 16.dp, vertical = if (isWide) 20.dp else 16.dp),
        ) {
            val bannerWidth = this.maxWidth
            val showUpNextRail = isWide && bannerWidth >= 1040.dp && upNextTracks.isNotEmpty()
            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    ArtworkBox(
                        coverArtPath = track.effectiveArtworkUrlOrPath,
                        seed = "${track.album}:${track.artist}:${track.id}",
                        uiController = uiController,
                        cornerRadius = SonoraRadii.lg,
                        onDominantColor = { extractedColor = it },
                        modifier = Modifier
                            .size(if (bannerWidth >= 1200.dp) 168.dp else 152.dp)
                            .shadow(
                                elevation = 22.dp,
                                shape = RoundedCornerShape(SonoraRadii.lg),
                                ambientColor = tintColor.copy(alpha = 0.6f),
                                spotColor = Color.Black.copy(alpha = 0.7f),
                            ),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "FEATURED PICK",
                                style = MaterialTheme.typography.labelSmall,
                                color = SonoraColors.AuroraTealBright,
                            )
                            ProviderBadge(sourceType = track.sourceType, compact = true)
                        }
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.displaySmall,
                            color = SonoraColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append(track.artist)
                                if (track.album.isNotBlank() && !track.album.equals(track.sourceType.displayLabel, ignoreCase = true)) {
                                    append(" · ")
                                    append(track.album)
                                }
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = SonoraColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onPlay(track) },
                                shape = RoundedCornerShape(SonoraRadii.pill),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color.White,
                                    contentColor = Color(0xFF0A0B0F),
                                ),
                                modifier = Modifier.height(40.dp),
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Play Now", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(
                                onClick = { onOpenDetails(track) },
                                shape = RoundedCornerShape(SonoraRadii.pill),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                                modifier = Modifier.height(40.dp),
                            ) {
                                Icon(Icons.Filled.Info, contentDescription = null, tint = SonoraColors.TextPrimary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Details", color = SonoraColors.TextPrimary, maxLines = 1, softWrap = false)
                            }
                            Surface(
                                onClick = { onToggleLike(track) },
                                shape = CircleShape,
                                color = Color.White.copy(alpha = 0.08f),
                                modifier = Modifier.size(40.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = "Like featured track",
                                        tint = if (track.isLiked) SonoraColors.RoseHeart else SonoraColors.TextPrimary,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                            if (featuredTracks.size > 1 && bannerWidth >= 1140.dp) {
                                Spacer(Modifier.width(6.dp))
                                featuredTracks.forEachIndexed { idx, candidate ->
                                    val selected = idx == selectedIndex
                                    Surface(
                                        onClick = { onSelectIndex(idx) },
                                        shape = RoundedCornerShape(SonoraRadii.pill),
                                        color = if (selected) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f),
                                    ) {
                                        Text(
                                            text = providerShortLabel(candidate.sourceType),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) SonoraColors.TextPrimary else SonoraColors.TextMuted,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }
                        }
                        if (featuredTracks.size > 1 && bannerWidth < 1140.dp) {
                            Spacer(Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                featuredTracks.forEachIndexed { idx, candidate ->
                                    val selected = idx == selectedIndex
                                    Surface(
                                        onClick = { onSelectIndex(idx) },
                                        shape = RoundedCornerShape(SonoraRadii.pill),
                                        color = if (selected) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.05f),
                                    ) {
                                        Text(
                                            text = providerShortLabel(candidate.sourceType),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) SonoraColors.TextPrimary else SonoraColors.TextMuted,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Right-side editorial "Trending Next" quick preview rail on wide desktop
                    if (showUpNextRail) {
                        Column(
                            modifier = Modifier
                                .width(310.dp)
                                .clip(RoundedCornerShape(SonoraRadii.md))
                                .background(Color.White.copy(alpha = 0.035f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "MORE IN ${providerShortLabel(track.sourceType).uppercase()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = SonoraColors.TextMuted,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            )
                            upNextTracks.take(3).forEach { nextTrack ->
                                FeaturedMiniTrackRow(
                                    track = nextTrack,
                                    uiController = uiController,
                                    onClick = { onPlay(nextTrack) },
                                )
                            }
                        }
                    }
                }
            } else {
                // Compact Samsung Android hero layout
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ArtworkBox(
                            coverArtPath = track.effectiveArtworkUrlOrPath,
                            seed = "${track.album}:${track.artist}:${track.id}",
                            uiController = uiController,
                            cornerRadius = SonoraRadii.md,
                            onDominantColor = { extractedColor = it },
                            modifier = Modifier.size(96.dp),
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ProviderBadge(sourceType = track.sourceType, compact = true)
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = SonoraColors.TextPrimary,
                                maxLines = 2,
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { onPlay(track) },
                            shape = RoundedCornerShape(SonoraRadii.pill),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0A0B0F)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { onOpenDetails(track) },
                            shape = RoundedCornerShape(SonoraRadii.pill),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                        ) {
                            Text("Details", color = SonoraColors.TextPrimary)
                        }
                        IconButton(onClick = { onToggleLike(track) }) {
                            Icon(
                                imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "Like",
                                tint = if (track.isLiked) SonoraColors.RoseHeart else SonoraColors.TextPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedMiniTrackRow(
    track: Track,
    uiController: SonoraUiController,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val isHovered by hover.collectIsHoveredAsState()
    val bg by animateColorAsState(
        targetValue = if (isHovered) Color.White.copy(alpha = 0.08f) else Color.Transparent,
        animationSpec = tween(140),
        label = "featuredMiniRowBg",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SonoraRadii.sm))
            .background(bg)
            .hoverable(hover)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.size(38.dp)) {
            ArtworkBox(
                coverArtPath = track.effectiveArtworkUrlOrPath,
                seed = "${track.album}:${track.artist}",
                uiController = uiController,
                cornerRadius = 6.dp,
                modifier = Modifier.fillMaxSize(),
            )
            if (isHovered) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                color = SonoraColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                style = MaterialTheme.typography.labelSmall,
                color = SonoraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (track.durationMs > 0L) {
            Text(
                text = formatDuration(track.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = SonoraColors.TextMuted,
            )
        }
    }
}

/**
 * Apple Music / Spotify-inspired editorial track card:
 * clean borderless resting look, uncluttered edge-to-edge artwork, hover-animated Play button,
 * and subtle provider caption below the artist name.
 */
@Composable
fun OnlineTrackCard(
    track: Track,
    isCurrentTrack: Boolean,
    uiController: SonoraUiController,
    onCardClick: () -> Unit,
    onPlayClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 204.dp,
    showHoverOnlyPlay: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val cardBg by animateColorAsState(
        targetValue = when {
            isCurrentTrack -> SonoraColors.HoverCard
            isHovered -> SonoraColors.HoverCard
            else -> Color.Transparent
        },
        animationSpec = tween(160),
        label = "trackCardBg",
    )
    val showPlayButton = !showHoverOnlyPlay || isHovered || isCurrentTrack
    val playAlpha by animateFloatAsState(if (showPlayButton) 1f else 0f, tween(160), label = "trackPlayAlpha")
    val playOffsetY by animateDpAsState(if (showPlayButton) 0.dp else 8.dp, tween(160), label = "trackPlayY")

    Column(
        modifier = modifier
            .width(cardWidth)
            .clip(RoundedCornerShape(SonoraRadii.md))
            .background(cardBg)
            .hoverable(interactionSource)
            .clickable(onClick = onCardClick)
            .padding(10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            ArtworkBox(
                coverArtPath = track.effectiveArtworkUrlOrPath,
                seed = "${track.album}:${track.artist}:${track.id}",
                uiController = uiController,
                modifier = Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = if (isHovered) 16.dp else 6.dp,
                        shape = RoundedCornerShape(SonoraRadii.md),
                        ambientColor = Color.Black.copy(alpha = 0.55f),
                        spotColor = Color.Black.copy(alpha = 0.55f),
                    ),
                cornerRadius = SonoraRadii.md,
            )
            if (playAlpha > 0.02f) {
                Surface(
                    onClick = onPlayClick,
                    shape = CircleShape,
                    color = if (isCurrentTrack) SonoraColors.AuroraTeal else Color.White,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .offset(y = playOffsetY)
                        .alpha(playAlpha)
                        .size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isCurrentTrack) Icons.Filled.GraphicEq else Icons.Filled.PlayArrow,
                            contentDescription = "Play ${track.title}",
                            tint = Color(0xFF0A0B0F),
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isCurrentTrack) SonoraColors.AuroraTeal else SonoraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SonoraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (track.isExternal) {
                    Spacer(Modifier.height(4.dp))
                    SubtleProviderCaption(sourceType = track.sourceType)
                }
            }
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier
                    .size(28.dp)
                    .alpha(if (!showHoverOnlyPlay || isHovered || isCurrentTrack) 1f else 0.45f),
            ) {
                Icon(
                    imageVector = Icons.Filled.MoreHoriz,
                    contentDescription = "Options for ${track.title}",
                    tint = SonoraColors.TextSecondary,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
fun OnlineCollectionCard(
    collection: ExternalCatalogCollection,
    uiController: SonoraUiController,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 204.dp,
) {
    val sourceType = AudioSourceType.fromProviderId(collection.provider) ?: AudioSourceType.INTERNET_ARCHIVE
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val cardBg by animateColorAsState(
        targetValue = if (isHovered) SonoraColors.HoverCard else Color.Transparent,
        animationSpec = tween(160),
        label = "colCardBg",
    )

    Column(
        modifier = modifier
            .width(cardWidth)
            .clip(RoundedCornerShape(SonoraRadii.md))
            .background(cardBg)
            .hoverable(interactionSource)
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        ArtworkBox(
            coverArtPath = collection.artworkUrl,
            seed = "${collection.provider}:${collection.externalId}:${collection.title}",
            uiController = uiController,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .shadow(
                    elevation = if (isHovered) 16.dp else 6.dp,
                    shape = RoundedCornerShape(SonoraRadii.md),
                    ambientColor = Color.Black.copy(alpha = 0.55f),
                    spotColor = Color.Black.copy(alpha = 0.55f),
                ),
            cornerRadius = SonoraRadii.md,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = collection.title,
            style = MaterialTheme.typography.titleMedium,
            color = SonoraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = buildString {
                append(collection.artist.ifBlank { "Music Collection" })
                if (collection.year > 0) append(" · ${collection.year}")
            },
            style = MaterialTheme.typography.bodyMedium,
            color = SonoraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        SubtleProviderCaption(sourceType = sourceType)
    }
}

@Composable
fun SkeletonCardRow(
    count: Int = 6,
    cardWidth: Dp = 204.dp,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "skeletonPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 880),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeletonAlpha",
    )
    val shimmerColor = SonoraColors.SurfaceHighlight.copy(alpha = alpha)

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(count) {
            Column(modifier = Modifier.width(cardWidth).padding(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(SonoraRadii.md))
                        .background(shimmerColor),
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmerColor),
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.54f)
                        .height(11.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmerColor),
                )
            }
        }
    }
}

@Composable
fun SkeletonTrackList(
    count: Int = 5,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "trackSkeletonPulse")
    val alpha by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 880),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "trackSkeletonAlpha",
    )
    val shimmerColor = SonoraColors.SurfaceHighlight.copy(alpha = alpha)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(count) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(SonoraRadii.sm))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(SonoraRadii.sm))
                        .background(shimmerColor),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(shimmerColor),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.35f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(shimmerColor),
                    )
                }
            }
        }
    }
}

@Composable
fun ProviderErrorCard(
    providerLabel: String,
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SonoraRadii.md),
        color = SonoraColors.SurfaceElevated,
        border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.CloudOff,
                contentDescription = null,
                tint = SonoraColors.AmberBadge,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$providerLabel unavailable",
                    style = MaterialTheme.typography.titleMedium,
                    color = SonoraColors.TextPrimary,
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SonoraColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onRetry != null) {
                TextButton(onClick = onRetry) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Retry", color = SonoraColors.AuroraTeal)
                }
            }
        }
    }
}

@Composable
fun EmptyDiscoverSectionCard(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SonoraRadii.md),
        color = SonoraColors.SurfaceElevated.copy(alpha = 0.7f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = SonoraColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            if (onRetry != null) {
                TextButton(onClick = onRetry) {
                    Text("Refresh", color = SonoraColors.AuroraTeal)
                }
            }
        }
    }
}

@Composable
fun SignInDiscoverPrompt(
    onConnectServer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SonoraRadii.lg),
        color = SonoraColors.SurfaceElevated,
        border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(SonoraRadii.md))
                    .background(SonoraColors.ElectricViolet.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.CloudSync,
                    contentDescription = null,
                    tint = SonoraColors.ElectricViolet,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Connect Sonora Server for Online Discovery",
                    style = MaterialTheme.typography.titleMedium,
                    color = SonoraColors.TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Sign in to browse Audius trending tracks, Jamendo Creative Commons music, and Internet Archive live collections.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SonoraColors.TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onConnectServer,
                    shape = RoundedCornerShape(SonoraRadii.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0A0B0F),
                    ),
                ) {
                    Text("Connect & Sign In", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun LoadMoreShelfCard(
    isLoading: Boolean,
    error: String?,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 160.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val cardBg by animateColorAsState(
        targetValue = if (isHovered) SonoraColors.HoverCard else SonoraColors.SurfaceElevated.copy(alpha = 0.55f),
        animationSpec = tween(160),
        label = "loadMoreBg",
    )

    Column(
        modifier = modifier
            .width(cardWidth)
            .padding(10.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(SonoraRadii.md))
                .hoverable(interactionSource)
                .clickable(enabled = !isLoading, onClick = onLoadMore),
            shape = RoundedCornerShape(SonoraRadii.md),
            color = cardBg,
            border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(26.dp),
                        strokeWidth = 2.5.dp,
                        color = SonoraColors.AuroraTeal,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Loading...", style = MaterialTheme.typography.labelLarge, color = SonoraColors.TextSecondary)
                } else {
                    Icon(
                        imageVector = if (error != null) Icons.Filled.Refresh else Icons.Filled.AddCircleOutline,
                        contentDescription = if (error != null) "Retry load more" else "Load more",
                        tint = if (error != null) SonoraColors.AmberBadge else SonoraColors.TextPrimary,
                        modifier = Modifier.size(30.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (error != null) "Retry" else "Load More",
                        style = MaterialTheme.typography.titleMedium,
                        color = SonoraColors.TextPrimary,
                    )
                    if (error != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.labelSmall,
                            color = SonoraColors.TextMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Validates that an external link strictly uses http:// or https:// with a non-empty host.
 * Rejects javascript:, file:, content:, data:, intent:, and malformed URIs.
 */
fun sanitizeExternalWebUrl(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val lower = trimmed.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null
    val afterScheme = trimmed.substringAfter("://")
    val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#').trim()
    if (host.isEmpty() || host.any { it.isWhitespace() }) return null
    return trimmed
}

@Composable
fun LicenseAttributionCard(
    sourceType: AudioSourceType,
    licenseName: String?,
    attribution: String?,
    licenseUrl: String?,
    pageUrl: String?,
    downloadAllowed: Boolean? = null,
    commercialUseAllowed: Boolean? = null,
    rawLicenseFallback: String? = null,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    val safeLicenseUrl = sanitizeExternalWebUrl(licenseUrl)
    val safePageUrl = sanitizeExternalWebUrl(pageUrl)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SonoraRadii.lg),
        color = SonoraColors.SurfaceElevated,
        border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Copyright,
                    contentDescription = null,
                    tint = providerAccentColor(sourceType),
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Source & Licensing",
                    style = MaterialTheme.typography.titleMedium,
                    color = SonoraColors.TextPrimary,
                )
                Spacer(Modifier.weight(1f))
                ProviderBadge(sourceType = sourceType)
            }

            if (!licenseName.isNullOrBlank()) {
                MetadataLine(label = "License", value = licenseName)
            }
            if (!attribution.isNullOrBlank()) {
                MetadataLine(label = "Attribution", value = attribution)
            }
            if (licenseName.isNullOrBlank() && attribution.isNullOrBlank() && !rawLicenseFallback.isNullOrBlank()) {
                MetadataLine(label = "License Info", value = rawLicenseFallback)
            }
            if (downloadAllowed != null || commercialUseAllowed != null) {
                val rights = buildList {
                    downloadAllowed?.let { add(if (it) "Download permitted" else "Streaming only") }
                    commercialUseAllowed?.let { add(if (it) "Commercial use allowed" else "Non-commercial only") }
                }.joinToString(" · ")
                if (rights.isNotEmpty()) {
                    MetadataLine(label = "Rights", value = rights)
                }
            }
            if (safeLicenseUrl != null) {
                ClickableMetadataLink(
                    label = "License URL",
                    url = safeLicenseUrl,
                    onClick = { runCatching { uriHandler.openUri(safeLicenseUrl) } },
                )
            }
            if (safePageUrl != null) {
                ClickableMetadataLink(
                    label = "Provider Page",
                    url = safePageUrl,
                    onClick = { runCatching { uriHandler.openUri(safePageUrl) } },
                )
            }
        }
    }
}

@Composable
private fun ClickableMetadataLink(
    label: String,
    url: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SonoraRadii.sm))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = SonoraColors.TextMuted,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = url,
                style = MaterialTheme.typography.bodyMedium.copy(textDecoration = TextDecoration.Underline),
                color = SonoraColors.AuroraTeal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "Open $label",
                tint = SonoraColors.AuroraTeal,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun MetadataLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = SonoraColors.TextMuted,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = SonoraColors.TextSecondary,
        )
    }
}
