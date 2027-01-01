package com.sonora.music.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.Album
import com.sonora.music.core.model.Artist
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.RecordingVersion
import com.sonora.music.core.model.Track
import com.sonora.music.ui.state.CachedArtwork
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.SonoraRadii
import com.sonora.music.ui.theme.SonoraSizes
import com.sonora.music.ui.theme.formatDuration

/**
 * Original Sonora acoustic-wave vector logo mark.
 */
@Composable
fun SonoraBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(SonoraColors.AuroraTeal, SonoraColors.ElectricViolet),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
            cornerRadius = CornerRadius(w * 0.28f, h * 0.28f),
        )
        val barWidth = w * 0.105f
        val heights = floatArrayOf(0.28f, 0.56f, 0.72f, 0.44f, 0.26f)
        val spacing = w * 0.145f
        val startX = w * 0.21f
        heights.forEachIndexed { idx, frac ->
            val x = startX + idx * spacing
            val barH = h * frac
            val topY = (h - barH) / 2f
            drawLine(
                color = Color(0xFF071113),
                start = Offset(x, topY + barWidth / 2f),
                end = Offset(x, topY + barH - barWidth / 2f),
                strokeWidth = barWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun ArtworkBox(
    coverArtPath: String?,
    seed: String,
    uiController: SonoraUiController,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = SonoraRadii.md,
    onDominantColor: ((Color) -> Unit)? = null,
) {
    var cached by remember(coverArtPath) { mutableStateOf<CachedArtwork?>(null) }

    LaunchedEffect(coverArtPath) {
        if (!coverArtPath.isNullOrBlank()) {
            val loaded = uiController.loadArtwork(coverArtPath)
            cached = loaded
            loaded.dominantColor?.let { onDominantColor?.invoke(it) }
        } else {
            cached = null
        }
    }

    val (c1, c2) = remember(seed) { SonoraColors.gradientForSeed(seed) }
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(c1, c2))),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = cached?.bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "Cover art",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.48f),
                modifier = Modifier.fillMaxSize(0.38f),
            )
        }
    }
}

