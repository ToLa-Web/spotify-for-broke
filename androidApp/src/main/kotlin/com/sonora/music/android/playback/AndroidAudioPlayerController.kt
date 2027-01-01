package com.sonora.music.android.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.Track
import com.sonora.music.core.player.AudioPlayerController
import com.sonora.music.core.player.PlayerEngineEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class AndroidAudioPlayerController(
    private val context: Context,
) : AudioPlayerController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _events = MutableSharedFlow<PlayerEngineEvent>(extraBufferCapacity = 64)
    override val events: Flow<PlayerEngineEvent> = _events.asSharedFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var positionTickerJob: Job? = null
    private var desiredVolume: Float = 0.85f

    private var pendingLoad: PendingLoad? = null

    private data class PendingLoad(
        val track: Track,
        val startPositionMs: Long,
        val autoPlay: Boolean,
        val coverArtBytes: ByteArray?,
        val resolvedStreamUrl: String?,
        val requestHeaders: Map<String, String>,
    )

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _events.tryEmit(PlayerEngineEvent.PlayingChanged(isPlaying))
            if (isPlaying) startPositionTicker() else stopPositionTicker()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> _events.tryEmit(PlayerEngineEvent.BufferingChanged(true))
                Player.STATE_READY -> {
                    _events.tryEmit(PlayerEngineEvent.BufferingChanged(false))
                    mediaController?.let { c ->
                        val dur = c.duration.takeIf { it > 0L } ?: 0L
                        _events.tryEmit(PlayerEngineEvent.PositionUpdate(c.currentPosition.coerceAtLeast(0L), dur))
                    }
                }
                Player.STATE_ENDED -> {
                    stopPositionTicker()
                    _events.tryEmit(PlayerEngineEvent.BufferingChanged(false))
                    _events.tryEmit(PlayerEngineEvent.TrackCompleted)
                }
                Player.STATE_IDLE -> _events.tryEmit(PlayerEngineEvent.BufferingChanged(false))
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopPositionTicker()
            _events.tryEmit(PlayerEngineEvent.Error(error.localizedMessage ?: "Media3 playback error (${error.errorCodeName})"))
        }
    }

    init {
        connectToService()
        observeExternalCommands()
    }

    private fun connectToService() {
        scope.launch {
            runCatching {
                val token = SessionToken(context, ComponentName(context, SonoraPlaybackService::class.java))
                val future = MediaController.Builder(context, token).buildAsync()
                controllerFuture = future
                val controller = future.await()
                mediaController = controller
                controller.addListener(playerListener)
                controller.volume = desiredVolume
                pendingLoad?.let { load ->
                    pendingLoad = null
                    applyLoad(controller, load)
                }
            }.onFailure { err ->
                _events.tryEmit(PlayerEngineEvent.Error("Audio service error: ${err.message}"))
            }
        }
    }

    private fun observeExternalCommands() {
        scope.launch {
            ExternalMediaCommandBus.commands.collect { cmd ->
                when (cmd) {
                    ExternalMediaCommand.NEXT -> _events.tryEmit(PlayerEngineEvent.RemoteNextRequested)
                    ExternalMediaCommand.PREVIOUS -> _events.tryEmit(PlayerEngineEvent.RemotePreviousRequested)
                }
            }
        }
    }

    override fun updateAuthContext(serverUrl: String, accessToken: String?) {
        SonoraStreamAuthHolder.setAuthContext(serverUrl, accessToken)
    }

    override fun loadTrack(
        track: Track,
        startPositionMs: Long,
        autoPlay: Boolean,
        coverArtBytes: ByteArray?,
        resolvedStreamUrl: String?,
        requestHeaders: Map<String, String>,
    ) {
        scope.launch {
            val req = PendingLoad(
                track = track,
                startPositionMs = startPositionMs,
                autoPlay = autoPlay,
                coverArtBytes = coverArtBytes,
                resolvedStreamUrl = resolvedStreamUrl,
                requestHeaders = requestHeaders,
            )
            val controller = mediaController
            if (controller == null) {
                pendingLoad = req
                if (controllerFuture == null) connectToService()
                return@launch
            }
            applyLoad(controller, req)
        }
    }

    private fun applyLoad(controller: MediaController, req: PendingLoad) {
        val uri = resolvePlayableUri(req.track, req.resolvedStreamUrl)
        if (uri == null) {
            _events.tryEmit(PlayerEngineEvent.Error("Audio source unavailable for \"${req.track.title}\""))
            return
        }

        if (req.track.isExternal) {
            SonoraStreamAuthHolder.setExternalStreamHeaders(uri.toString(), req.requestHeaders)
        } else {
            SonoraStreamAuthHolder.setExternalStreamHeaders(null, emptyMap())
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(req.track.title)
            .setArtist(req.track.artist)
            .setAlbumTitle(req.track.album)
            .setAlbumArtist(req.track.albumArtist)
        if (req.coverArtBytes != null && req.coverArtBytes.isNotEmpty()) {
            metadataBuilder.setArtworkData(req.coverArtBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }

        val mediaItem = MediaItem.Builder()
            .setMediaId(req.track.id)
            .setUri(uri)
            .setMediaMetadata(metadataBuilder.build())
            .build()

        controller.volume = desiredVolume
        controller.setMediaItem(mediaItem, req.startPositionMs.coerceAtLeast(0L))
        controller.prepare()
        if (req.autoPlay) {
            controller.play()
            startPositionTicker()
        } else {
            controller.pause()
        }
    }

    internal fun resolvePlayableUri(track: Track, resolvedStreamUrl: String? = null): Uri? {
        if (track.isExternal) {
            val externalUrl = resolvedStreamUrl?.trim()
            return if (!externalUrl.isNullOrBlank() &&
                (externalUrl.startsWith("http://", ignoreCase = true) || externalUrl.startsWith("https://", ignoreCase = true))
            ) {
                Uri.parse(externalUrl)
            } else {
                null
            }
        }
        val local = track.localUri
        if (track.sourceType == AudioSourceType.LOCAL && !local.isNullOrBlank()) {
            return if (local.startsWith("content://") || local.startsWith("file://")) {
                Uri.parse(local)
            } else {
                Uri.fromFile(File(local))
            }
        }
        val stream = resolvedStreamUrl?.takeIf { it.isNotBlank() } ?: track.streamUrl
        if (!stream.isNullOrBlank()) return Uri.parse(stream)
        if (!local.isNullOrBlank()) return Uri.parse(local)
        return null
    }

    override fun play() {
        scope.launch {
            mediaController?.play()
        }
    }

    override fun pause() {
        scope.launch {
            mediaController?.pause()
        }
    }

    override fun seekTo(positionMs: Long) {
        scope.launch {
            mediaController?.seekTo(positionMs.coerceAtLeast(0L))
        }
    }

    override fun setVolume(volume: Float) {
        desiredVolume = volume.coerceIn(0f, 1f)
        scope.launch {
            mediaController?.volume = desiredVolume
        }
    }

    override fun stop() {
        scope.launch {
            stopPositionTicker()
            mediaController?.stop()
        }
    }

    override fun release() {
        scope.launch {
            stopPositionTicker()
            mediaController?.removeListener(playerListener)
            controllerFuture?.let { MediaController.releaseFuture(it) }
            mediaController = null
            controllerFuture = null
        }
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (isActive) {
                val c = mediaController
                if (c != null) {
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    val dur = c.duration.takeIf { it > 0L } ?: 0L
                    _events.tryEmit(PlayerEngineEvent.PositionUpdate(pos, dur))
                }
                delay(450L)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }
}
