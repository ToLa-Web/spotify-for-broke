package com.sonora.music.core.player

import com.sonora.music.core.model.Track
import kotlinx.coroutines.flow.Flow

sealed interface PlayerEngineEvent {
    data class PositionUpdate(val positionMs: Long, val durationMs: Long) : PlayerEngineEvent
    data class PlayingChanged(val isPlaying: Boolean) : PlayerEngineEvent
    data class BufferingChanged(val isBuffering: Boolean) : PlayerEngineEvent
    data object TrackCompleted : PlayerEngineEvent
    data class Error(val message: String) : PlayerEngineEvent
    data object RemoteNextRequested : PlayerEngineEvent
    data object RemotePreviousRequested : PlayerEngineEvent
    data object RemoteTogglePlayPauseRequested : PlayerEngineEvent
}

interface AudioPlayerController {
    val events: Flow<PlayerEngineEvent>

    fun updateAuthContext(serverUrl: String, accessToken: String?)

    fun loadTrack(
        track: Track,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
        coverArtBytes: ByteArray? = null,
        resolvedStreamUrl: String? = null,
        requestHeaders: Map<String, String> = emptyMap(),
    )

    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun setVolume(volume: Float)
    fun stop()
    fun release()
}
