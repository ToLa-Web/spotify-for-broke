package com.sonora.music.android.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.sonora.music.android.MainActivity
import com.sonora.music.core.catalog.CatalogRepository
import com.sonora.music.core.network.BackendOriginMatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe holder for the configured Sonora backend origin, active Bearer token,
 * and optional non-secret provider headers for the active external stream.
 * Authorization headers are strictly scoped to requests targeting our own Sonora backend.
 */
object SonoraStreamAuthHolder {
    private data class AuthContext(
        val serverUrl: String = "",
        val accessToken: String? = null,
    )

    private data class ExternalStreamHeaderContext(
        val streamUrl: String = "",
        val headers: Map<String, String> = emptyMap(),
    )

    private val contextRef = AtomicReference(AuthContext())
    private val externalHeadersRef = AtomicReference(ExternalStreamHeaderContext())

    fun setAuthContext(serverUrl: String, accessToken: String?) {
        contextRef.set(
            AuthContext(
                serverUrl = serverUrl.trim(),
                accessToken = accessToken?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
    }

    fun setExternalStreamHeaders(streamUrl: String?, headers: Map<String, String>) {
        val cleanUrl = streamUrl?.trim().orEmpty()
        val sanitized = if (cleanUrl.isEmpty()) emptyMap() else CatalogRepository.sanitizeExternalStreamHeaders(headers)
        externalHeadersRef.set(ExternalStreamHeaderContext(streamUrl = cleanUrl, headers = sanitized))
    }

    fun authorizationHeaderFor(targetUrl: String?): String? {
        val ctx = contextRef.get()
        val token = BackendOriginMatcher.resolveBackendAuthToken(
            targetUrl = targetUrl,
            backendServerUrl = ctx.serverUrl,
            accessToken = ctx.accessToken,
        ) ?: return null
        return "Bearer $token"
    }

    fun requestHeadersFor(targetUrl: String?): Map<String, String> {
        val authHeader = authorizationHeaderFor(targetUrl)
        if (authHeader != null) {
            return mapOf("Authorization" to authHeader)
        }
        val ext = externalHeadersRef.get()
        if (ext.headers.isEmpty() || ext.streamUrl.isEmpty()) {
            return emptyMap()
        }
        return if (BackendOriginMatcher.isSameBackendOrigin(targetUrl, ext.streamUrl)) {
            ext.headers
        } else {
            emptyMap()
        }
    }
}

/**
 * Media3 DataSource wrapper that attaches the Sonora JWT Authorization header ONLY when
 * the request URI matches our configured Sonora backend origin. External CDN/provider URLs
 * never receive the Sonora Bearer token, while still supporting optional sanitized
 * provider-specific request headers scoped to the resolved external stream origin.
 */
@UnstableApi
internal class BackendScopedAuthHttpDataSource(
    private val delegate: HttpDataSource,
    private val headersResolver: (String?) -> Map<String, String> = { SonoraStreamAuthHolder.requestHeadersFor(it) },
) : DataSource {

    override fun addTransferListener(transferListener: TransferListener) {
        delegate.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        delegate.clearAllRequestProperties()
        val headers = headersResolver(dataSpec.uri.toString())
        for ((name, value) in headers) {
            delegate.setRequestProperty(name, value)
        }
        return delegate.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate.read(buffer, offset, length)

    override fun getUri(): Uri? = delegate.uri

    override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

    override fun close() {
        delegate.close()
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
            BackendScopedAuthHttpDataSource(httpFactory.createDataSource())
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
