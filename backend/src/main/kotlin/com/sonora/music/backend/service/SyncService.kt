package com.sonora.music.backend.service

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.sonora.music.backend.domain.LikedTrackEntity
import com.sonora.music.backend.domain.PlaybackHistoryEntity
import com.sonora.music.backend.domain.PlaybackStateEntity
import com.sonora.music.backend.domain.PlaylistEntity
import com.sonora.music.backend.repository.LikedTrackRepository
import com.sonora.music.backend.repository.PlaybackHistoryRepository
import com.sonora.music.backend.repository.PlaybackStateRepository
import com.sonora.music.backend.repository.PlaylistRepository
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

data class PlaylistDto(
    val id: String,
    val name: String,
    val description: String = "",
    val trackIds: List<String> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

data class LikeDto(
    val trackId: String,
    val likedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

data class HistoryDto(
    val id: String,
    val trackId: String,
    val playedAt: Long,
)

data class PlaybackStateDto(
    val currentTrackId: String? = null,
    val queueTrackIds: List<String> = emptyList(),
    val positionMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: String = "OFF",
    val volume: Float = 0.85f,
    val updatedAt: Long = 0L,
    val deviceId: String = "",
)

data class SyncRequest(
    val deviceId: String = "",
    val lastSyncedAt: Long = 0L,
    val playlists: List<PlaylistDto> = emptyList(),
    val likes: List<LikeDto> = emptyList(),
    val history: List<HistoryDto> = emptyList(),
    val playbackState: PlaybackStateDto? = null,
)

data class SyncResponse(
    val serverTime: Long,
    val tracks: List<TrackDto>,
    val playlists: List<PlaylistDto>,
    val likes: List<LikeDto>,
    val history: List<HistoryDto>,
    val playbackState: PlaybackStateDto?,
)

@Service
class SyncService(
    private val mediaLibraryService: MediaLibraryService,
    private val playlistRepository: PlaylistRepository,
    private val likedTrackRepository: LikedTrackRepository,
    private val playbackHistoryRepository: PlaybackHistoryRepository,
    private val playbackStateRepository: PlaybackStateRepository,
    private val objectMapper: ObjectMapper,
) {
    private val stringListType = object : TypeReference<List<String>>() {}

    fun listActivePlaylists(ownerId: String): List<PlaylistDto> =
        playlistRepository.findAllByOwnerIdAndDeletedAtIsNullOrderByUpdatedAtDesc(ownerId).map { it.toDto() }

    @Transactional
    fun createPlaylist(ownerId: String, name: String, description: String, trackIds: List<String>): PlaylistDto {
        val now = System.currentTimeMillis()
        val entity = playlistRepository.save(
            PlaylistEntity(
                id = UUID.randomUUID().toString(),
                ownerId = ownerId,
                name = name.trim().ifBlank { "Untitled Playlist" },
                description = description.trim(),
                trackIdsJson = objectMapper.writeValueAsString(trackIds),
                createdAt = now,
                updatedAt = now,
                deletedAt = null,
            ),
        )
        return entity.toDto()
    }

    @Transactional
    fun updatePlaylist(ownerId: String, playlistId: String, name: String, description: String, trackIds: List<String>): PlaylistDto {
        val entity = playlistRepository.findByIdAndOwnerId(playlistId, ownerId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Playlist not found")
        entity.name = name.trim().ifBlank { entity.name }
        entity.description = description.trim()
        entity.trackIdsJson = objectMapper.writeValueAsString(trackIds)
        entity.updatedAt = System.currentTimeMillis()
        return playlistRepository.save(entity).toDto()
    }

    @Transactional
    fun softDeletePlaylist(ownerId: String, playlistId: String) {
        val entity = playlistRepository.findByIdAndOwnerId(playlistId, ownerId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Playlist not found")
        val now = System.currentTimeMillis()
        entity.deletedAt = now
        entity.updatedAt = now
        playlistRepository.save(entity)
    }

    @Transactional
    fun sync(ownerId: String, request: SyncRequest): SyncResponse {
        val serverNow = System.currentTimeMillis()

        // 1. Merge Playlists (Last-Write-Wins on updatedAt, preserving tombstones)
        val existingPlaylists = playlistRepository.findAllByOwnerId(ownerId).associateBy { it.id }
        for (incoming in request.playlists) {
            val current = existingPlaylists[incoming.id]
            if (current == null) {
                playlistRepository.save(
                    PlaylistEntity(
                        id = incoming.id,
                        ownerId = ownerId,
                        name = incoming.name,
                        description = incoming.description,
                        trackIdsJson = objectMapper.writeValueAsString(incoming.trackIds),
                        createdAt = if (incoming.createdAt > 0) incoming.createdAt else serverNow,
                        updatedAt = if (incoming.updatedAt > 0) incoming.updatedAt else serverNow,
                        deletedAt = incoming.deletedAt,
                    ),
                )
            } else if (incoming.updatedAt > current.updatedAt) {
                current.name = incoming.name
                current.description = incoming.description
                current.trackIdsJson = objectMapper.writeValueAsString(incoming.trackIds)
                current.updatedAt = incoming.updatedAt
                current.deletedAt = incoming.deletedAt
                playlistRepository.save(current)
            }
        }

        // 2. Merge Liked Songs (Last-Write-Wins on updatedAt + tombstones)
        val existingLikes = likedTrackRepository.findAllByUserId(ownerId).associateBy { it.trackId }
        for (incoming in request.likes) {
            val current = existingLikes[incoming.trackId]
            if (current == null) {
                likedTrackRepository.save(
                    LikedTrackEntity(
                        id = "$ownerId:${incoming.trackId}",
                        userId = ownerId,
                        trackId = incoming.trackId,
                        likedAt = if (incoming.likedAt > 0) incoming.likedAt else serverNow,
                        updatedAt = if (incoming.updatedAt > 0) incoming.updatedAt else serverNow,
                        deletedAt = incoming.deletedAt,
                    ),
                )
            } else if (incoming.updatedAt > current.updatedAt) {
                current.likedAt = incoming.likedAt
                current.updatedAt = incoming.updatedAt
                current.deletedAt = incoming.deletedAt
                likedTrackRepository.save(current)
            }
        }

        // 3. Merge Playback History (idempotent append)
        for (item in request.history) {
            if (!playbackHistoryRepository.existsById(item.id)) {
                playbackHistoryRepository.save(
                    PlaybackHistoryEntity(
                        id = item.id,
                        userId = ownerId,
                        trackId = item.trackId,
                        playedAt = item.playedAt,
                    ),
                )
            }
        }

        // 4. Merge Last Playback State (LWW on updatedAt)
        val currentState = playbackStateRepository.findById(ownerId).orElse(null)
        val incomingState = request.playbackState
        if (incomingState != null && (currentState == null || incomingState.updatedAt > currentState.updatedAt)) {
            val toSave = currentState?.apply {
                currentTrackId = incomingState.currentTrackId
                queueTrackIdsJson = objectMapper.writeValueAsString(incomingState.queueTrackIds)
                positionMs = incomingState.positionMs
                shuffleEnabled = incomingState.shuffleEnabled
                repeatMode = incomingState.repeatMode
                volume = incomingState.volume
                updatedAt = incomingState.updatedAt
                deviceId = incomingState.deviceId.ifBlank { request.deviceId }
            } ?: PlaybackStateEntity(
                userId = ownerId,
                currentTrackId = incomingState.currentTrackId,
                queueTrackIdsJson = objectMapper.writeValueAsString(incomingState.queueTrackIds),
                positionMs = incomingState.positionMs,
                shuffleEnabled = incomingState.shuffleEnabled,
                repeatMode = incomingState.repeatMode,
                volume = incomingState.volume,
                updatedAt = incomingState.updatedAt,
                deviceId = incomingState.deviceId.ifBlank { request.deviceId },
            )
            playbackStateRepository.save(toSave)
        }

        val mergedTracks = mediaLibraryService.listTracks(ownerId, null)
        val mergedPlaylists = playlistRepository.findAllByOwnerId(ownerId).map { it.toDto() }
        val mergedLikes = likedTrackRepository.findAllByUserId(ownerId).map {
            LikeDto(it.trackId, it.likedAt, it.updatedAt, it.deletedAt)
        }
        val mergedHistory = playbackHistoryRepository
            .findAllByUserIdOrderByPlayedAtDesc(ownerId, PageRequest.of(0, 100))
            .map { HistoryDto(it.id, it.trackId, it.playedAt) }
        val mergedState = playbackStateRepository.findById(ownerId).orElse(null)?.toDto()

        return SyncResponse(
            serverTime = serverNow,
            tracks = mergedTracks,
            playlists = mergedPlaylists,
            likes = mergedLikes,
            history = mergedHistory,
            playbackState = mergedState,
        )
    }

    private fun PlaylistEntity.toDto(): PlaylistDto {
        val ids = runCatching { objectMapper.readValue(trackIdsJson, stringListType) }.getOrDefault(emptyList())
        return PlaylistDto(
            id = id,
            name = name,
            description = description,
            trackIds = ids,
            createdAt = createdAt,
            updatedAt = updatedAt,
            deletedAt = deletedAt,
        )
    }

    private fun PlaybackStateEntity.toDto(): PlaybackStateDto {
        val ids = runCatching { objectMapper.readValue(queueTrackIdsJson, stringListType) }.getOrDefault(emptyList())
        return PlaybackStateDto(
            currentTrackId = currentTrackId,
            queueTrackIds = ids,
            positionMs = positionMs,
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            volume = volume,
            updatedAt = updatedAt,
            deviceId = deviceId,
        )
    }
}
