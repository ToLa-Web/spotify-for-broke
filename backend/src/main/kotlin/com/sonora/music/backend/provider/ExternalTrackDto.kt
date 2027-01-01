package com.sonora.music.backend.provider

data class LicenseInfoDto(
    val name: String = "",
    val url: String? = null,
    val attribution: String = "",
    val downloadAllowed: Boolean = false,
    val commercialUseAllowed: Boolean? = null,
)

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
    val recordingVersion: String = RecordingVersion.UNKNOWN.name,
    val vocalType: String = VocalType.UNKNOWN.name,
    val matchTier: String = SearchMatchTier.SIMILAR.name,
    val relevanceScore: Double = 0.0,
    val matchReason: String? = null,
    val license: LicenseInfoDto = LicenseInfoDto(),
)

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

data class ProviderErrorDto(
    val provider: String,
    val code: String,
    val message: String,
    val retryAfterSeconds: Long? = null,
)

data class ProviderStatusDto(
    val id: String,
    val displayName: String,
    val enabled: Boolean,
    val requiresCredentials: Boolean,
    val supportsTrending: Boolean,
    val supportsCollections: Boolean,
)

data class CatalogSearchResponseDto(
    val query: String,
    val limit: Int,
    val offset: Int,
    val providersQueried: List<String>,
    val tracks: List<ExternalTrackDto>,
    val errors: List<ProviderErrorDto> = emptyList(),
    val exactMatchFound: Boolean = false,
)

data class CatalogTrendingResponseDto(
    val genre: String?,
    val limit: Int,
    val offset: Int,
    val providersQueried: List<String>,
    val tracks: List<ExternalTrackDto>,
    val errors: List<ProviderErrorDto> = emptyList(),
)

data class CatalogCollectionsResponseDto(
    val query: String,
    val limit: Int,
    val offset: Int,
    val providersQueried: List<String>,
    val collections: List<ExternalCollectionDto>,
    val errors: List<ProviderErrorDto> = emptyList(),
)
