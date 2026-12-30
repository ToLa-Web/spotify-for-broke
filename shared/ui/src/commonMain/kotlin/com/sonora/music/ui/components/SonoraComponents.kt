package com.sonora.music.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.draw.clip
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
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.Track
import com.sonora.music.ui.state.CachedArtwork
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.formatDuration

/**
 * Original Sonora acoustic-wave vector logo mark.
 */
@Composable
fun SonoraBrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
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
    cornerRadius: Dp = 10.dp,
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
                tint = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxSize(0.42f),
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
) {
    val bg = if (isCurrentTrack) SonoraColors.AuroraTeal.copy(alpha = 0.11f) else Color.Transparent

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (indexLabel != null) {
            Box(
                modifier = Modifier.width(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isCurrentTrack && isPlaying) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = "Playing",
                        tint = SonoraColors.AuroraTeal,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Text(
                        text = indexLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isCurrentTrack) SonoraColors.AuroraTeal else SonoraColors.TextMuted,
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
        }

        Box(modifier = Modifier.size(48.dp)) {
            ArtworkBox(
                coverArtPath = track.coverArtPath,
                seed = "${track.album}:${track.artist}",
                uiController = uiController,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 8.dp,
            )
            if (isCurrentTrack) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Filled.GraphicEq else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = SonoraColors.AuroraTeal,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isCurrentTrack) SonoraColors.AuroraTeal else SonoraColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (track.sourceType == AudioSourceType.REMOTE) {
                    Icon(
                        imageVector = Icons.Filled.Cloud,
                        contentDescription = "Streamed",
                        tint = SonoraColors.ElectricViolet,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = "${track.artist} · ${track.album}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SonoraColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                FormatBadge(track.format.name)
            }
        }

        Spacer(Modifier.width(8.dp))

        Text(
            text = formatDuration(track.durationMs),
            style = MaterialTheme.typography.bodyMedium,
            color = SonoraColors.TextMuted,
        )

        IconButton(onClick = onToggleLike, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = if (track.isLiked) "Unlike" else "Like",
                tint = if (track.isLiked) SonoraColors.RoseHeart else SonoraColors.TextMuted,
                modifier = Modifier.size(19.dp),
            )
        }

        IconButton(onClick = onMoreClick, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = "Track options",
                tint = SonoraColors.TextSecondary,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
fun FormatBadge(label: String, modifier: Modifier = Modifier) {
    val isLossless = label.equals("FLAC", ignoreCase = true) || label.equals("WAV", ignoreCase = true)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(4.dp),
        color = if (isLossless) SonoraColors.AuroraTeal.copy(alpha = 0.16f) else SonoraColors.SurfaceHighlight,
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = if (isLossless) SonoraColors.AuroraTealBright else SonoraColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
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
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = SonoraColors.SurfaceElevated,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
            ) {
                ArtworkBox(
                    coverArtPath = album.coverArtPath,
                    seed = "${album.title}:${album.artist}",
                    uiController = uiController,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 10.dp,
                )
                Surface(
                    onClick = onPlayClick,
                    shape = CircleShape,
                    color = SonoraColors.AuroraTeal,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Play album",
                            tint = Color(0xFF041A15),
                            modifier = Modifier.size(22.dp),
                        )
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
                text = album.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = SonoraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ArtistCard(
    artist: Artist,
    uiController: SonoraUiController,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = SonoraColors.SurfaceElevated,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ArtworkBox(
                coverArtPath = artist.coverArtPath,
                seed = artist.name,
                uiController = uiController,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = 120.dp,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = artist.name,
                style = MaterialTheme.typography.titleMedium,
                color = SonoraColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${artist.trackCount} songs · ${artist.albumCount} albums",
                style = MaterialTheme.typography.bodyMedium,
                color = SonoraColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = SonoraColors.SurfaceElevated,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
            ) {
                ArtworkBox(
                    coverArtPath = coverArtPath,
                    seed = "pl:${playlist.id}:${playlist.name}",
                    uiController = uiController,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 10.dp,
                )
                Surface(
                    onClick = onPlayClick,
                    shape = CircleShape,
                    color = SonoraColors.AuroraTeal,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Play playlist",
                            tint = Color(0xFF041A15),
                            modifier = Modifier.size(22.dp),
                        )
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
            Text(
                text = "${playlist.trackIds.size} songs",
                style = MaterialTheme.typography.bodyMedium,
                color = SonoraColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun InteractiveSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeekFinished: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = SonoraColors.AuroraTeal,
    showTimeLabels: Boolean = true,
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val playbackFraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val displayFraction = if (isDragging) dragFraction else playbackFraction
    val displayPositionMs = if (isDragging) (dragFraction * durationMs).toLong() else positionMs

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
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
            Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
                val trackH = if (isDragging) 6.dp.toPx() else 4.dp.toPx()
                val centerY = size.height / 2f
                val activeW = (size.width * displayFraction).coerceIn(0f, size.width)
                drawRoundRect(
                    color = SonoraColors.SurfaceHighlight,
                    topLeft = Offset(0f, centerY - trackH / 2f),
                    size = Size(size.width, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                )
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(0f, centerY - trackH / 2f),
                    size = Size(activeW, trackH),
                    cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
                )
                val thumbRadius = if (isDragging) 7.5.dp.toPx() else 5.5.dp.toPx()
                drawCircle(
                    color = Color.White,
                    radius = thumbRadius,
                    center = Offset(activeW.coerceIn(thumbRadius, size.width - thumbRadius), centerY),
                )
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

@Composable
fun EmptyLibraryBanner(
    onImportLocal: () -> Unit,
    onScanDefault: () -> Unit,
    onOpenSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = SonoraColors.SurfaceElevated,
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SonoraBrandMark(size = 56.dp)
            Spacer(Modifier.height(14.dp))
            Text(
                text = "Your personal music space",
                style = MaterialTheme.typography.headlineMedium,
                color = SonoraColors.TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Import local MP3, FLAC, WAV, OGG or M4A tracks, or connect your self-hosted Sonora server to stream and sync across Android and Windows.",
                style = MaterialTheme.typography.bodyMedium,
                color = SonoraColors.TextSecondary,
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onImportLocal,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SonoraColors.AuroraTeal,
                        contentColor = Color(0xFF041A15),
                    ),
                ) {
                    Text("Import Audio", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(onClick = onScanDefault) {
                    Text("Scan Music Folder", color = SonoraColors.TextPrimary)
                }
                OutlinedButton(onClick = onOpenSync) {
                    Text("Connect Server", color = SonoraColors.AuroraTeal)
                }
            }
        }
    }
}