@Composable
fun TrackRow(
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    uiController: SonoraUiController,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    indexLabel: String? = null,
    showAlbumColumn: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()

    val rowBg by animateColorAsState(
        targetValue = when {
            isCurrentTrack -> SonoraColors.AuroraTeal.copy(alpha = 0.10f)
            isHovered -> SonoraColors.HoverOverlay
            else -> Color.Transparent
        },
        animationSpec = tween(140),
        label = "trackRowBg",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SonoraRadii.sm))
            .background(rowBg)
            .hoverable(interactionSource)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (indexLabel != null) {
            Box(
                modifier = Modifier.width(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    isCurrentTrack && isPlaying -> {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = "Playing",
                            tint = SonoraColors.AuroraTeal,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    isHovered -> {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Play",
                            tint = SonoraColors.TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    else -> {
                        Text(
                            text = indexLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isCurrentTrack) SonoraColors.AuroraTeal else SonoraColors.TextMuted,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
        }

        Box(modifier = Modifier.size(SonoraSizes.trackRowArtwork)) {
            ArtworkBox(
                coverArtPath = track.effectiveArtworkUrlOrPath,
                seed = "${track.album}:${track.artist}",
                uiController = uiController,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = SonoraRadii.sm,
            )
            if (isCurrentTrack || isHovered) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(SonoraRadii.sm))
                        .background(Color.Black.copy(alpha = if (isCurrentTrack) 0.50f else 0.42f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isCurrentTrack && isPlaying) Icons.Filled.GraphicEq else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = if (isCurrentTrack) SonoraColors.AuroraTeal else Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        // Primary Title & Artist column
        Column(modifier = Modifier.weight(if (showAlbumColumn) 0.48f else 1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isCurrentTrack) SonoraColors.AuroraTeal else SonoraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                VersionTag(version = track.recordingVersion)
            }
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (showAlbumColumn) track.artist else "${track.artist} · ${track.album}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SonoraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!showAlbumColumn && track.isExternal) {
                    SubtleProviderCaption(sourceType = track.sourceType)
                }
            }
        }

        // Wide desktop Album + Source columns
        if (showAlbumColumn) {
            Spacer(Modifier.width(16.dp))
            Text(
                text = track.album.ifBlank { "Single" },
                style = MaterialTheme.typography.bodyMedium,
                color = SonoraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.32f),
            )
            Spacer(Modifier.width(12.dp))
            Box(modifier = Modifier.weight(0.20f)) {
                SubtleProviderCaption(sourceType = track.sourceType)
            }
        }

        Spacer(Modifier.width(12.dp))

        // Heart like button
        IconButton(
            onClick = onToggleLike,
            modifier = Modifier.size(34.dp),
        ) {
            Icon(
                imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = if (track.isLiked) "Unlike" else "Like",
                tint = when {
                    track.isLiked -> SonoraColors.RoseHeart
                    isHovered -> SonoraColors.TextSecondary
                    else -> SonoraColors.TextMuted.copy(alpha = 0.7f)
                },
                modifier = Modifier.size(18.dp),
            )
        }

        Spacer(Modifier.width(4.dp))

        Text(
            text = if (track.durationMs > 0L) formatDuration(track.durationMs) else "—",
            style = MaterialTheme.typography.bodyMedium,
            color = SonoraColors.TextMuted,
            modifier = Modifier.width(42.dp),
        )

        IconButton(
            onClick = onMoreClick,
            modifier = Modifier.size(32.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.MoreHoriz,
                contentDescription = "Track options",
                tint = if (isHovered) SonoraColors.TextPrimary else SonoraColors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun VersionTag(version: RecordingVersion, modifier: Modifier = Modifier) {
    val label = version.displayLabel ?: return
    val tint = when (version) {
        RecordingVersion.INSTRUMENTAL, RecordingVersion.KARAOKE -> SonoraColors.AmberBadge
        RecordingVersion.COVER, RecordingVersion.REMIX -> SonoraColors.ElectricViolet
        RecordingVersion.LIVE, RecordingVersion.ACOUSTIC -> SonoraColors.AuroraTealBright
        else -> SonoraColors.TextSecondary
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(SonoraRadii.xs),
        color = tint.copy(alpha = 0.14f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun FormatBadge(label: String, modifier: Modifier = Modifier) {
    val isLossless = label.equals("FLAC", ignoreCase = true) || label.equals("WAV", ignoreCase = true)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(SonoraRadii.xs),
        color = if (isLossless) SonoraColors.AuroraTeal.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.07f),
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = if (isLossless) SonoraColors.AuroraTealBright else SonoraColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun AlbumCard(
    album: Album,
    uiController: SonoraUiController,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val cardBg by animateColorAsState(
        targetValue = if (isHovered) SonoraColors.HoverCard else Color.Transparent,
        animationSpec = tween(160),
        label = "albumCardBg",
    )
    val playAlpha by animateFloatAsState(if (isHovered) 1f else 0f, tween(160), label = "albumPlayAlpha")
    val playOffsetY by animateDpAsState(if (isHovered) 0.dp else 8.dp, tween(160), label = "albumPlayY")

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(SonoraRadii.md))
            .background(cardBg)
            .hoverable(interactionSource)
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            ArtworkBox(
                coverArtPath = album.coverArtPath,
                seed = "${album.title}:${album.artist}",
                uiController = uiController,
                modifier = Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = if (isHovered) 14.dp else 6.dp,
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
                    color = Color.White,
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
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Play album",
                            tint = Color(0xFF0A0B0F),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleMedium,
            color = SonoraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (album.year > 0) "${album.artist} · ${album.year}" else album.artist,
            style = MaterialTheme.typography.bodyMedium,
            color = SonoraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ArtistCard(
    artist: Artist,
    uiController: SonoraUiController,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val cardBg by animateColorAsState(
        targetValue = if (isHovered) SonoraColors.HoverCard else Color.Transparent,
        animationSpec = tween(160),
        label = "artistCardBg",
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(SonoraRadii.md))
            .background(cardBg)
            .hoverable(interactionSource)
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ArtworkBox(
            coverArtPath = artist.coverArtPath,
            seed = artist.name,
            uiController = uiController,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .shadow(
                    elevation = if (isHovered) 14.dp else 6.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.55f),
                    spotColor = Color.Black.copy(alpha = 0.55f),
                ),
            cornerRadius = 999.dp,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleMedium,
            color = SonoraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "${artist.trackCount} songs · ${artist.albumCount} albums",
            style = MaterialTheme.typography.bodyMedium,
            color = SonoraColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PlaylistCard(
    playlist: Playlist,
    coverArtPath: String?,
    uiController: SonoraUiController,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val cardBg by animateColorAsState(
        targetValue = if (isHovered) SonoraColors.HoverCard else Color.Transparent,
        animationSpec = tween(160),
        label = "plCardBg",
    )
    val playAlpha by animateFloatAsState(if (isHovered) 1f else 0f, tween(160), label = "plPlayAlpha")
    val playOffsetY by animateDpAsState(if (isHovered) 0.dp else 8.dp, tween(160), label = "plPlayY")

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(SonoraRadii.md))
            .background(cardBg)
            .hoverable(interactionSource)
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            ArtworkBox(
                coverArtPath = coverArtPath,
                seed = "pl:${playlist.id}:${playlist.name}",
                uiController = uiController,
                modifier = Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = if (isHovered) 14.dp else 6.dp,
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
                    color = Color.White,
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
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Play playlist",
                            tint = Color(0xFF0A0B0F),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.titleMedium,
            color = SonoraColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "${playlist.trackIds.size} ${if (playlist.trackIds.size == 1) "song" else "songs"}",
            style = MaterialTheme.typography.bodyMedium,
            color = SonoraColors.TextSecondary,
            maxLines = 1,
        )
    }
}

@Composable
fun InteractiveSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeekFinished: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = Color.White,
    hoverActiveColor: Color = SonoraColors.AuroraTeal,
    showTimeLabels: Boolean = true,
    alwaysShowThumb: Boolean = false,
) {
    val hoverSource = remember { MutableInteractionSource() }
    val isHovered by hoverSource.collectIsHoveredAsState()
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val playbackFraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val displayFraction = if (isDragging) dragFraction else playbackFraction
    val displayPositionMs = if (isDragging) (dragFraction * durationMs).toLong() else positionMs
    val engaged = isHovered || isDragging
    val thumbScale by animateFloatAsState(if (engaged || alwaysShowThumb) 1f else 0f, tween(130), label = "seekThumb")

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp)
                .hoverable(hoverSource)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(durationMs) {
                    detectTapGestures { offset ->
                        if (durationMs > 0L) {
                            val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                            onSeekFinished((frac * durationMs).toLong())
                        }
                    }
                }
                .pointerInput(durationMs) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            dragFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            if (durationMs > 0L) {
                                onSeekFinished((dragFraction * durationMs).toLong())
                            }
                            isDragging = false
                        },
                        onDragCancel = { isDragging = false },
                        onHorizontalDrag = { change, _ ->
                            dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(14.dp)) {
                val trackH = if (engaged) 4.5.dp.toPx() else 3.5.dp.toPx()
                val centerY = size.height / 2f
                val activeW = (size.width * displayFraction).coerceIn(0f, size.width)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.16f),
                    topLeft = Offset(0f, centerY - trackH / 2f),
                    size = Size(size.width, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                )
                drawRoundRect(
                    color = if (engaged) hoverActiveColor else activeColor,
                    topLeft = Offset(0f, centerY - trackH / 2f),
                    size = Size(activeW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                )
                if (thumbScale > 0.05f) {
                    val baseRadius = if (isDragging) 6.5.dp.toPx() else 5.5.dp.toPx()
                    val radius = baseRadius * thumbScale
                    drawCircle(
                        color = Color.White,
                        radius = radius,
                        center = Offset(activeW.coerceIn(radius, size.width - radius), centerY),
                    )
                }
            }
        }
        if (showTimeLabels) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatDuration(displayPositionMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = SonoraColors.TextSecondary,
                )
                Text(
                    text = formatDuration(durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = SonoraColors.TextSecondary,
                )
            }
        }
    }
}

/**
 * Refined minimal audio volume slider matching InteractiveSeekBar (replaces bulky default Material3 Slider).
 */
@Composable
fun SleekVolumeSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    alwaysShowThumb: Boolean = false,
) {
    val hoverSource = remember { MutableInteractionSource() }
    val isHovered by hoverSource.collectIsHoveredAsState()
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    val clamped = value.coerceIn(0f, 1f)
    val engaged = isHovered || isDragging
    val thumbScale by animateFloatAsState(if (engaged || alwaysShowThumb) 1f else 0f, tween(130), label = "volThumb")

    Box(
        modifier = modifier
            .height(24.dp)
            .hoverable(hoverSource)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onValueChange((offset.x / widthPx).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        onValueChange((offset.x / widthPx).coerceIn(0f, 1f))
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, _ ->
                        onValueChange((change.position.x / widthPx).coerceIn(0f, 1f))
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(14.dp)) {
            val trackH = if (engaged) 4.dp.toPx() else 3.5.dp.toPx()
            val centerY = size.height / 2f
            val activeW = (size.width * clamped).coerceIn(0f, size.width)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.16f),
                topLeft = Offset(0f, centerY - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
            )
            drawRoundRect(
                color = if (engaged) SonoraColors.AuroraTeal else Color.White.copy(alpha = 0.88f),
                topLeft = Offset(0f, centerY - trackH / 2f),
                size = Size(activeW, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
            )
            if (thumbScale > 0.05f) {
                val radius = 5.5.dp.toPx() * thumbScale
                drawCircle(
                    color = Color.White,
                    radius = radius,
                    center = Offset(activeW.coerceIn(radius, size.width - radius), centerY),
                )
            }
        }
    }
}

@Composable
fun EmptyLibraryBanner(
    onImportLocal: () -> Unit,
    onScanDefault: () -> Unit,
    onOpenSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SonoraRadii.lg),
        color = SonoraColors.SurfaceElevated,
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SonoraBrandMark(size = 52.dp)
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Build your personal library",
                style = MaterialTheme.typography.headlineMedium,
                color = SonoraColors.TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Import local MP3, FLAC, WAV, OGG or M4A tracks, or connect your self-hosted Sonora server to stream and sync across Android and Windows.",
                style = MaterialTheme.typography.bodyMedium,
                color = SonoraColors.TextSecondary,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onImportLocal,
                    shape = RoundedCornerShape(SonoraRadii.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF0A0B0F),
                    ),
                ) {
                    Text("Import Audio", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onScanDefault,
                    shape = RoundedCornerShape(SonoraRadii.pill),
                ) {
                    Text("Scan Music Folder", color = SonoraColors.TextPrimary)
                }
                OutlinedButton(
                    onClick = onOpenSync,
                    shape = RoundedCornerShape(SonoraRadii.pill),
                ) {
                    Text("Connect Server", color = SonoraColors.AuroraTeal)
                }
            }
        }
    }
}
