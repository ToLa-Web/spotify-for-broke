package com.sonora.music.core.network

import com.sonora.music.core.model.ApiErrorDto
import com.sonora.music.core.model.CatalogCollectionsResponseDto
import com.sonora.music.core.model.CatalogSearchResponseDto
import com.sonora.music.core.model.CatalogTrendingResponseDto
import com.sonora.music.core.model.ExternalCollectionDto
import com.sonora.music.core.model.ExternalTrackDto
import com.sonora.music.core.model.ProviderStatusDto
import com.sonora.music.core.model.RemoteTrackDto
import com.sonora.music.core.model.ResolvedStreamDto
import com.sonora.music.core.model.SaveExternalTrackRequestDto
import com.sonora.music.core.platform.createPlatformHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json

class CatalogApiException(
    val statusCode: Int,
    val errorCode: String,
    override val message: String,
    val retryAfterSeconds: Long? = null,
) : IllegalStateException(message)

class CatalogApiClient(
    private val httpClient: HttpClient = createPlatformHttpClient(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun buildEndpointUrl(serverUrl: String, vararg segments: String): String {
        val base = serverUrl.trim().trimEnd('/')
        return URLBuilder(base).apply {
            appendPathSegments(segments.toList())
        }.buildString()
    }

    suspend fun getProviders(
        serverUrl: String,
        token: String,
    ): Result<List<ProviderStatusDto>> = runCatching {
        val response = httpClient.get(buildEndpointUrl(serverUrl, "api", "catalog", "providers")) {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        parseOrThrow(response)
    }

    suspend fun searchTracks(
        serverUrl: String,
        token: String,
        query: String,
        providers: List<String>? = null,
        limit: Int = 20,
        offset: Int = 0,
    ): Result<CatalogSearchResponseDto> = runCatching {
        val response = httpClient.get(buildEndpointUrl(serverUrl, "api", "catalog", "search")) {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("q", query.trim())
            providersCsv(providers)?.let { parameter("providers", it) }
            parameter("limit", limit.coerceIn(1, 50))
            parameter("offset", offset.coerceAtLeast(0))
        }
        parseOrThrow(response)
    }

    suspend fun getTrendingTracks(
        serverUrl: String,
        token: String,
        providers: List<String>? = null,
        genre: String? = null,
        limit: Int = 20,
        offset: Int = 0,
    ): Result<CatalogTrendingResponseDto> = runCatching {
        val response = httpClient.get(buildEndpointUrl(serverUrl, "api", "catalog", "trending")) {
            header(HttpHeaders.Authorization, "Bearer $token")
            providersCsv(providers)?.let { parameter("provider", it) }
            genre?.trim()?.takeIf { it.isNotEmpty() }?.let { parameter("genre", it) }
            parameter("limit", limit.coerceIn(1, 50))
            parameter("offset", offset.coerceAtLeast(0))
        }
        parseOrThrow(response)
    }

    suspend fun searchCollections(
        serverUrl: String,
        token: String,
        query: String,
        providers: List<String>? = null,
        limit: Int = 20,
        offset: Int = 0,
    ): Result<CatalogCollectionsResponseDto> = runCatching {
        val response = httpClient.get(buildEndpointUrl(serverUrl, "api", "catalog", "collections", "search")) {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("q", query.trim())
            providersCsv(providers)?.let { parameter("providers", it) }
            parameter("limit", limit.coerceIn(1, 50))
            parameter("offset", offset.coerceAtLeast(0))
        }
        parseOrThrow(response)
    }

    suspend fun getCollectionItems(
        serverUrl: String,
        token: String,
        provider: String,
        externalId: String,
    ): Result<ExternalCollectionDto> = runCatching {
        val cleanProvider = provider.trim().lowercase()
        val cleanId = externalId.trim()
        require(cleanProvider.isNotEmpty()) { "provider must not be blank" }
        require(cleanId.isNotEmpty()) { "externalId must not be blank" }

        val response = httpClient.get(
            buildEndpointUrl(serverUrl, "api", "catalog", cleanProvider, "items", cleanId),
        ) {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        parseOrThrow(response)
    }

    suspend fun getTrackDetails(
        serverUrl: String,
        token: String,
        provider: String,
        externalId: String,
    ): Result<ExternalTrackDto> = runCatching {
        val cleanProvider = provider.trim().lowercase()
        val cleanId = externalId.trim()
        require(cleanProvider.isNotEmpty()) { "provider must not be blank" }
        require(cleanId.isNotEmpty()) { "externalId must not be blank" }

        val response = httpClient.get(
            buildEndpointUrl(serverUrl, "api", "catalog", cleanProvider, "tracks", cleanId),
        ) {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        parseOrThrow(response)
    }

    suspend fun resolveStreamUrl(
        serverUrl: String,
        token: String,
        provider: String,
        externalId: String,
    ): Result<ResolvedStreamDto> = runCatching {
        val cleanProvider = provider.trim().lowercase()
        val cleanId = externalId.trim()
        require(cleanProvider.isNotEmpty()) { "provider must not be blank" }
        require(cleanId.isNotEmpty()) { "externalId must not be blank" }

        val response = httpClient.get(
            buildEndpointUrl(serverUrl, "api", "catalog", cleanProvider, "tracks", cleanId, "stream-url"),
        ) {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        parseOrThrow(response)
    }

    suspend fun saveExternalTrack(
        serverUrl: String,
        token: String,
        provider: String,
        externalId: String,
    ): Result<RemoteTrackDto> = runCatching {
        val cleanProvider = provider.trim().lowercase()
        val cleanId = externalId.trim()
        require(cleanProvider.isNotEmpty()) { "provider must not be blank" }
        require(cleanId.isNotEmpty()) { "externalId must not be blank" }

        val response = httpClient.post(buildEndpointUrl(serverUrl, "api", "catalog", "tracks", "save")) {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(SaveExternalTrackRequestDto(provider = cleanProvider, externalId = cleanId))
        }
        parseOrThrow(response)
    }

    private fun providersCsv(providers: List<String>?): String? =
        providers
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString(",")

    private suspend inline fun <reified T> parseOrThrow(response: HttpResponse): T {
        if (response.status.isSuccess()) {
            return response.body()
        }
        val raw = runCatching { response.bodyAsText() }.getOrDefault("")
        val parsed = runCatching { json.decodeFromString<ApiErrorDto>(raw) }.getOrNull()
        val code = parsed?.error?.takeIf { it.isNotBlank() } ?: "HTTP_${response.status.value}"
        val message = parsed?.message?.takeIf { it.isNotBlank() }
            ?: parsed?.error?.takeIf { it.isNotBlank() }
            ?: raw.ifBlank { "HTTP ${response.status.value} ${response.status.description}" }
        val retryAfter = response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull()
        throw CatalogApiException(
            statusCode = response.status.value,
            errorCode = code,
            message = message,
            retryAfterSeconds = retryAfter,
        )
    }
}
