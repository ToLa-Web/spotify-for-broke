package com.sonora.music.core.player

import com.sonora.music.core.catalog.CatalogRepository
import com.sonora.music.core.library.LibraryRepository
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.PersistedPlaybackState
import com.sonora.music.core.model.PlaybackSnapshot
import com.sonora.music.core.model.RepeatMode
import com.sonora.music.core.model.ResolvedStream
import com.sonora.music.core.model.Track
import com.sonora.music.core.platform.currentTimeMillis
import com.sonora.music.core.platform.readLocalFileBytes
import com.sonora.music.core.storage.LocalDatabase
import com.sonora.music.core.storage.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PlaybackCoordinator(
    private val playerController: AudioPlayerController,
    private val database: LocalDatabase,
    private val settingsStore: SettingsStore,
    private val libraryRepository: LibraryRepository,
    private val coverArtLoader: suspend (Track) -> ByteArray? = { track ->
        track.coverArtPath?.let { readLocalFileBytes(it) }
    },
    private val streamUrlResolver: (suspend (Track) -> Result<ResolvedStream>)? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val queueManager = QueueManager()
    private val _snapshot = MutableStateFlow(PlaybackSnapshot())
    val snapshot: StateFlow<PlaybackSnapshot> = _snapshot.asStateFlow()

    private var lastSavedPositionAtMs: Long = 0L
    private var preMuteVolume: Float = 0.85f
    private var currentLoadedTrackId: String? = null
    private var activeLoadJob: Job? = null
    private var loadGeneration: Long = 0L

    init {
        val session = settingsStore.loadSession()
        playerController.updateAuthContext(session.serverUrl, session.accessToken)
        observeEngineEvents()
        observeLibraryUpdates()
        restoreLastPlaybackState()
    }

    fun updateAuthContext(serverUrl: String, accessToken: String?) {
        playerController.updateAuthContext(serverUrl, accessToken)
    }

    private fun observeEngineEvents() {
        scope.launch {
            playerController.events.collect { event ->
                when (event) {
                    is PlayerEngineEvent.PositionUpdate -> {
                        val effectiveDuration = if (event.durationMs > 0L) {
                            event.durationMs
                        } else {
                            _snapshot.value.currentTrack?.durationMs ?: _snapshot.value.durationMs
                        }
                        _snapshot.update {
                            it.copy(
                                positionMs = event.positionMs.coerceAtLeast(0L),
                                durationMs = effectiveDuration,
                            )
                        }
                        val now = currentTimeMillis()
                        if (now - lastSavedPositionAtMs >= 5_000L) {
                            lastSavedPositionAtMs = now
                            persistPlaybackState()
                        }
                    }

                    is PlayerEngineEvent.PlayingChanged -> {
                        _snapshot.update { it.copy(isPlaying = event.isPlaying, error = null) }
                        if (!event.isPlaying) {
                            persistPlaybackState()
                        }
                    }

                    is PlayerEngineEvent.BufferingChanged -> {
                        _snapshot.update { it.copy(isBuffering = event.isBuffering) }
                    }

                    is PlayerEngineEvent.TrackCompleted -> {
                        handleTrackCompleted()
                    }

                    is PlayerEngineEvent.Error -> {
                        _snapshot.update {
                            it.copy(
                                isPlaying = false,
                                isBuffering = false,
                                error = event.message,
                            )
                        }
                    }

                    is PlayerEngineEvent.RemoteNextRequested -> nextTrack()
                    is PlayerEngineEvent.RemotePreviousRequested -> previousTrack()
                    is PlayerEngineEvent.RemoteTogglePlayPauseRequested -> togglePlayPause()
                }
            }
        }
    }

    private fun observeLibraryUpdates() {
        scope.launch {
            libraryRepository.tracks.collect { allTracks ->
                if (allTracks.isEmpty()) return@collect
                val previousCurrentId = queueManager.currentTrack?.id
                val byId = allTracks.associateBy { it.id }
                val byExternalKey = allTracks.mapNotNull { t ->
                    val prov = t.effectiveProviderId
                    val extId = t.externalId
                    if (prov != null && !extId.isNullOrBlank()) (prov to extId) to t else null
                }.toMap()
                queueManager.updateTrackMetadata(byId, byExternalKey)
                val updatedCurrent = queueManager.currentTrack
                if (previousCurrentId != null && updatedCurrent != null && currentLoadedTrackId == previousCurrentId) {
                    currentLoadedTrackId = updatedCurrent.id
                }
                _snapshot.update { current ->
                    current.copy(
                        currentTrack = updatedCurrent,
                        queue = queueManager.queue,
                        currentIndex = queueManager.currentIndex,
                    )
                }
            }
        }
    }

    fun restoreLastPlaybackState() {
        val saved = database.getPlaybackState() ?: return
        val allTracksById = libraryRepository.tracks.value.associateBy { it.id }
        val resolvedQueue = saved.queueTrackIds.mapNotNull { allTracksById[it] }.ifEmpty {
            saved.currentTrackId?.let { listOfNotNull(allTracksById[it]) } ?: emptyList()
        }
        if (resolvedQueue.isEmpty()) return

        queueManager.restore(
            queueTracks = resolvedQueue,
            currentTrackId = saved.currentTrackId,
            shuffle = saved.shuffleEnabled,
            repeat = saved.repeatMode,
        )
        val volume = saved.volume.coerceIn(0f, 1f)
        preMuteVolume = if (volume > 0f) volume else 0.85f
        playerController.setVolume(volume)

        val restoredTrack = queueManager.currentTrack
        _snapshot.value = PlaybackSnapshot(
            currentTrack = restoredTrack,
            queue = queueManager.queue,
            currentIndex = queueManager.currentIndex,
            isPlaying = false,
            isBuffering = false,
            positionMs = saved.positionMs.coerceAtLeast(0L),
            durationMs = restoredTrack?.durationMs ?: 0L,
            shuffleEnabled = queueManager.shuffleEnabled,
            repeatMode = queueManager.repeatMode,
            volume = volume,
            isMuted = volume == 0f,
        )
        if (restoredTrack != null) {
            if (restoredTrack.isExternal) {
                // Defer external CDN URL resolution until the user actually resumes playback
                // so startup stays offline-safe and never holds an expired CDN link.
                currentLoadedTrackId = null
            } else {
                currentLoadedTrackId = restoredTrack.id
                val myGen = ++loadGeneration
                activeLoadJob?.cancel()
                activeLoadJob = scope.launch {
                    val art = runCatching { coverArtLoader(restoredTrack) }.getOrNull()
                    if (myGen != loadGeneration) return@launch
                    playerController.loadTrack(
                        track = restoredTrack,
                        startPositionMs = saved.positionMs.coerceAtLeast(0L),
                        autoPlay = false,
                        coverArtBytes = art,
                    )
                }
            }
        }
    }

    fun applyRemotePlaybackState(remote: PersistedPlaybackState) {
        val currentLocal = database.getPlaybackState()
        if (currentLocal != null && currentLocal.updatedAt >= remote.updatedAt) return
        if (_snapshot.value.isPlaying) return
        database.savePlaybackState(remote)
        restoreLastPlaybackState()
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        queueManager.setQueue(tracks, startIndex)
        val target = queueManager.currentTrack ?: return
        loadAndStartTrack(target, startPositionMs = 0L, autoPlay = true)
    }

    fun playSingleTrack(track: Track) {
        val libraryTracks = libraryRepository.tracks.value
        val idx = libraryTracks.indexOfFirst { it.id == track.id }
        if (idx >= 0) {
            playTracks(libraryTracks, idx)
        } else {
            playTracks(listOf(track), 0)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val track = queueManager.jumpToIndex(index) ?: return
        loadAndStartTrack(track, startPositionMs = 0L, autoPlay = true)
    }

    fun togglePlayPause() {
        val current = _snapshot.value
        val track = current.currentTrack ?: run {
            val first = libraryRepository.tracks.value.firstOrNull() ?: return
            playTracks(libraryRepository.tracks.value, 0)
            return
        }
        if (current.isPlaying) {
            playerController.pause()
            _snapshot.update { it.copy(isPlaying = false) }
            persistPlaybackState()
        } else {
            if (currentLoadedTrackId != track.id) {
                loadAndStartTrack(track, startPositionMs = current.positionMs, autoPlay = true)
            } else {
                playerController.play()
                _snapshot.update { it.copy(isPlaying = true, error = null) }
            }
        }
    }

    fun pause() {
        if (_snapshot.value.isPlaying || _snapshot.value.isBuffering) {
            if (currentLoadedTrackId == null) {
                loadGeneration++
                activeLoadJob?.cancel()
            }
            playerController.pause()
            _snapshot.update { it.copy(isPlaying = false, isBuffering = false) }
            persistPlaybackState()
        }
    }

    fun nextTrack() {
        val next = queueManager.next(fromAutoComplete = false)
        if (next != null) {
            loadAndStartTrack(next, startPositionMs = 0L, autoPlay = true)
        } else {
            playerController.pause()
            _snapshot.update { it.copy(isPlaying = false) }
            persistPlaybackState()
        }
    }

    fun previousTrack() {
        when (val result = queueManager.previous(_snapshot.value.positionMs)) {
            is PreviousResult.None -> Unit
            is PreviousResult.RestartCurrent -> {
                seekTo(0L)
                if (!_snapshot.value.isPlaying) {
                    playerController.play()
                }
            }
            is PreviousResult.TrackChanged -> {
                loadAndStartTrack(result.track, startPositionMs = 0L, autoPlay = true)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _snapshot.value.durationMs.coerceAtLeast(positionMs.coerceAtLeast(0L)))
        _snapshot.update { it.copy(positionMs = clamped) }
        playerController.seekTo(clamped)
        persistPlaybackState()
    }

    fun seekBy(deltaMs: Long) {
        val duration = _snapshot.value.durationMs
        val target = (_snapshot.value.positionMs + deltaMs).coerceIn(0L, duration.coerceAtLeast(0L))
        seekTo(target)
    }

    fun toggleShuffle() {
        val enabled = queueManager.toggleShuffle()
        _snapshot.update {
            it.copy(
                shuffleEnabled = enabled,
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
            )
        }
        persistPlaybackState()
    }

    fun cycleRepeatMode() {
        val mode = queueManager.cycleRepeatMode()
        _snapshot.update { it.copy(repeatMode = mode) }
        persistPlaybackState()
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        if (clamped > 0f) preMuteVolume = clamped
        playerController.setVolume(clamped)
        _snapshot.update { it.copy(volume = clamped, isMuted = clamped == 0f) }
        persistPlaybackState()
    }

    fun adjustVolume(delta: Float) {
        setVolume(_snapshot.value.volume + delta)
    }

    fun toggleMute() {
        val current = _snapshot.value
        if (current.isMuted || current.volume == 0f) {
            setVolume(preMuteVolume.coerceAtLeast(0.25f))
        } else {
            preMuteVolume = current.volume
            playerController.setVolume(0f)
            _snapshot.update { it.copy(volume = 0f, isMuted = true) }
            persistPlaybackState()
        }
    }

    fun playNextInQueue(track: Track) {
        val wasEmpty = queueManager.queue.isEmpty()
        queueManager.playNext(track)
        if (wasEmpty) {
            loadAndStartTrack(track, 0L, autoPlay = true)
        } else {
            syncQueueSnapshot()
        }
    }

    fun addToQueue(track: Track) {
        val wasEmpty = queueManager.queue.isEmpty()
        queueManager.addToQueue(track)
        if (wasEmpty) {
            loadAndStartTrack(track, 0L, autoPlay = true)
        } else {
            syncQueueSnapshot()
        }
    }

    fun removeFromQueue(index: Int) {
        if (queueManager.removeAt(index)) {
            syncQueueSnapshot()
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (queueManager.moveItem(fromIndex, toIndex)) {
            syncQueueSnapshot()
        }
    }

    fun clearUpcomingQueue() {
        queueManager.clearUpcoming()
        syncQueueSnapshot()
    }

    private fun syncQueueSnapshot() {
        _snapshot.update {
            it.copy(
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                currentTrack = queueManager.currentTrack,
            )
        }
        persistPlaybackState()
    }

    private fun handleTrackCompleted() {
        val next = queueManager.next(fromAutoComplete = true)
        if (next != null) {
            loadAndStartTrack(next, startPositionMs = 0L, autoPlay = true)
        } else {
            _snapshot.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
            persistPlaybackState()
        }
    }

    private fun loadAndStartTrack(track: Track, startPositionMs: Long, autoPlay: Boolean) {
        val myGen = ++loadGeneration
        activeLoadJob?.cancel()
        currentLoadedTrackId = if (track.isExternal) null else track.id

        _snapshot.update {
            it.copy(
                currentTrack = track,
                queue = queueManager.queue,
                currentIndex = queueManager.currentIndex,
                positionMs = startPositionMs,
                durationMs = track.durationMs,
                isPlaying = autoPlay,
                isBuffering = true,
                error = null,
            )
        }
        if (autoPlay && (!track.isExternal || database.getTrackById(track.id) != null)) {
            libraryRepository.recordPlay(track.id)
        }
        persistPlaybackState()

        activeLoadJob = scope.launch {
            if (track.isExternal) {
                val resolver = streamUrlResolver
                if (resolver == null) {
                    if (myGen == loadGeneration) {
                        currentLoadedTrackId = null
                        _snapshot.update {
                            it.copy(
                                isPlaying = false,
                                isBuffering = false,
                                error = "Online stream resolver is not configured",
                            )
                        }
                    }
                    return@launch
                }

                val resolved = resolver(track).getOrElse { err ->
                    if (myGen == loadGeneration) {
                        currentLoadedTrackId = null
                        _snapshot.update {
                            it.copy(
                                isPlaying = false,
                                isBuffering = false,
                                error = err.message ?: "Unable to resolve stream URL for \"${track.title}\"",
                            )
                        }
                    }
                    return@launch
                }

                if (myGen != loadGeneration) return@launch

                // Verify stream identity matches the exact track the user selected (never play a mismatched track)
                val expectedProvider = track.effectiveProviderId
                val expectedExternalId = track.externalId?.trim()
                val providerMatches = expectedProvider == null ||
                    resolved.provider.equals(expectedProvider, ignoreCase = true)
                val idMatches = expectedExternalId.isNullOrEmpty() ||
                    resolved.externalId == expectedExternalId ||
                    (expectedProvider == "internet_archive" && !expectedExternalId.contains("::") && resolved.externalId.startsWith("$expectedExternalId::"))

                if (!providerMatches || !idMatches) {
                    currentLoadedTrackId = null
                    _snapshot.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            error = "Stream verification failed for \"${track.title}\" (mismatched track identity)",
                        )
                    }
                    return@launch
                }

                val streamUrl = resolved.streamUrl.trim()
                if (!streamUrl.startsWith("http://", ignoreCase = true) && !streamUrl.startsWith("https://", ignoreCase = true)) {
                    currentLoadedTrackId = null
                    _snapshot.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            error = "Invalid resolved stream URL for \"${track.title}\"",
                        )
                    }
                    return@launch
                }

                val sanitizedHeaders = CatalogRepository.sanitizeExternalStreamHeaders(resolved.requiredHeaders)
                val art = runCatching { coverArtLoader(track) }.getOrNull()
                if (myGen != loadGeneration) return@launch

                // Never pass localUri or persist expiring CDN streamUrl on the track object itself
                val effectiveFormat = if (resolved.format != AudioFormat.UNKNOWN) resolved.format else track.format
                val effectiveDuration = if (track.durationMs > 0L) track.durationMs else resolved.resolvedDurationMs
                val externalPlaybackTrack = track.copy(
                    format = effectiveFormat,
                    durationMs = effectiveDuration,
                    localUri = null,
                    streamUrl = null,
                )
                if (effectiveDuration > 0L && _snapshot.value.durationMs == 0L) {
                    _snapshot.update { it.copy(durationMs = effectiveDuration) }
                }
                currentLoadedTrackId = track.id
                playerController.loadTrack(
                    track = externalPlaybackTrack,
                    startPositionMs = startPositionMs,
                    autoPlay = autoPlay,
                    coverArtBytes = art,
                    resolvedStreamUrl = streamUrl,
                    requestHeaders = sanitizedHeaders,
                )
            } else {
                val art = runCatching { coverArtLoader(track) }.getOrNull()
                if (myGen != loadGeneration) return@launch
                playerController.loadTrack(
                    track = track,
                    startPositionMs = startPositionMs,
                    autoPlay = autoPlay,
                    coverArtBytes = art,
                )
            }
        }
    }

    fun persistPlaybackState() {
        val current = _snapshot.value
        val session = settingsStore.loadSession()
        val state = PersistedPlaybackState(
            currentTrackId = current.currentTrack?.id,
            queueTrackIds = current.queue.map { it.id },
            positionMs = current.positionMs,
            shuffleEnabled = current.shuffleEnabled,
            repeatMode = current.repeatMode,
            volume = current.volume,
            updatedAt = currentTimeMillis(),
            deviceId = session.deviceId,
        )
        runCatching { database.savePlaybackState(state) }
    }

    fun shutdown() {
        loadGeneration++
        activeLoadJob?.cancel()
        persistPlaybackState()
        playerController.release()
    }
}
