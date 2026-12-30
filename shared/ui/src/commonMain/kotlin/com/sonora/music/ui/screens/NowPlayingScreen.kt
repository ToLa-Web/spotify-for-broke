package com.sonora.music.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.PlaybackSnapshot
import com.sonora.music.core.model.RepeatMode
import com.sonora.music.ui.components.ArtworkBox
import com.sonora.music.ui.components.FormatBadge
import com.sonora.music.ui.components.InteractiveSeekBar
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors

/**
 * Full-Screen Now Playing interface optimized for one-handed Samsung Android ergonomics
 * and rich desktop theater viewing, with dynamic album-art ambient lighting.
 */
@Composable
fun NowPlayingScreen(
    snapshot: PlaybackSnapshot,
    uiController: SonoraUiController,
    isWideLayout: Boolean,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: (String) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onOpenQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onMoreOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = snapshot.currentTrack ?: return
    val fallbackPair = remember(track.id) { SonoraColors.gradientForSeed("${track.album}:${track.artist}") }
    var extractedColor by remember(track.coverArtPath) { mutableStateOf<Color?>(null) }
    val ambientTarget = extractedColor ?: fallbackPair.first
    val animatedAmbient by animateColorAsState(
        targetValue = ambientTarget,
        animationSpec = tween(durationMillis = 550),
        label = "ambient",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to animatedAmbient.copy(alpha = 0.65f),
                        0.45f to SonoraColors.SurfaceDark,
                        1.0f to SonoraColors.ObsidianBg,
                    ),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (isWideLayout) 560.dp else 480.dp)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Minimize",
                        tint = SonoraColors.TextPrimary,
                        modifier = Modifier.size(30.dp),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (track.sourceType == AudioSourceType.REMOTE) "STREAMING FROM SERVER" else "PLAYING FROM DEVICE",
                        style = MaterialTheme.typography.labelSmall,
                        color = SonoraColors.TextSecondary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = track.album,
                        style = MaterialTheme.typography.labelLarge,
                        color = SonoraColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onMoreOptions) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Track options",
                        tint = SonoraColors.TextPrimary,
                    )
                }
            }

            Spacer(Modifier.weight(0.6f))

            // Elevated large album cover art
            ArtworkBox(
                coverArtPath = track.coverArtPath,
                seed = "${track.album}:${track.artist}",
                uiController = uiController,
                cornerRadius = 22.dp,
                onDominantColor = { extractedColor = it },
                modifier = Modifier
                    .fillMaxWidth(if (isWideLayout) 0.72f else 0.90f)
                    .aspectRatio(1f)
                    .shadow(
                        elevation = 28.dp,
                        shape = RoundedCornerShape(22.dp),
                        ambientColor = animatedAmbient,
                        spotColor = animatedAmbient,
                    ),
            )

            Spacer(Modifier.weight(0.7f))

            // One-handed thumb-reachable bottom cluster
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = SonoraColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodyLarge,
                            color = SonoraColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        FormatBadge(track.qualityLabel)
                    }
                }
                IconButton(onClick = { onToggleLike(track.id) }) {
                    Icon(
                        imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Like track",
                        tint = if (track.isLiked) SonoraColors.RoseHeart else SonoraColors.TextPrimary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            val playbackError = snapshot.error
            if (playbackError != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = playbackError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SonoraColors.ErrorRed,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(14.dp))

            // Seek bar
            InteractiveSeekBar(
                positionMs = snapshot.positionMs,
                durationMs = snapshot.durationMs,
                onSeekFinished = onSeek,
                activeColor = SonoraColors.AuroraTeal,
                showTimeLabels = true,
            )

            Spacer(Modifier.height(12.dp))

            // Primary transport controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onToggleShuffle, modifier = Modifier.size(46.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (snapshot.shuffleEnabled) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = onPrevious, modifier = Modifier.size(54.dp)) {
                    Icon(
                        imageVector = Icons.Filled.SkipPrevious,
                        contentDescription = "Previous",
                        tint = SonoraColors.TextPrimary,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Surface(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    color = SonoraColors.AuroraTeal,
                    shadowElevation = 10.dp,
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (snapshot.isBuffering && snapshot.isPlaying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(30.dp),
                                strokeWidth = 3.dp,
                                color = Color(0xFF041A15),
                            )
                        } else {
                            Icon(
                                imageVector = if (snapshot.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                tint = Color(0xFF041A15),
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.size(54.dp)) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "Next",
                        tint = SonoraColors.TextPrimary,
                        modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = onCycleRepeat, modifier = Modifier.size(46.dp)) {
                    Icon(
                        imageVector = if (snapshot.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = "Repeat",
                        tint = if (snapshot.repeatMode != RepeatMode.OFF) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Volume slider row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onToggleMute, modifier = Modifier.size(36.dp)) {
                    val volIcon = when {
                        snapshot.isMuted || snapshot.volume == 0f -> Icons.AutoMirrored.Filled.VolumeOff
                        snapshot.volume < 0.45f -> Icons.AutoMirrored.Filled.VolumeDown
                        else -> Icons.AutoMirrored.Filled.VolumeUp
                    }
                    Icon(volIcon, contentDescription = "Volume", tint = SonoraColors.TextSecondary, modifier = Modifier.size(20.dp))
                }
                Slider(
                    value = snapshot.volume,
                    onValueChange = onVolumeChange,
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = SonoraColors.TextPrimary.copy(alpha = 0.85f),
                        inactiveTrackColor = SonoraColors.SurfaceHighlight,
                    ),
                )
            }

            // Bottom utility bar (Source badge, Add to Playlist, Queue)
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = SonoraColors.SurfaceElevated.copy(alpha = 0.85f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (track.sourceType == AudioSourceType.REMOTE) Icons.Filled.Cloud else Icons.Filled.Smartphone,
                            contentDescription = null,
                            tint = SonoraColors.AuroraTeal,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (track.sourceType == AudioSourceType.REMOTE) "Sonora Server" else "Local Audio",
                            style = MaterialTheme.typography.labelSmall,
                            color = SonoraColors.TextPrimary,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onAddToPlaylist) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = "Add to playlist",
                            tint = SonoraColors.TextSecondary,
                        )
                    }
                    IconButton(onClick = onOpenQueue) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = "Open queue",
                            tint = SonoraColors.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}
