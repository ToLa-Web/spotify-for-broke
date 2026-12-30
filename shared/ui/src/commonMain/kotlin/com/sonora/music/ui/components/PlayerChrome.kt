package com.sonora.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.PlaybackSnapshot
import com.sonora.music.core.model.RepeatMode
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.formatDuration

/**
 * One-handed compact mini-player docked right above the Android bottom navigation bar.
 * Swipe left/right to skip next/previous; tap to open Full-Screen Now Playing.
 */
@Composable
fun CompactMiniPlayer(
    snapshot: PlaybackSnapshot,
    uiController: SonoraUiController,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleLike: (String) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = snapshot.currentTrack ?: return
    var dragAccum by remember(track.id) { mutableFloatStateOf(0f) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                    onDragEnd = {
                        when {
                            dragAccum < -90f -> onNext()
                            dragAccum > 90f -> onPrevious()
                        }
                        dragAccum = 0f
                    },
                )
            }
            .clickable(onClick = onExpand),
        shape = RoundedCornerShape(14.dp),
        color = SonoraColors.SurfaceCard,
        shadowElevation = 8.dp,
    ) {
        Column {
            LinearProgressIndicator(
                progress = { snapshot.progress },
                modifier = Modifier.fillMaxWidth().height(2.5.dp),
                color = SonoraColors.AuroraTeal,
                trackColor = SonoraColors.SurfaceHighlight,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtworkBox(
                    coverArtPath = track.coverArtPath,
                    seed = "${track.album}:${track.artist}",
                    uiController = uiController,
                    modifier = Modifier.size(46.dp),
                    cornerRadius = 8.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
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
                IconButton(onClick = { onToggleLike(track.id) }) {
                    Icon(
                        imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Like",
                        tint = if (track.isLiked) SonoraColors.RoseHeart else SonoraColors.TextSecondary,
                    )
                }
                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = SonoraColors.AuroraTeal,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (snapshot.isBuffering && snapshot.isPlaying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF041A15),
                            )
                        } else {
                            Icon(
                                imageVector = if (snapshot.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                tint = Color(0xFF041A15),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-width Windows Desktop bottom playback bar with transport, seek, queue, and volume slider.
 */
@Composable
fun DesktopPlaybackBar(
    snapshot: PlaybackSnapshot,
    isQueueVisible: Boolean,
    uiController: SonoraUiController,
    onExpandNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSeek: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onToggleQueue: () -> Unit,
    onToggleLike: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = snapshot.currentTrack

    Surface(
        modifier = modifier.fillMaxWidth().height(92.dp),
        color = SonoraColors.SurfaceDark,
        shadowElevation = 12.dp,
    ) {
        Column {
            HorizontalDivider(color = SonoraColors.Divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left: current track info
                Row(
                    modifier = Modifier
                        .weight(0.28f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = track != null, onClick = onExpandNowPlaying)
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (track != null) {
                        ArtworkBox(
                            coverArtPath = track.coverArtPath,
                            seed = "${track.album}:${track.artist}",
                            uiController = uiController,
                            modifier = Modifier.size(54.dp),
                            cornerRadius = 8.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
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
                        IconButton(onClick = { onToggleLike(track.id) }) {
                            Icon(
                                imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "Like",
                                tint = if (track.isLiked) SonoraColors.RoseHeart else SonoraColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        Text(
                            text = "Nothing playing",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SonoraColors.TextMuted,
                        )
                    }
                }

                // Center: transport controls + seek bar
                Column(
                    modifier = Modifier.weight(0.44f).padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(onClick = onToggleShuffle, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.Filled.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (snapshot.shuffleEnabled) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(onClick = onPrevious, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Filled.SkipPrevious,
                                contentDescription = "Previous",
                                tint = SonoraColors.TextPrimary,
                            )
                        }
                        Surface(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            color = SonoraColors.AuroraTeal,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (snapshot.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                    tint = Color(0xFF041A15),
                                )
                            }
                        }
                        IconButton(onClick = onNext, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Filled.SkipNext,
                                contentDescription = "Next",
                                tint = SonoraColors.TextPrimary,
                            )
                        }
                        IconButton(onClick = onCycleRepeat, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = if (snapshot.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                contentDescription = "Repeat",
                                tint = if (snapshot.repeatMode != RepeatMode.OFF) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatDuration(snapshot.positionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = SonoraColors.TextMuted,
                            modifier = Modifier.width(42.dp),
                        )
                        InteractiveSeekBar(
                            positionMs = snapshot.positionMs,
                            durationMs = snapshot.durationMs,
                            onSeekFinished = onSeek,
                            showTimeLabels = false,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = formatDuration(snapshot.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = SonoraColors.TextMuted,
                            modifier = Modifier.width(42.dp),
                        )
                    }
                }

                // Right: Queue, Volume, Full Screen
                Row(
                    modifier = Modifier.weight(0.28f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onToggleQueue) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = "Queue",
                            tint = if (isQueueVisible) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
                        )
                    }
                    IconButton(onClick = onToggleMute) {
                        val icon = when {
                            snapshot.isMuted || snapshot.volume == 0f -> Icons.AutoMirrored.Filled.VolumeOff
                            snapshot.volume < 0.45f -> Icons.AutoMirrored.Filled.VolumeDown
                            else -> Icons.AutoMirrored.Filled.VolumeUp
                        }
                        Icon(icon, contentDescription = "Volume", tint = SonoraColors.TextSecondary)
                    }
                    Slider(
                        value = snapshot.volume,
                        onValueChange = onVolumeChange,
                        valueRange = 0f..1f,
                        modifier = Modifier.width(110.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = SonoraColors.AuroraTeal,
                            inactiveTrackColor = SonoraColors.SurfaceHighlight,
                        ),
                    )
                    IconButton(onClick = onExpandNowPlaying, enabled = track != null) {
                        Icon(
                            imageVector = Icons.Filled.OpenInFull,
                            contentDescription = "Full-screen Now Playing",
                            tint = SonoraColors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun QueuePanel(
    snapshot: PlaybackSnapshot,
    uiController: SonoraUiController,
    onClose: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onRemoveItem: (Int) -> Unit,
    onClearUpcoming: () -> Unit,
    onSaveAsPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxHeight(),
        color = SonoraColors.SidebarBg,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Up Next Queue",
                    style = MaterialTheme.typography.titleLarge,
                    color = SonoraColors.TextPrimary,
                )
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close queue", tint = SonoraColors.TextSecondary)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onSaveAsPlaylist,
                    enabled = snapshot.queue.isNotEmpty(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save as Playlist", color = SonoraColors.AuroraTeal)
                }
                TextButton(
                    onClick = onClearUpcoming,
                    enabled = snapshot.upNext.isNotEmpty(),
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, tint = SonoraColors.TextSecondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear Upcoming", color = SonoraColors.TextSecondary)
                }
            }

            HorizontalDivider(color = SonoraColors.Divider, modifier = Modifier.padding(vertical = 8.dp))

            if (snapshot.queue.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Your queue is empty",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SonoraColors.TextMuted,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(snapshot.queue, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
                        val isCurrent = index == snapshot.currentIndex
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCurrent) SonoraColors.AuroraTeal.copy(alpha = 0.14f) else Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onJumpToIndex(index) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ArtworkBox(
                                    coverArtPath = track.coverArtPath,
                                    seed = "${track.album}:${track.artist}",
                                    uiController = uiController,
                                    modifier = Modifier.size(40.dp),
                                    cornerRadius = 6.dp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCurrent) SonoraColors.AuroraTeal else SonoraColors.TextPrimary,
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
                                if (!isCurrent) {
                                    IconButton(
                                        onClick = { onMoveItem(index, (index - 1).coerceAtLeast(0)) },
                                        enabled = index > 0,
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up", tint = SonoraColors.TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { onMoveItem(index, (index + 1).coerceAtMost(snapshot.queue.lastIndex)) },
                                        enabled = index < snapshot.queue.lastIndex,
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down", tint = SonoraColors.TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { onRemoveItem(index) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "Remove", tint = SonoraColors.TextMuted, modifier = Modifier.size(16.dp))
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
