package com.sonora.music.backend.provider

sealed class ProviderException(
    val provider: MusicProvider,
    val errorCode: String,
    override val message: String,
    val retryAfterSeconds: Long? = null,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

class ProviderNotConfiguredException(
    provider: MusicProvider,
    message: String = "${provider.displayName} credentials are not configured",
) : ProviderException(provider, "NOT_CONFIGURED", message)

class ProviderNotFoundException(
    provider: MusicProvider,
    message: String,
) : ProviderException(provider, "NOT_FOUND", message)

class ProviderRateLimitException(
    provider: MusicProvider,
    retryAfterSeconds: Long? = null,
    message: String = "${provider.displayName} rate limit reached",
) : ProviderException(provider, "RATE_LIMITED", message, retryAfterSeconds)

class ProviderUnavailableException(
    provider: MusicProvider,
    message: String,
    cause: Throwable? = null,
) : ProviderException(provider, "UNAVAILABLE", message, cause = cause)

interface MusicProviderClient {
    val provider: MusicProvider
    val requiresCredentials: Boolean
    val supportsTrending: Boolean get() = true
    val supportsCollections: Boolean get() = false

    fun isEnabled(): Boolean

    fun searchTracks(query: String, limit: Int = 20, offset: Int = 0): List<ExternalTrackDto>

    fun getTrendingTracks(genre: String? = null, limit: Int = 20, offset: Int = 0): List<ExternalTrackDto>

    fun getTrackDetails(externalId: String): ExternalTrackDto?

    fun resolveStreamUrl(externalId: String): ResolvedStreamDto

    fun searchCollections(query: String, limit: Int = 20, offset: Int = 0): List<ExternalCollectionDto> = emptyList()

    fun getCollectionItems(externalId: String): ExternalCollectionDto? = null
}
