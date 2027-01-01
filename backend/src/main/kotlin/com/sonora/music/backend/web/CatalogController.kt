package com.sonora.music.backend.web

import com.sonora.music.backend.config.SonoraPrincipal
import com.sonora.music.backend.provider.CatalogCollectionsResponseDto
import com.sonora.music.backend.provider.CatalogSearchResponseDto
import com.sonora.music.backend.provider.CatalogTrendingResponseDto
import com.sonora.music.backend.provider.ExternalCollectionDto
import com.sonora.music.backend.provider.ExternalTrackDto
import com.sonora.music.backend.provider.ProviderException
import com.sonora.music.backend.provider.ProviderNotConfiguredException
import com.sonora.music.backend.provider.ProviderNotFoundException
import com.sonora.music.backend.provider.ProviderRateLimitException
import com.sonora.music.backend.provider.ProviderStatusDto
import com.sonora.music.backend.provider.ResolvedStreamDto
import com.sonora.music.backend.service.CatalogService
import com.sonora.music.backend.service.TrackDto
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class SaveExternalTrackPayload(
    val provider: String = "",
    val externalId: String = "",
)

@RestController
@RequestMapping("/api/catalog")
class CatalogController(
    private val catalogService: CatalogService,
) {
    @GetMapping("/providers")
    fun listProviders(): List<ProviderStatusDto> = catalogService.listProviders()

    @GetMapping("/search")
    fun searchTracks(
        @RequestParam("q") query: String,
        @RequestParam(value = "providers", required = false) providers: String?,
        @RequestParam(value = "limit", defaultValue = "20") limit: Int,
        @RequestParam(value = "offset", defaultValue = "0") offset: Int,
    ): CatalogSearchResponseDto = catalogService.searchTracks(
        query = query,
        requestedProviders = parseProviderList(providers),
        limit = limit,
        offset = offset,
    )

    @GetMapping("/trending")
    fun trendingTracks(
        @RequestParam(value = "provider", required = false) provider: String?,
        @RequestParam(value = "providers", required = false) providers: String?,
        @RequestParam(value = "genre", required = false) genre: String?,
        @RequestParam(value = "limit", defaultValue = "20") limit: Int,
        @RequestParam(value = "offset", defaultValue = "0") offset: Int,
    ): CatalogTrendingResponseDto = catalogService.getTrendingTracks(
        requestedProviders = parseProviderList(provider ?: providers),
        genre = genre,
        limit = limit,
        offset = offset,
    )

    @GetMapping("/collections/search")
    fun searchCollections(
        @RequestParam("q") query: String,
        @RequestParam(value = "providers", required = false) providers: String?,
        @RequestParam(value = "limit", defaultValue = "20") limit: Int,
        @RequestParam(value = "offset", defaultValue = "0") offset: Int,
    ): CatalogCollectionsResponseDto = catalogService.searchCollections(
        query = query,
        requestedProviders = parseProviderList(providers),
        limit = limit,
        offset = offset,
    )

    @GetMapping("/{provider}/items/{externalId}")
    fun getCollectionItems(
        @PathVariable provider: String,
        @PathVariable externalId: String,
    ): ExternalCollectionDto = catalogService.getCollectionItems(provider, externalId)

    @GetMapping("/{provider}/tracks/{externalId}")
    fun getTrackDetails(
        @PathVariable provider: String,
        @PathVariable externalId: String,
    ): ExternalTrackDto = catalogService.getTrackDetails(provider, externalId)

    @GetMapping("/{provider}/tracks/{externalId}/stream-url")
    fun resolveStreamUrl(
        @PathVariable provider: String,
        @PathVariable externalId: String,
    ): ResolvedStreamDto = catalogService.resolveStreamUrl(provider, externalId)

    @PostMapping("/tracks/save")
    fun saveExternalTrack(
        @AuthenticationPrincipal principal: SonoraPrincipal,
        @RequestBody body: SaveExternalTrackPayload,
    ): ResponseEntity<TrackDto> {
        val result = catalogService.saveExternalTrack(
            ownerId = principal.userId,
            providerId = body.provider,
            externalId = body.externalId,
        )
        val status = if (result.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(result.track)
    }

    @ExceptionHandler(IllegalArgumentException::class)
    fun handleBadRequest(ex: IllegalArgumentException): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(ApiErrorResponse(error = "BAD_REQUEST", message = ex.message ?: "Invalid request"))

    @ExceptionHandler(DataIntegrityViolationException::class)
    fun handleConstraintViolation(ex: DataIntegrityViolationException): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(HttpStatus.CONFLICT)
            .body(ApiErrorResponse(error = "CONFLICT", message = "Track constraint violation"))

    @ExceptionHandler(ProviderException::class)
    fun handleProviderException(ex: ProviderException): ResponseEntity<ApiErrorResponse> {
        val status = when (ex) {
            is ProviderNotFoundException -> HttpStatus.NOT_FOUND
            is ProviderRateLimitException -> HttpStatus.TOO_MANY_REQUESTS
            is ProviderNotConfiguredException -> HttpStatus.SERVICE_UNAVAILABLE
            else -> HttpStatus.BAD_GATEWAY
        }
        val builder = ResponseEntity.status(status)
        if (ex is ProviderRateLimitException && ex.retryAfterSeconds != null) {
            builder.header(HttpHeaders.RETRY_AFTER, ex.retryAfterSeconds.toString())
        }
        return builder.body(ApiErrorResponse(error = ex.errorCode, message = ex.message))
    }

    private fun parseProviderList(raw: String?): List<String>? =
        raw?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
}
