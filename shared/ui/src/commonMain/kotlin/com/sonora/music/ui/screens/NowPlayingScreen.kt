package com.sonora.music.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Copyright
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
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.sonora.music.core.model.PlaybackSnapshot
import com.sonora.music.core.model.RepeatMode
import com.sonora.music.core.model.Track
import com.sonora.music.ui.components.ArtworkBox
import com.sonora.music.ui.components.FormatBadge
import com.sonora.music.ui.components.InteractiveSeekBar
import com.sonora.music.ui.components.ProviderBadge
import com.sonora.music.ui.components.SleekVolumeSlider
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.SonoraRadii

/**
 * Full-Screen Now Playing interface:
 * - Wide desktop (>= 860dp): Editorial two-column Apple Music / Spotify theater layout.
 * - Mobile / Compact (< 860dp): One-handed thumb-reachable vertical layout for Samsung Android.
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
    onOpenDetails: () -> Unit = onMoreOptions,
    modifier: Modifier = Modifier,
) {
    val track = snapshot.currentTrack ?: return
    val artworkPath = track.effectiveArtworkUrlOrPath
    val fallbackPair = remember(track.id) { SonoraColors.gradientForSeed("${track.album}:${track.artist}") }
    var extractedColor by remember(artworkPath) { mutableStateOf<Color?>(null) }
    val ambientTarget = extractedColor ?: fallbackPair.first
    val animatedAmbient by animateColorAsState(
        targetValue = ambientTarget,
        animationSpec = tween(durationMillis = 550),
        label = "ambient",
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(SonoraColors.ObsidianBg)
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to animatedAmbient.copy(alpha = 0.42f),
                        0.52f to SonoraColors.ObsidianBg.copy(alpha = 0.94f),
                        1.0f to SonoraColors.ObsidianBg,
                    ),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val useTheaterTwoColumn = maxWidth >= 860.dp && maxHeight >= 520.dp

        if (useTheaterTwoColumn) {
            // Wide Desktop Editorial Theater Layout
            val artSize = min(min(maxWidth * 0.34f, maxHeight * 0.56f), 420.dp).coerceAtLeast(240.dp)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 36.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Top Bar
                NowPlayingTopBar(
                    track = track,
                    onDismiss = onDismiss,
                    onMoreOptions = onMoreOptions,
                    modifier = Modifier.widthIn(max = 1180.dp).fillMaxWidth(),
                )

                // Center two-column stage
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(max = 1120.dp)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(56.dp),
                    ) {
                        // Left: Large square album art with subtle dominant-color ambient glow
                        ArtworkBox(
                            coverArtPath = artworkPath,
                            seed = "${track.album}:${track.artist}",
                            uiController = uiController,
                            cornerRadius = SonoraRadii.xl,
                            onDominantColor = { extractedColor = it },
                            modifier = Modifier
                                .size(artSize)
                                .shadow(
                                    elevation = 36.dp,
                                    shape = RoundedCornerShape(SonoraRadii.xl),
                                    ambientColor = animatedAmbient.copy(alpha = 0.7f),
                                    spotColor = Color.Black.copy(alpha = 0.85f),
                                ),
                        )

                        // Right: Track metadata, progress, transport, volume, attribution
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(SonoraRadii.pill))
                                        .clickable(onClick = onOpenDetails),
                                ) {
                                    ProviderBadge(sourceType = track.sourceType)
                                }
                                FormatBadge(track.qualityLabel)
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                }
                                IconButton(
                                    onClick = { onToggleLike(track.id) },
                                    modifier = Modifier.size(44.dp),
                                ) {
                                    Icon(
                                        imageVector = if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = "Like track",
                                        tint = if (track.isLiked) SonoraColors.RoseHeart else SonoraColors.TextPrimary,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }

                            snapshot.error?.let { playbackError ->
                                Text(
                                    text = playbackError,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = SonoraColors.ErrorRed,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Spacer(Modifier.height(4.dp))

                            // Seek bar
                            InteractiveSeekBar(
                                positionMs = snapshot.positionMs,
                                durationMs = snapshot.durationMs,
                                onSeekFinished = onSeek,
                                activeColor = Color.White,
                                hoverActiveColor = SonoraColors.AuroraTeal,
                                showTimeLabels = true,
                                alwaysShowThumb = false,
                            )

                            // Transport controls
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                NowPlayingControlWithDot(active = snapshot.shuffleEnabled) {
                                    IconButton(onClick = onToggleShuffle, modifier = Modifier.size(44.dp)) {
                                        Icon(
                                            imageVector = Icons.Filled.Shuffle,
                                            contentDescription = "Shuffle",
                                            tint = if (snapshot.shuffleEnabled) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                                IconButton(onClick = onPrevious, modifier = Modifier.size(50.dp)) {
                                    Icon(
                                        imageVector = Icons.Filled.SkipPrevious,
                                        contentDescription = "Previous",
                                        tint = SonoraColors.TextPrimary,
                                        modifier = Modifier.size(34.dp),
                                    )
                                }
                                Surface(
                                    onClick = onTogglePlayPause,
                                    shape = CircleShape,
                                    color = Color.White,
                                    shadowElevation = 16.dp,
                                    modifier = Modifier.size(64.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (snapshot.isBuffering && snapshot.isPlaying) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(24.dp),
                                                strokeWidth = 2.5.dp,
                                                color = Color(0xFF0A0B0F),
                                            )
                                        } else {
                                            Icon(
                                                imageVector = if (snapshot.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                                tint = Color(0xFF0A0B0F),
                                                modifier = Modifier.size(32.dp),
                                            )
                                        }
                                    }
                                }
                                IconButton(onClick = onNext, modifier = Modifier.size(50.dp)) {
                                    Icon(
                                        imageVector = Icons.Filled.SkipNext,
                                        contentDescription = "Next",
                                        tint = SonoraColors.TextPrimary,
                                        modifier = Modifier.size(34.dp),
                                    )
                                }
                                NowPlayingControlWithDot(active = snapshot.repeatMode != RepeatMode.OFF) {
                                    IconButton(onClick = onCycleRepeat, modifier = Modifier.size(44.dp)) {
                                        Icon(
                                            imageVector = if (snapshot.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                            contentDescription = "Repeat",
                                            tint = if (snapshot.repeatMode != RepeatMode.OFF) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }

                            // Volume + utility controls
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IconButton(onClick = onToggleMute, modifier = Modifier.size(34.dp)) {
                                    val volIcon = when {
                                        snapshot.isMuted || snapshot.volume == 0f -> Icons.AutoMirrored.Filled.VolumeOff
                                        snapshot.volume < 0.45f -> Icons.AutoMirrored.Filled.VolumeDown
                                        else -> Icons.AutoMirrored.Filled.VolumeUp
                                    }
                                    Icon(volIcon, contentDescription = "Volume", tint = SonoraColors.TextSecondary, modifier = Modifier.size(19.dp))
                                }
                                SleekVolumeSlider(
                                    value = snapshot.volume,
                                    onValueChange = onVolumeChange,
                                    alwaysShowThumb = false,
                                    modifier = Modifier.width(160.dp),
                                )
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(38.dp)) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                        contentDescription = "Add to playlist",
                                        tint = SonoraColors.TextSecondary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                IconButton(onClick = onOpenQueue, modifier = Modifier.size(38.dp)) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                        contentDescription = "Open queue",
                                        tint = SonoraColors.TextSecondary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }

                            val licenseBanner = track.licenseInfo?.takeIf { it.isNotBlank() }
                            if (track.isExternal && licenseBanner != null) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(SonoraRadii.sm))
                                        .clickable(onClick = onOpenDetails)
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Copyright,
                                        contentDescription = "Licensing",
                                        tint = SonoraColors.TextMuted,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = licenseBanner,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SonoraColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Compact / Samsung Android Mobile One-Handed Layout
            val artSize = min(min(maxWidth - 64.dp, maxHeight * 0.36f), 320.dp).coerceAtLeast(180.dp)
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    NowPlayingTopBar(
                        track = track,
                        onDismiss = onDismiss,
                        onMoreOptions = onMoreOptions,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Spacer(Modifier.weight(0.6f))

                    ArtworkBox(
                        coverArtPath = artworkPath,
                        seed = "${track.album}:${track.artist}",
                        uiController = uiController,
                        cornerRadius = 20.dp,
                        onDominantColor = { extractedColor = it },
                        modifier = Modifier
                            .size(artSize)
                            .shadow(
                                elevation = 24.dp,
                                shape = RoundedCornerShape(20.dp),
                                ambientColor = animatedAmbient,
                                spotColor = animatedAmbient,
                            ),
                    )

                    Spacer(Modifier.weight(0.7f))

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
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }

                    snapshot.error?.let { playbackError ->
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

                    InteractiveSeekBar(
                        positionMs = snapshot.positionMs,
                        durationMs = snapshot.durationMs,
                        onSeekFinished = onSeek,
                        activeColor = Color.White,
                        hoverActiveColor = SonoraColors.AuroraTeal,
                        showTimeLabels = true,
                        alwaysShowThumb = !isWideLayout,
                    )

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        IconButton(onClick = onToggleShuffle, modifier = Modifier.size(44.dp)) {
                            Icon(
                                imageVector = Icons.Filled.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (snapshot.shuffleEnabled) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        IconButton(onClick = onPrevious, modifier = Modifier.size(52.dp)) {
                            Icon(
                                imageVector = Icons.Filled.SkipPrevious,
                                contentDescription = "Previous",
                                tint = SonoraColors.TextPrimary,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        Surface(
                            onClick = onTogglePlayPause,
                            shape = CircleShape,
                            color = Color.White,
                            shadowElevation = 14.dp,
                            modifier = Modifier.size(66.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (snapshot.isBuffering && snapshot.isPlaying) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(26.dp),
                                        strokeWidth = 2.5.dp,
                                        color = Color(0xFF0A0B0F),
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (snapshot.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                                        tint = Color(0xFF0A0B0F),
                                        modifier = Modifier.size(34.dp),
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onNext, modifier = Modifier.size(52.dp)) {
                            Icon(
                                imageVector = Icons.Filled.SkipNext,
                                contentDescription = "Next",
                                tint = SonoraColors.TextPrimary,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        IconButton(onClick = onCycleRepeat, modifier = Modifier.size(44.dp)) {
                            Icon(
                                imageVector = if (snapshot.repeatMode == RepeatMode.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                                contentDescription = "Repeat",
                                tint = if (snapshot.repeatMode != RepeatMode.OFF) SonoraColors.AuroraTeal else SonoraColors.TextSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onToggleMute, modifier = Modifier.size(34.dp)) {
                            val volIcon = when {
                                snapshot.isMuted || snapshot.volume == 0f -> Icons.AutoMirrored.Filled.VolumeOff
                                snapshot.volume < 0.45f -> Icons.AutoMirrored.Filled.VolumeDown
                                else -> Icons.AutoMirrored.Filled.VolumeUp
                            }
                            Icon(volIcon, contentDescription = "Volume", tint = SonoraColors.TextSecondary, modifier = Modifier.size(19.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        SleekVolumeSlider(
                            value = snapshot.volume,
                            onValueChange = onVolumeChange,
                            alwaysShowThumb = !isWideLayout,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                    }

                    val licenseBanner = track.licenseInfo?.takeIf { it.isNotBlank() }
                    if (track.isExternal && licenseBanner != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenDetails)
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Copyright,
                                contentDescription = "Licensing",
                                tint = SonoraColors.TextMuted,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = licenseBanner,
                                style = MaterialTheme.typography.labelSmall,
                                color = SonoraColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(SonoraRadii.pill))
                                .clickable(onClick = onOpenDetails),
                        ) {
                            ProviderBadge(sourceType = track.sourceType)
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
    }
}

@Composable
private fun NowPlayingTopBar(
    track: Track,
    onDismiss: () -> Unit,
    onMoreOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = "Minimize",
                tint = SonoraColors.TextPrimary,
                modifier = Modifier.size(28.dp),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = when {
                    track.isExternal -> "STREAMING FROM ${track.sourceType.displayLabel.uppercase()}"
                    track.sourceType.isRemote -> "STREAMING FROM SERVER"
                    else -> "PLAYING FROM DEVICE"
                },
                style = MaterialTheme.typography.labelSmall,
                color = SonoraColors.TextSecondary,
            )
            if (track.album.isNotBlank() && !track.album.equals(track.sourceType.displayLabel, ignoreCase = true)) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = track.album,
                    style = MaterialTheme.typography.labelLarge,
                    color = SonoraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onMoreOptions) {
            Icon(
                imageVector = Icons.Filled.MoreVert,
                contentDescription = "Track options",
                tint = SonoraColors.TextPrimary,
            )
        }
    }
}

@Composable
private fun NowPlayingControlWithDot(
    active: Boolean,
    content: @Composable () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        content()
        Box(
            modifier = Modifier
                .size(4.dp)
                .clip(CircleShape)
                .background(if (active) SonoraColors.AuroraTeal else Color.Transparent),
        )
    }
}
