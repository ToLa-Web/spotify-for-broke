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
    val sourceType: String = "LOCAL",
    val provider: String? = null,
    val externalId: String? = null,
    val externalArtworkUrl: String? = null,
    val externalPageUrl: String? = null,
    val licenseInfo: String? = null,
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

@Serializable
data class ProviderStatusDto(
    val id: String,
    val displayName: String,
    val enabled: Boolean,
    val requiresCredentials: Boolean = false,
    val supportsTrending: Boolean = false,
    val supportsCollections: Boolean = false,
)

@Serializable
data class LicenseInfoDto(
    val name: String = "",
    val url: String? = null,
    val attribution: String = "",
    val downloadAllowed: Boolean = false,
    val commercialUseAllowed: Boolean? = null,
)

@Serializable
data class ExternalTrackDto(
    val provider: String,
    val externalId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String = "",
    val albumId: String? = null,
    val genre: String = "",
    val trackNumber: Int = 0,
    val year: Int = 0,
    val durationMs: Long = 0L,
    val format: String = "MP3",
    val bitrateKbps: Int = 0,
    val artworkUrl: String? = null,
    val pageUrl: String? = null,
    val directStreamUrl: String? = null,
    val requiresStreamResolution: Boolean = true,
    val isStreamable: Boolean = true,
    val isCollection: Boolean = false,
    val recordingVersion: String = "UNKNOWN",
    val vocalType: String = "UNKNOWN",
    val matchTier: String = "SIMILAR",
    val relevanceScore: Double = 0.0,
    val matchReason: String? = null,
    val license: LicenseInfoDto = LicenseInfoDto(),
)

@Serializable
data class ExternalCollectionDto(
    val provider: String,
    val externalId: String,
    val title: String,
    val artist: String,
    val description: String = "",
    val year: Int = 0,
    val artworkUrl: String? = null,
    val pageUrl: String? = null,
    val license: LicenseInfoDto = LicenseInfoDto(),
    val tracks: List<ExternalTrackDto> = emptyList(),
)

@Serializable
data class ProviderErrorDto(
    val provider: String,
    val code: String,
    val message: String,
    val retryAfterSeconds: Long? = null,
)

@Serializable
data class CatalogSearchResponseDto(
    val query: String,
    val limit: Int,
    val offset: Int,
    val providersQueried: List<String> = emptyList(),
    val tracks: List<ExternalTrackDto> = emptyList(),
    val errors: List<ProviderErrorDto> = emptyList(),
    val exactMatchFound: Boolean = false,
)

@Serializable
data class CatalogTrendingResponseDto(
    val genre: String? = null,
    val limit: Int,
    val offset: Int,
    val providersQueried: List<String> = emptyList(),
    val tracks: List<ExternalTrackDto> = emptyList(),
    val errors: List<ProviderErrorDto> = emptyList(),
)

@Serializable
data class CatalogCollectionsResponseDto(
    val query: String,
    val limit: Int,
    val offset: Int,
    val providersQueried: List<String> = emptyList(),
    val collections: List<ExternalCollectionDto> = emptyList(),
    val errors: List<ProviderErrorDto> = emptyList(),
)

@Serializable
data class ResolvedStreamDto(
    val provider: String,
    val externalId: String,
    val streamUrl: String,
    val format: String = "MP3",
    val mimeType: String = "audio/mpeg",
    val bitrateKbps: Int = 0,
    val directCdn: Boolean = true,
    val expiresAtEpochMs: Long? = null,
    val requiredHeaders: Map<String, String> = emptyMap(),
    val resolvedTitle: String? = null,
    val resolvedArtist: String? = null,
    val resolvedDurationMs: Long = 0L,
    val contentVerified: Boolean = false,
)

@Serializable
data class SaveExternalTrackRequestDto(
    val provider: String,
    val externalId: String,
)
