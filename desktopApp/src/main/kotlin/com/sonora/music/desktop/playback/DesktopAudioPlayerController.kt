package com.sonora.music.desktop.playback

import com.sonora.music.core.model.Track
import com.sonora.music.core.player.AudioPlayerController
import com.sonora.music.core.player.PlayerEngineEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicReference

class DesktopAudioPlayerController : AudioPlayerController {
    private data class AuthContext(
        val serverUrl: String = "",
        val accessToken: String? = null,
    )

    private val _events = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 64)
    override val events: Flow<PlayerEngineEvent> = _events.asSharedFlow()

    private val authContextRef = AtomicReference(AuthContext())

    private val engine = JvmAudioEngine(
        onPositionUpdate = { pos, dur -> _events.tryEmit(PlayerEngineEvent.PositionUpdate(pos, dur)) },
        onPlayingChanged = { playing -> _events.tryEmit(PlayerEngineEvent.PlayingChanged(playing)) },
        onBufferingChanged = { buffering -> _events.tryEmit(PlayerEngineEvent.BufferingChanged(buffering)) },
        onTrackCompleted = { _events.tryEmit(PlayerEngineEvent.TrackCompleted) },
        onError = { msg -> _events.tryEmit(PlayerEngineEvent.Error(msg)) },
    )

    override fun updateAuthContext(serverUrl: String, accessToken: String?) {
        authContextRef.set(
            AuthContext(
                serverUrl = serverUrl.trim(),
                accessToken = accessToken?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
    }

    override fun loadTrack(
        track: Track,
        startPositionMs: Long,
        autoPlay: Boolean,
        coverArtBytes: ByteArray?,
        resolvedStreamUrl: String?,
        requestHeaders: Map<String, String>,
    ) {
        val auth = authContextRef.get()
        if (track.isExternal) {
            val externalUrl = resolvedStreamUrl?.trim()
            if (externalUrl.isNullOrBlank() ||
                (!externalUrl.startsWith("http://", ignoreCase = true) && !externalUrl.startsWith("https://", ignoreCase = true))
            ) {
                _events.tryEmit(PlayerEngineEvent.Error("External stream URL unavailable for \"${track.title}\""))
                return
            }
            engine.load(
                localPath = null,
                streamUrl = externalUrl,
                backendServerUrl = auth.serverUrl,
                authToken = auth.accessToken,
                format = track.format,
                knownDurationMs = track.durationMs,
                startPositionMs = startPositionMs,
                autoPlay = autoPlay,
                requestHeaders = requestHeaders,
            )
            return
        }

        engine.load(
            localPath = track.localUri,
            streamUrl = resolvedStreamUrl?.takeIf { it.isNotBlank() } ?: track.streamUrl,
            backendServerUrl = auth.serverUrl,
            authToken = auth.accessToken,
            format = track.format,
            knownDurationMs = track.durationMs,
            startPositionMs = startPositionMs,
            autoPlay = autoPlay,
            requestHeaders = requestHeaders,
        )
    }

    override fun play() = engine.play()

    override fun pause() = engine.pause()

    override fun seekTo(positionMs: Long) = engine.seekTo(positionMs)

    override fun setVolume(volume: Float) = engine.setVolume(volume)

    override fun stop() = engine.stop()

    override fun release() = engine.release()
}
