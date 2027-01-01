package com.sonora.music.core.sync

import com.sonora.music.core.catalog.CatalogRepository
import com.sonora.music.core.library.LibraryRepository
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.LikedTrackRecord
import com.sonora.music.core.model.PersistedPlaybackState
import com.sonora.music.core.model.PlaybackHistoryItem
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.RepeatMode
import com.sonora.music.core.model.SyncHistoryDto
import com.sonora.music.core.model.SyncLikeDto
import com.sonora.music.core.model.SyncPlaybackStateDto
import com.sonora.music.core.model.SyncPlaylistDto
import com.sonora.music.core.model.SyncRequestDto
import com.sonora.music.core.model.SyncStatus
import com.sonora.music.core.model.SyncSummary
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
import com.sonora.music.core.network.SonoraApiClient
import com.sonora.music.core.platform.currentTimeMillis
import com.sonora.music.core.player.PlaybackCoordinator
import com.sonora.music.core.storage.LocalDatabase
import com.sonora.music.core.storage.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SyncEngine(
    private val apiClient: SonoraApiClient,
    private val database: LocalDatabase,
    private val settingsStore: SettingsStore,
    private val libraryRepository: LibraryRepository,
    private val playbackCoordinator: PlaybackCoordinator,
) {
    private val _session = MutableStateFlow(settingsStore.loadSession())
    val session: StateFlow<UserSession> = _session.asStateFlow()

    private val _syncSummary = MutableStateFlow(
        SyncSummary(
            status = SyncStatus.IDLE,
            lastSyncedAt = _session.value.lastSyncedAt,
        ),
    )
    val syncSummary: StateFlow<SyncSummary> = _syncSummary.asStateFlow()

    fun updateServerUrl(url: String) {
        val updated = _session.value.copy(serverUrl = url.trim().trimEnd('/'))
        settingsStore.saveSession(updated)
        _session.value = updated
        playbackCoordinator.updateAuthContext(updated.serverUrl, updated.accessToken)
    }

    fun setAutoSync(enabled: Boolean) {
        val updated = _session.value.copy(autoSyncEnabled = enabled)
        settingsStore.saveSession(updated)
        _session.value = updated
    }

    suspend fun register(serverUrl: String, username: String, email: String, password: String): Result<UserSession> {
        updateServerUrl(serverUrl)
        return apiClient.register(serverUrl, username, email, password).map { auth ->
            val updated = _session.value.copy(
                serverUrl = serverUrl.trim().trimEnd('/'),
                accessToken = auth.accessToken,
                userId = auth.user.id,
                username = auth.user.username,
                email = auth.user.email,
            )
            settingsStore.saveSession(updated)
            _session.value = updated
            playbackCoordinator.updateAuthContext(updated.serverUrl, updated.accessToken)
            updated
        }
    }

    suspend fun login(serverUrl: String, usernameOrEmail: String, password: String): Result<UserSession> {
        updateServerUrl(serverUrl)
        return apiClient.login(serverUrl, usernameOrEmail, password).map { auth ->
            val updated = _session.value.copy(
                serverUrl = serverUrl.trim().trimEnd('/'),
                accessToken = auth.accessToken,
                userId = auth.user.id,
                username = auth.user.username,
                email = auth.user.email,
            )
            settingsStore.saveSession(updated)
            _session.value = updated
            playbackCoordinator.updateAuthContext(updated.serverUrl, updated.accessToken)
            updated
        }
    }

    fun logout() {
        settingsStore.clearAuthTokens()
        val updated = settingsStore.loadSession()
        _session.value = updated
        playbackCoordinator.updateAuthContext(updated.serverUrl, null)
        _syncSummary.value = SyncSummary(status = SyncStatus.IDLE, message = "Signed out")
    }

    suspend fun scanServerLibrary(): Result<String> {
        val current = _session.value
        val token = current.accessToken ?: return Result.failure(IllegalStateException("Not signed in"))
        return apiClient.scanServerLibrary(current.serverUrl, token).map { scan ->
            syncNow()
            "Scanned ${scan.scannedFiles} files (${scan.addedTracks} added, ${scan.updatedTracks} updated)"
        }
    }

    suspend fun uploadLocalTrack(fileName: String, fileBytes: ByteArray): Result<String> {
        val current = _session.value
        val token = current.accessToken ?: return Result.failure(IllegalStateException("Not signed in"))
        return apiClient.uploadTrack(current.serverUrl, token, fileName, fileBytes).map { uploaded ->
            syncNow()
            "Uploaded \"${uploaded.title}\" to server"
        }
    }

    suspend fun syncNow(): Result<SyncSummary> {
        val current = _session.value
        val token = current.accessToken
        if (token.isNullOrBlank()) {
            val summary = SyncSummary(
                status = SyncStatus.ERROR,
                lastSyncedAt = current.lastSyncedAt,
                message = "Sign in to your Sonora server to synchronize",
            )
            _syncSummary.value = summary
            return Result.failure(IllegalStateException(summary.message))
        }

        _syncSummary.value = _syncSummary.value.copy(status = SyncStatus.SYNCING, message = "Synchronizing library...")
        playbackCoordinator.persistPlaybackState()

        val localTracks = database.getAllTracks()
        val localToRemoteId = localTracks.associate { it.id to (it.remoteId ?: it.id) }

        val localPlaylists = database.getAllPlaylistsIncludingDeleted().map { playlist ->
            SyncPlaylistDto(
                id = playlist.id,
                name = playlist.name,
                description = playlist.description,
                trackIds = playlist.trackIds.map { localToRemoteId[it] ?: it },
                createdAt = playlist.createdAt,
                updatedAt = playlist.updatedAt,
                deletedAt = playlist.deletedAt,
            )
        }

        val localLikes = database.getAllLikedRecordsIncludingDeleted().map { like ->
            SyncLikeDto(
                trackId = localToRemoteId[like.trackId] ?: like.trackId,
                likedAt = like.likedAt,
                updatedAt = like.updatedAt,
                deletedAt = like.deletedAt,
            )
        }

        val localHistory = database.getHistorySince(current.lastSyncedAt).map { item ->
            SyncHistoryDto(
                id = item.id,
                trackId = localToRemoteId[item.trackId] ?: item.trackId,
                playedAt = item.playedAt,
            )
        }

        val localState = database.getPlaybackState()?.let { state ->
            SyncPlaybackStateDto(
                currentTrackId = state.currentTrackId?.let { localToRemoteId[it] ?: it },
                queueTrackIds = state.queueTrackIds.map { localToRemoteId[it] ?: it },
                positionMs = state.positionMs,
                shuffleEnabled = state.shuffleEnabled,
                repeatMode = state.repeatMode.name,
                volume = state.volume,
                updatedAt = state.updatedAt,
                deviceId = state.deviceId.ifBlank { current.deviceId },
            )
        }

        val request = SyncRequestDto(
            deviceId = current.deviceId,
            lastSyncedAt = current.lastSyncedAt,
            playlists = localPlaylists,
            likes = localLikes,
            history = localHistory,
            playbackState = localState,
        )

        return apiClient.sync(current.serverUrl, token, request).fold(
            onSuccess = { response ->
                val remoteIdToLocalId = mutableMapOf<String, String>()
                val existingByRemote = localTracks.mapNotNull { t -> t.remoteId?.let { it to t } }.toMap()
                val existingByHash = localTracks.mapNotNull { t -> t.contentHash?.let { it to t } }.toMap()
                val existingById = localTracks.associateBy { it.id }
                val existingByProviderExternal = localTracks.mapNotNull { t ->
                    val prov = t.effectiveProviderId
                    val extId = t.externalId
                    if (prov != null && !extId.isNullOrBlank()) (prov to extId) to t else null
                }.toMap()

                val mergedRemoteTracks = response.tracks.map { dto ->
                    val isExternalDto = dto.sourceType.equals("EXTERNAL", ignoreCase = true) ||
                        (!dto.provider.isNullOrBlank() && !dto.externalId.isNullOrBlank())

                    if (isExternalDto) {
                        val normalizedProvider = dto.provider?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                        val cleanExternalId = dto.externalId?.trim()?.takeIf { it.isNotEmpty() }
                        val existing = existingById[dto.id]
                            ?: existingByRemote[dto.id]
                            ?: if (normalizedProvider != null && cleanExternalId != null) {
                                existingByProviderExternal[normalizedProvider to cleanExternalId]
                            } else {
                                null
                            }

                        if (existing != null && existing.id != dto.id) {
                            database.deleteTrack(existing.id)
                        }
                        remoteIdToLocalId[dto.id] = dto.id
                        with(CatalogRepository) {
                            dto.toCanonicalExternalTrack(existing)
                        }
                    } else {
                        val existing = existingByRemote[dto.id]
                            ?: existingById[dto.id]
                            ?: dto.contentHash?.let { existingByHash[it] }

                        val streamUrl = apiClient.buildStreamUrl(current.serverUrl, dto.id)
                        val coverUrl = if (dto.hasCoverArt) apiClient.buildCoverUrl(current.serverUrl, dto.id) else null
                        val resolvedId = existing?.id ?: dto.id
                        remoteIdToLocalId[dto.id] = resolvedId

                        Track(
                            id = resolvedId,
                            remoteId = dto.id,
                            title = dto.title,
                            artist = dto.artist,
                            album = dto.album,
                            albumArtist = dto.albumArtist.ifBlank { dto.artist },
                            genre = dto.genre,
                            trackNumber = dto.trackNumber,
                            year = dto.year,
                            durationMs = dto.durationMs,
                            format = AudioFormat.fromExtension(dto.format),
                            bitrateKbps = dto.bitrateKbps,
                            sampleRateHz = dto.sampleRateHz,
                            sourceType = if (existing?.localUri != null) AudioSourceType.LOCAL else AudioSourceType.PERSONAL_SERVER,
                            localUri = existing?.localUri,
                            streamUrl = streamUrl,
                            coverArtPath = existing?.coverArtPath ?: coverUrl,
                            contentHash = dto.contentHash ?: existing?.contentHash,
                            fileSizeBytes = if (dto.fileSizeBytes > 0) dto.fileSizeBytes else existing?.fileSizeBytes ?: 0L,
                            addedAt = if (dto.addedAt > 0) dto.addedAt else existing?.addedAt ?: currentTimeMillis(),
                        )
                    }
                }
                database.upsertTracks(mergedRemoteTracks)

                // Merge playlists (LWW on updatedAt)
                val localPlaylistMap = database.getAllPlaylistsIncludingDeleted().associateBy { it.id }
                for (dto in response.playlists) {
                    val local = localPlaylistMap[dto.id]
                    if (local == null || dto.updatedAt >= local.updatedAt) {
                        database.upsertPlaylist(
                            Playlist(
                                id = dto.id,
                                name = dto.name,
                                description = dto.description,
                                trackIds = dto.trackIds.map { remoteIdToLocalId[it] ?: it },
                                createdAt = dto.createdAt,
                                updatedAt = dto.updatedAt,
                                deletedAt = dto.deletedAt,
                            ),
                        )
                    }
                }

                // Merge liked tracks (LWW on updatedAt + tombstones)
                val localLikeMap = database.getAllLikedRecordsIncludingDeleted().associateBy { it.trackId }
                for (dto in response.likes) {
                    val resolvedTrackId = remoteIdToLocalId[dto.trackId] ?: dto.trackId
                    val local = localLikeMap[resolvedTrackId]
                    if (local == null || dto.updatedAt >= local.updatedAt) {
                        database.upsertLikedRecord(
                            LikedTrackRecord(
                                trackId = resolvedTrackId,
                                likedAt = dto.likedAt,
                                updatedAt = dto.updatedAt,
                                deletedAt = dto.deletedAt,
                            ),
                        )
                    }
                }

                // Merge playback history
                for (item in response.history) {
                    val resolvedTrackId = remoteIdToLocalId[item.trackId] ?: item.trackId
                    database.addHistoryEntry(
                        PlaybackHistoryItem(
                            id = item.id,
                            trackId = resolvedTrackId,
                            playedAt = item.playedAt,
                        ),
                    )
                }

                libraryRepository.refreshFromDatabase()

                // Apply remote playback state if newer and another device
                response.playbackState?.let { remoteState ->
                    val mapped = PersistedPlaybackState(
                        currentTrackId = remoteState.currentTrackId?.let { remoteIdToLocalId[it] ?: it },
                        queueTrackIds = remoteState.queueTrackIds.map { remoteIdToLocalId[it] ?: it },
                        positionMs = remoteState.positionMs,
                        shuffleEnabled = remoteState.shuffleEnabled,
                        repeatMode = runCatching { RepeatMode.valueOf(remoteState.repeatMode) }.getOrDefault(RepeatMode.OFF),
                        volume = remoteState.volume,
                        updatedAt = remoteState.updatedAt,
                        deviceId = remoteState.deviceId,
                    )
                    playbackCoordinator.applyRemotePlaybackState(mapped)
                }

                val updatedSession = current.copy(lastSyncedAt = response.serverTime)
                settingsStore.saveSession(updatedSession)
                _session.value = updatedSession

                val summary = SyncSummary(
                    status = SyncStatus.SUCCESS,
                    lastSyncedAt = response.serverTime,
                    message = "Synced ${response.tracks.size} tracks, ${response.playlists.count { it.deletedAt == null }} playlists, ${response.likes.count { it.deletedAt == null }} likes",
                    syncedTracks = response.tracks.size,
                    syncedPlaylists = response.playlists.count { it.deletedAt == null },
                    syncedLikes = response.likes.count { it.deletedAt == null },
                )
                _syncSummary.value = summary
                Result.success(summary)
            },
            onFailure = { error ->
                val summary = SyncSummary(
                    status = SyncStatus.ERROR,
                    lastSyncedAt = current.lastSyncedAt,
                    message = error.message ?: "Sync failed",
                )
                _syncSummary.value = summary
                Result.failure(error)
            },
        )
    }
}
