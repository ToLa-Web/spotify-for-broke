package com.sonora.music.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.PlaybackSnapshot
import com.sonora.music.core.model.RepeatMode
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.SonoraRadii
import com.sonora.music.ui.theme.SonoraSizes
import com.sonora.music.ui.theme.formatDuration

/**
 * One-handed compact mini-player docked above the Android bottom navigation bar.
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
            .clip(RoundedCornerShape(SonoraRadii.md))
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
        shape = RoundedCornerShape(SonoraRadii.md),
        color = SonoraColors.SurfaceCard,
        border = BorderStroke(1.dp, SonoraColors.SubtleBorder),
        shadowElevation = 10.dp,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtworkBox(
                    coverArtPath = track.effectiveArtworkUrlOrPath,
                    seed = "${track.album}:${track.artist}",
                    uiController = uiController,
                    modifier = Modifier.size(44.dp),
                    cornerRadius = SonoraRadii.sm,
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
                        text = if (track.isExternal) "${track.artist} · ${providerShortLabel(track.sourceType)}" else track.artist,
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
                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = Color.White,
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (snapshot.isBuffering && snapshot.isPlaying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF0A0B0F),
                            )
                        } else {
                            Icon(
                                imageVector = if (snapshot.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                tint = Color(0xFF0A0B0F),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
            LinearProgressIndicator(
                progress = { snapshot.progress },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = SonoraColors.AuroraTeal,
                trackColor = Color.White.copy(alpha = 0.08f),
            )
        }
    }
}

/**
 * Refined Windows Desktop bottom playback bar with balanced three-section layout:
 * Left: artwork + title/artist + like tightly grouped.
 * Center: crisp white Play/Pause + shuffle/repeat dots + sleek hover seek bar.
 * Right: details, queue, sleek custom volume slider, and full-screen expand.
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
    onOpenTrackDetails: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val track = snapshot.currentTrack
    val playHoverSource = remember { MutableInteractionSource() }
    val isPlayHovered by playHoverSource.collectIsHoveredAsState()
    val playScale by animateFloatAsState(if (isPlayHovered) 1.07f else 1f, tween(120), label = "playBtnScale")

    Surface(
        modifier = modifier.fillMaxWidth().height(SonoraSizes.playerBarHeight),
        color = SonoraColors.PlayerBarBg,
        shadowElevation = 16.dp,
    ) {
        Column {
            HorizontalDivider(color = SonoraColors.Divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // LEFT: Current Track Info + Tight Like Button
                Row(
                    modifier = Modifier.weight(0.30f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (track != null) {
                        val infoHover = remember { MutableInteractionSource() }
                        val isInfoHovered by infoHover.collectIsHoveredAsState()
                        val infoBg by animateColorAsState(
                            if (isInfoHovered) SonoraColors.HoverOverlay else Color.Transparent,
                            tween(140),
                            label = "nowInfoBg",
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clip(RoundedCornerShape(SonoraRadii.sm))
                                .background(infoBg)
                                .hoverable(infoHover)
                                .clickable(onClick = onExpandNowPlaying)
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ArtworkBox(
                                coverArtPath = track.effectiveArtworkUrlOrPath,
                                seed = "${track.album}:${track.artist}",
                                uiController = uiController,
                                modifier = Modifier
                                    .size(52.dp)
                                    .shadow(6.dp, RoundedCornerShape(SonoraRadii.sm)),
                                cornerRadius = SonoraRadii.sm,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.widthIn(max = 220.dp)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = SonoraColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (track.isExternal) {
                                        "${track.artist} · ${providerShortLabel(track.sourceType)}"
                                    } else {
                                        track.artist
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SonoraColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = { onToggleLike(track.id) },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = "Like",
                                tint = if (track.isLiked) SonoraColors.RoseHeart else SonoraColors.TextSecondary,
                                modifier = Modifier.size(19.dp),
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

                // CENTER: Balanced Transport Controls + Sleek Seek Bar
                Column(
                    modifier = Modifier
                        .weight(0.40f)
                        .padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ToggleTransportButton(
                            active = snapshot.shuffleEnabled,
                            onClick = onToggleShuffle,
                        ) { tint ->
                            Icon(
                                imageVector = Icons.Filled.Shuffle,
                                contentDescription = "Shuffle",
                                tint = tint,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onPrevious, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.Filled.SkipPrevious,
                                contentDescription = "Previous",
                                tint = SonoraColors.TextPrimary.copy(alpha = 0.92f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Surface(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            color = Color.White,
                            modifier = Modifier
                                .size(38.dp)
                                .scale(playScale)
                                .hoverable(playHoverSource),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (snapshot.isBuffering && snapshot.isPlaying) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color(0xFF0A0B0F),
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (snapshot.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                        tint = Color(0xFF0A0B0F),
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.Filled.SkipNext,
                                contentDescription = "Next",
                                tint = SonoraColors.TextPrimary.copy(alpha = 0.92f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        ToggleTransportButton(
                            active = snapshot.repeatMode != RepeatMode.OFF,
                            onClick = onCycleRepeat,
                        ) { tint ->
                            Icon(
                                imageVector = if (snapshot.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                contentDescription = "Repeat",
                                tint = tint,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 580.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatDuration(snapshot.positionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = SonoraColors.TextMuted,
                            textAlign = TextAlign.End,
                            modifier = Modifier.width(38.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        InteractiveSeekBar(
                            positionMs = snapshot.positionMs,
                            durationMs = snapshot.durationMs,
                            onSeekFinished = onSeek,
                            showTimeLabels = false,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = formatDuration(snapshot.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = SonoraColors.TextMuted,
                            modifier = Modifier.width(38.dp),
                        )
                    }
                }

                // RIGHT: Details, Queue, Sleek Volume Slider, Expand
                Row(
                    modifier = Modifier.weight(0.30f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onOpenTrackDetails != null && track != null) {
                        IconButton(onClick = onOpenTrackDetails, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = "Track details",
                                tint = SonoraColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    ToggleTransportButton(
                        active = isQueueVisible,
                        onClick = onToggleQueue,
                    ) { tint ->
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = "Queue",
                            tint = tint,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onToggleMute, modifier = Modifier.size(34.dp)) {
                        val icon = when {
                            snapshot.isMuted || snapshot.volume == 0f -> Icons.AutoMirrored.Filled.VolumeOff
                            snapshot.volume < 0.45f -> Icons.AutoMirrored.Filled.VolumeDown
                            else -> Icons.AutoMirrored.Filled.VolumeUp
                        }
                        Icon(icon, contentDescription = "Volume", tint = SonoraColors.TextSecondary, modifier = Modifier.size(19.dp))
                    }
                    SleekVolumeSlider(
                        value = snapshot.volume,
                        onValueChange = onVolumeChange,
                        modifier = Modifier.width(96.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = onExpandNowPlaying, enabled = track != null, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Filled.OpenInFull,
                            contentDescription = "Full-screen Now Playing",
                            tint = if (track != null) SonoraColors.TextSecondary else SonoraColors.TextMuted.copy(alpha = 0.4f),
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleTransportButton(
    active: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
            icon(if (active) SonoraColors.AuroraTeal else SonoraColors.TextSecondary)
        }
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (active) SonoraColors.AuroraTeal else Color.Transparent),
        )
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
        Row(modifier = Modifier.fillMaxHeight()) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(SonoraColors.Divider),
            )
            Column(modifier = Modifier.weight(1f).padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Queue",
                        style = MaterialTheme.typography.titleLarge,
                        color = SonoraColors.TextPrimary,
                    )
                    IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, contentDescription = "Close queue", tint = SonoraColors.TextSecondary, modifier = Modifier.size(19.dp))
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = onSaveAsPlaylist,
                        enabled = snapshot.queue.isNotEmpty(),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = SonoraColors.AuroraTeal, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save Playlist", color = SonoraColors.AuroraTeal, style = MaterialTheme.typography.labelLarge)
                    }
                    TextButton(
                        onClick = onClearUpcoming,
                        enabled = snapshot.upNext.isNotEmpty(),
                    ) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = null, tint = SonoraColors.TextSecondary, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Clear", color = SonoraColors.TextSecondary, style = MaterialTheme.typography.labelLarge)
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
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        itemsIndexed(snapshot.queue, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
                            val isCurrent = index == snapshot.currentIndex
                            val hover = remember { MutableInteractionSource() }
                            val isHovered by hover.collectIsHoveredAsState()
                            val bg by animateColorAsState(
                                when {
                                    isCurrent -> SonoraColors.AuroraTeal.copy(alpha = 0.12f)
                                    isHovered -> SonoraColors.HoverOverlay
                                    else -> Color.Transparent
                                },
                                tween(140),
                                label = "qItemBg",
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(SonoraRadii.sm))
                                    .background(bg)
                                    .hoverable(hover)
                                    .clickable { onJumpToIndex(index) }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ArtworkBox(
                                    coverArtPath = track.effectiveArtworkUrlOrPath,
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
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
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
                                if (!isCurrent && isHovered) {
                                    IconButton(
                                        onClick = { onMoveItem(index, (index - 1).coerceAtLeast(0)) },
                                        enabled = index > 0,
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up", tint = SonoraColors.TextSecondary, modifier = Modifier.size(15.dp))
                                    }
                                    IconButton(
                                        onClick = { onMoveItem(index, (index + 1).coerceAtMost(snapshot.queue.lastIndex)) },
                                        enabled = index < snapshot.queue.lastIndex,
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down", tint = SonoraColors.TextSecondary, modifier = Modifier.size(15.dp))
                                    }
                                    IconButton(
                                        onClick = { onRemoveItem(index) },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "Remove", tint = SonoraColors.TextMuted, modifier = Modifier.size(15.dp))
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
