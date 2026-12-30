package com.sonora.music.core.model

import kotlinx.serialization.Serializable

@Serializable
data class RegisterRequest(
    val username: String,
    val email: String,
    val password: String,
)

@Serializable
data class LoginRequest(
    val usernameOrEmail: String,
    val password: String,
)

@Serializable
data class UserProfileDto(
    val id: String,
    val username: String,
    val email: String,
)

@Serializable
data class AuthResponse(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val user: UserProfileDto,
)

@Serializable
data class RemoteTrackDto(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String = "",
    val genre: String = "",
    val trackNumber: Int = 0,
    val year: Int = 0,
    val durationMs: Long = 0L,
    val format: String = "MP3",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 44100,
    val fileSizeBytes: Long = 0L,
    val contentHash: String? = null,
    val hasCoverArt: Boolean = false,
    val addedAt: Long = 0L,
)

@Serializable
data class SyncPlaylistDto(
    val id: String,
    val name: String,
    val description: String = "",
    val trackIds: List<String> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

@Serializable
data class SyncLikeDto(
    val trackId: String,
    val likedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
)

@Serializable
data class SyncHistoryDto(
    val id: String,
    val trackId: String,
    val playedAt: Long,
)

@Serializable
data class SyncPlaybackStateDto(
    val currentTrackId: String? = null,
    val queueTrackIds: List<String> = emptyList(),
    val positionMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: String = "OFF",
    val volume: Float = 0.85f,
    val updatedAt: Long = 0L,
    val deviceId: String = "",
)

@Serializable
data class SyncRequestDto(
    val deviceId: String,
    val lastSyncedAt: Long = 0L,
    val playlists: List<SyncPlaylistDto> = emptyList(),
    val likes: List<SyncLikeDto> = emptyList(),
    val history: List<SyncHistoryDto> = emptyList(),
    val playbackState: SyncPlaybackStateDto? = null,
)

@Serializable
data class SyncResponseDto(
    val serverTime: Long,
    val tracks: List<RemoteTrackDto> = emptyList(),
    val playlists: List<SyncPlaylistDto> = emptyList(),
    val likes: List<SyncLikeDto> = emptyList(),
    val history: List<SyncHistoryDto> = emptyList(),
    val playbackState: SyncPlaybackStateDto? = null,
)

@Serializable
data class ScanResponseDto(
    val scannedFiles: Int,
    val addedTracks: Int,
    val updatedTracks: Int,
    val mediaDirectory: String,
)

@Serializable
data class ApiErrorDto(
    val error: String = "Request failed",
    val message: String = "",
)
