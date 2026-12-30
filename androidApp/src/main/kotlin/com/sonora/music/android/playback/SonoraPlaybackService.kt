package com.sonora.music.android.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.sonora.music.android.MainActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicReference

/**
 * Shared thread-safe store for the active Bearer token injected into Media3 HTTP streaming requests.
 */
object SonoraStreamAuthHolder {
    private val accessToken = AtomicReference<String?>(null)

    fun setAccessToken(token: String?) {
        accessToken.set(token?.takeIf { it.isNotBlank() })
    }

    fun getAuthHeaders(): Map<String, String> {
        val token = accessToken.get() ?: return emptyMap()
        return mapOf("Authorization" to "Bearer $token")
    }
}

enum class ExternalMediaCommand {
    NEXT,
    PREVIOUS,
}

/**
 * Bridges Bluetooth headset AVRCP buttons, lock-screen controls, and notification skip actions
 * back to the shared PlaybackCoordinator so queue/shuffle/repeat stay authoritative.
 */
object ExternalMediaCommandBus {
    private val _commands = MutableSharedFlow<ExternalMediaCommand>(extraBufferCapacity = 16)
    val commands: SharedFlow<ExternalMediaCommand> = _commands.asSharedFlow()

    fun emit(command: ExternalMediaCommand) {
        _commands.tryEmit(command)
    }
}

class SonoraPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)

        val authHttpFactory = DataSource.Factory {
            httpFactory.setDefaultRequestProperties(SonoraStreamAuthHolder.getAuthHeaders())
            httpFactory.createDataSource()
        }

        val dataSourceFactory = DefaultDataSource.Factory(this, authHttpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exoPlayer = player

        val sessionPlayer = object : ForwardingPlayer(player) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands()
                    .buildUpon()
                    .add(COMMAND_SEEK_TO_NEXT)
                    .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(COMMAND_SEEK_TO_PREVIOUS)
                    .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
            }

            override fun isCommandAvailable(command: Int): Boolean {
                return when (command) {
                    COMMAND_SEEK_TO_NEXT,
                    COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    COMMAND_SEEK_TO_PREVIOUS,
                    COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    -> true
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun hasNextMediaItem(): Boolean = true
            override fun hasPreviousMediaItem(): Boolean = true

            override fun seekToNext() {
                ExternalMediaCommandBus.emit(ExternalMediaCommand.NEXT)
            }

            override fun seekToNextMediaItem() {
                ExternalMediaCommandBus.emit(ExternalMediaCommand.NEXT)
            }

            override fun seekToPrevious() {
                ExternalMediaCommandBus.emit(ExternalMediaCommand.PREVIOUS)
            }

            override fun seekToPreviousMediaItem() {
                ExternalMediaCommandBus.emit(ExternalMediaCommand.PREVIOUS)
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = exoPlayer
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        exoPlayer = null
        super.onDestroy()
    }
}
