package com.sonora.music.backend.provider

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.sonora.music.backend.config.SonoraProperties
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.util.UriComponentsBuilder
import java.net.URI

@Component
class AudiusProviderClient(
    private val properties: SonoraProperties,
    @Qualifier("providerRestClient") private val restClient: RestClient,
    @Qualifier("providerNoRedirectRestClient") private val noRedirectRestClient: RestClient,
    private val objectMapper: ObjectMapper,
) : MusicProviderClient {

    override val provider: MusicProvider = MusicProvider.AUDIUS
    override val requiresCredentials: Boolean = true
    override val supportsTrending: Boolean = true
    override val supportsCollections: Boolean = false

    private val searchCache = TtlCache<String, List<ExternalTrackDto>>(maxEntries = 128)
    private val trackCache = TtlCache<String, ExternalTrackDto>(maxEntries = 256)

    private val cfg get() = properties.providers.audius
    private val baseUrl get() = cfg.baseUrl.trimEnd('/')

    override fun isEnabled(): Boolean = cfg.isConfigured

    override fun searchTracks(query: String, limit: Int, offset: Int): List<ExternalTrackDto> {
        ensureConfigured()
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val cacheKey = "search:$cleanQuery:$safeLimit:$safeOffset"
        searchCache.get(cacheKey)?.let { return it }

        val uri = UriComponentsBuilder.fromUriString("$baseUrl/v1/tracks/search")
            .queryParam("query", cleanQuery)
            .queryParam("app_name", cfg.appName)
            .queryParam("limit", safeLimit)
            .queryParam("offset", safeOffset)
            .build()
            .encode()
            .toUri()

        val tracks = ProviderHttpSupport.execute(provider, "searchTracks") {
            val body = getJson(uri)
            parseTrackList(body.path("data"))
        }
        searchCache.put(cacheKey, tracks, SEARCH_CACHE_TTL_MS)
        tracks.forEach { trackCache.put(it.externalId, it, TRACK_CACHE_TTL_MS) }
        return tracks
    }

    override fun getTrendingTracks(genre: String?, limit: Int, offset: Int): List<ExternalTrackDto> {
        ensureConfigured()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val cleanGenre = genre?.trim()?.takeIf { it.isNotEmpty() }
        val cacheKey = "trending:${cleanGenre ?: "all"}:$safeLimit:$safeOffset"
        searchCache.get(cacheKey)?.let { return it }

        val uriBuilder = UriComponentsBuilder.fromUriString("$baseUrl/v1/tracks/trending")
            .queryParam("app_name", cfg.appName)
            .queryParam("limit", safeLimit)
            .queryParam("offset", safeOffset)
        if (cleanGenre != null) {
            uriBuilder.queryParam("genre", cleanGenre)
        }
        val uri = uriBuilder.build().encode().toUri()

        val tracks = ProviderHttpSupport.execute(provider, "getTrendingTracks") {
            val body = getJson(uri)
            parseTrackList(body.path("data"))
        }
        searchCache.put(cacheKey, tracks, TRENDING_CACHE_TTL_MS)
        tracks.forEach { trackCache.put(it.externalId, it, TRACK_CACHE_TTL_MS) }
        return tracks
    }

    override fun getTrackDetails(externalId: String): ExternalTrackDto? {
        ensureConfigured()
        val cleanId = externalId.trim()
        if (cleanId.isEmpty()) return null
        trackCache.get(cleanId)?.let { return it }

        val uri = UriComponentsBuilder.fromUriString("$baseUrl/v1/tracks/{id}")
            .queryParam("app_name", cfg.appName)
            .buildAndExpand(cleanId)
            .encode()
            .toUri()

        val track = ProviderHttpSupport.execute(provider, "getTrackDetails") {
            val body = getJson(uri)
            val data = body.path("data")
            if (data.isMissingNode || data.isNull) null else mapTrack(data)
        }
        if (track != null) {
            trackCache.put(cleanId, track, TRACK_CACHE_TTL_MS)
        }
        return track
    }

    /**
     * Resolves Audius's 302 redirect to a direct, signed external CDN stream URL on the backend
     * so clients stream straight from the Audius CDN without receiving Audius API credentials
     * or forwarding Sonora's JWT to external hosts.
     */
    override fun resolveStreamUrl(externalId: String): ResolvedStreamDto {
        ensureConfigured()
        val cleanId = externalId.trim()
        if (cleanId.isEmpty()) {
            throw ProviderNotFoundException(provider, "Track ID is empty")
        }

        val cached = trackCache.get(cleanId)
        if (cached?.isStreamable == false) {
            throw ProviderUnavailableException(provider, "Audius track '$cleanId' is not streamable")
        }

        val streamEndpoint = UriComponentsBuilder.fromUriString("$baseUrl/v1/tracks/{id}/stream")
            .queryParam("app_name", cfg.appName)
            .buildAndExpand(cleanId)
            .encode()
            .toUri()

        return ProviderHttpSupport.execute(provider, "resolveStreamUrl") {
            val resolved = resolveRedirectLocation(streamEndpoint)
                ?: throw ProviderUnavailableException(provider, "Audius did not return a playable CDN stream URL")

            if (AudioContentTypeValidator.isRejectedNonAudio(resolved.second)) {
                throw ProviderUnavailableException(
                    provider,
                    "Audius stream endpoint returned non-audio content (${resolved.second})",
                )
            }

            ResolvedStreamDto(
                provider = provider.id,
                externalId = cleanId,
                streamUrl = resolved.first,
                format = "MP3",
                mimeType = resolved.second ?: "audio/mpeg",
                bitrateKbps = 320,
                directCdn = true,
                expiresAtEpochMs = System.currentTimeMillis() + SIGNED_STREAM_TTL_MS,
                requiredHeaders = emptyMap(),
                resolvedTitle = cached?.title,
                resolvedArtist = cached?.artist,
                resolvedDurationMs = cached?.durationMs ?: 0L,
                contentVerified = AudioContentTypeValidator.isVerifiedAudio(resolved.second),
            )
        }
    }

    private fun resolveRedirectLocation(initialUri: URI): Pair<String, String?>? {
        var currentUri = initialUri
        for (hop in 0 until MAX_REDIRECT_HOPS) {
            val response = noRedirectRestClient.head()
                .uri(currentUri)
                .headers { headers -> applyAudiusAuthIfMatchingOrigin(currentUri, headers) }
                .retrieve()
                .toBodilessEntity()

            val status = response.statusCode.value()
            if (status in REDIRECT_CODES) {
                val location = response.headers.location
                    ?: response.headers.getFirst(HttpHeaders.LOCATION)?.let { URI.create(it) }
                    ?: return null
                currentUri = currentUri.resolve(location)
                continue
            }
            if (status in 200..299) {
                val mime = response.headers.contentType?.toString()?.substringBefore(';')?.trim()
                return currentUri.toString() to mime
            }
            return null
        }
        return currentUri.toString() to null
    }

    private fun getJson(uri: URI): JsonNode {
        val raw = restClient.get()
            .uri(uri)
            .headers { headers -> applyAudiusAuthIfMatchingOrigin(uri, headers) }
            .retrieve()
            .body(String::class.java)
            ?: throw ProviderUnavailableException(provider, "Empty response from Audius")
        return objectMapper.readTree(raw)
    }

    private fun applyAudiusAuthIfMatchingOrigin(uri: URI, headers: HttpHeaders) {
        val apiUri = runCatching { URI.create(baseUrl) }.getOrNull() ?: return
        val apiScheme = apiUri.scheme?.lowercase() ?: return
        val targetScheme = uri.scheme?.lowercase() ?: return
        if (apiScheme != targetScheme) return
        if (!apiUri.host.equals(uri.host, ignoreCase = true)) return
        val apiPort = if (apiUri.port > 0) apiUri.port else if (apiScheme == "https") 443 else 80
        val targetPort = if (uri.port > 0) uri.port else if (targetScheme == "https") 443 else 80
        if (apiPort != targetPort) return

        if (cfg.apiKey.isNotBlank()) {
            headers.set("x-api-key", cfg.apiKey)
        }
        if (cfg.bearerToken.isNotBlank()) {
            headers.setBearerAuth(cfg.bearerToken)
        }
    }

    private fun parseTrackList(arrayNode: JsonNode): List<ExternalTrackDto> {
        if (!arrayNode.isArray) return emptyList()
        return arrayNode.mapNotNull { mapTrack(it) }
    }

    private fun mapTrack(node: JsonNode): ExternalTrackDto? {
        val id = node.path("id").asText("").trim()
        val title = node.path("title").asText("").trim()
        if (id.isEmpty() || title.isEmpty()) return null

        val user = node.path("user")
        val artist = user.path("name").asText("").trim().ifEmpty {
            user.path("handle").asText("").trim().ifEmpty { "Unknown Artist" }
        }
        val artistId = user.path("id").asText("").trim().ifEmpty { null }
        val isVerifiedArtist = user.path("is_verified").asBoolean(false)
        val durationSec = node.path("duration").asLong(0L).coerceAtLeast(0L)
        val durationMs = durationSec * 1000L
        val genre = node.path("genre").asText("").trim()
        val description = node.path("description").asText("").trim()
        val rawTags = node.path("tags").asText("").trim()
        val tags = if (rawTags.isNotEmpty()) {
            rawTags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
        val remixTracks = node.path("remix_of").path("tracks")
        val hasRemixParent = remixTracks.isArray && remixTracks.size() > 0
        val isStreamable = node.path("is_streamable").asBoolean(true)
        val artwork = node.path("artwork")
        val artworkUrl = listOf("480x480", "1000x1000", "150x150")
            .firstNotNullOfOrNull { key -> artwork.path(key).asText("").trim().takeIf { it.startsWith("http") } }
        val permalink = node.path("permalink").asText("").trim()
        val pageUrl = if (permalink.startsWith("/")) "https://audius.co$permalink" else permalink.takeIf { it.startsWith("http") }
        val year = node.path("release_date").asText("").take(4).toIntOrNull() ?: 0
        val downloadable = node.path("is_downloadable").asBoolean(false)

        val classified = TrackMetadataClassifier.classify(
            title = title,
            artist = artist,
            album = "",
            description = description,
            tags = tags,
            providerVocalFlag = null,
            hasRemixParent = hasRemixParent,
            isLiveCollection = false,
            isCollection = false,
            isArtistVerified = isVerifiedArtist,
            durationMs = durationMs,
        )

        return ExternalTrackDto(
            provider = provider.id,
            externalId = id,
            title = title,
            artist = artist,
            artistId = artistId,
            album = "",
            genre = genre,
            year = year,
            durationMs = durationMs,
            format = "MP3",
            bitrateKbps = 320,
            artworkUrl = artworkUrl,
            pageUrl = pageUrl,
            directStreamUrl = null,
            requiresStreamResolution = true,
            isStreamable = isStreamable,
            recordingVersion = classified.recordingVersion.name,
            vocalType = classified.vocalType.name,
            license = LicenseInfoDto(
                name = "Audius Stream",
                url = pageUrl,
                attribution = "\"$title\" by $artist on Audius",
                downloadAllowed = downloadable,
            ),
        )
    }

    private fun ensureConfigured() {
        if (!isEnabled()) {
            throw ProviderNotConfiguredException(provider)
        }
    }

    companion object {
        private const val MAX_REDIRECT_HOPS = 5
        private const val SEARCH_CACHE_TTL_MS = 3L * 60_000L
        private const val TRENDING_CACHE_TTL_MS = 5L * 60_000L
        private const val TRACK_CACHE_TTL_MS = 10L * 60_000L
        private const val SIGNED_STREAM_TTL_MS = 10L * 60_000L
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
