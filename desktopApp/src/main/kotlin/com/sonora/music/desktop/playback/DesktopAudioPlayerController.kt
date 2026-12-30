package com.sonora.music.desktop.playback

import com.sonora.music.core.model.Track
import com.sonora.music.core.player.AudioPlayerController
import com.sonora.music.core.player.PlayerEngineEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicReference

class DesktopAudioPlayerController : AudioPlayerController {
    private val _events = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 64)
    override val events: Flow<PlayerEngineEvent> = _events.asSharedFlow()

    private val accessTokenRef = AtomicReference<String?>(null)

    private val engine = JvmAudioEngine(
        onPositionUpdate = { pos, dur -> _events.tryEmit(PlayerEngineEvent.PositionUpdate(pos, dur)) },
        onPlayingChanged = { playing -> _events.tryEmit(PlayerEngineEvent.PlayingChanged(playing)) },
        onBufferingChanged = { buffering -> _events.tryEmit(PlayerEngineEvent.BufferingChanged(buffering)) },
        onTrackCompleted = { _events.tryEmit(PlayerEngineEvent.TrackCompleted) },
        onError = { msg -> _events.tryEmit(PlayerEngineEvent.Error(msg)) },
    )

    override fun updateAuthContext(serverUrl: String, accessToken: String?) {
        accessTokenRef.set(accessToken)
    }

    override fun loadTrack(
        track: Track,
        startPositionMs: Long,
        autoPlay: Boolean,
        coverArtBytes: ByteArray?,
    ) {
        engine.load(
            localPath = track.localUri,
            streamUrl = track.streamUrl,
            authToken = accessTokenRef.get(),
            format = track.format,
            knownDurationMs = track.durationMs,
            startPositionMs = startPositionMs,
            autoPlay = autoPlay,
        )
    }

    override fun play() = engine.play()

    override fun pause() = engine.pause()

    override fun seekTo(positionMs: Long) = engine.seekTo(positionMs)

    override fun setVolume(volume: Float) = engine.setVolume(volume)

    override fun stop() = engine.stop()

    override fun release() = engine.release()
}
