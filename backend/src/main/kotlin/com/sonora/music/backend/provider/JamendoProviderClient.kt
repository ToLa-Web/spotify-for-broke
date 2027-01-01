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
class JamendoProviderClient(
    private val properties: SonoraProperties,
    @Qualifier("providerRestClient") private val restClient: RestClient,
    @Qualifier("providerNoRedirectRestClient") private val noRedirectRestClient: RestClient,
    private val objectMapper: ObjectMapper,
) : MusicProviderClient {

    override val provider: MusicProvider = MusicProvider.JAMENDO
    override val requiresCredentials: Boolean = true
    override val supportsTrending: Boolean = true
    override val supportsCollections: Boolean = true

    private val searchCache = TtlCache<String, List<ExternalTrackDto>>(maxEntries = 128)
    private val trackCache = TtlCache<String, ExternalTrackDto>(maxEntries = 256)
    private val collectionCache = TtlCache<String, ExternalCollectionDto>(maxEntries = 128)

    private val cfg get() = properties.providers.jamendo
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

        val uri = UriComponentsBuilder.fromUriString("$baseUrl/tracks/")
            .queryParam("client_id", cfg.clientId)
            .queryParam("format", "json")
            .queryParam("audioformat", "mp32")
            .queryParam("include", "musicinfo+licenses")
            .queryParam("order", "relevance")
            .queryParam("search", cleanQuery)
            .queryParam("limit", safeLimit)
            .queryParam("offset", safeOffset)
            .build()
            .encode()
            .toUri()

        val primaryTracks = ProviderHttpSupport.execute(provider, "searchTracks") {
            val root = getValidatedJson(uri, "searchTracks")
            parseTrackList(root.path("results"))
        }

        // On page 0, if primary broad search yielded few results or query explicitly names an artist,
        // supplement with an exact artist_name query so artist searches aren't buried by tag matches.
        val mergedTracks = if (safeOffset == 0 && primaryTracks.size < safeLimit) {
            val parsed = QueryAnalyzer.analyze(cleanQuery)
            val supplemental = mutableListOf<ExternalTrackDto>()
            val artistCandidate = parsed.explicitParts?.first ?: if (parsed.tokens.size in 1..3) cleanQuery else null
            if (artistCandidate != null && primaryTracks.none { TextNormalizer.normalize(it.artist) == TextNormalizer.normalize(artistCandidate) }) {
                runCatching {
                    val artistUri = UriComponentsBuilder.fromUriString("$baseUrl/tracks/")
                        .queryParam("client_id", cfg.clientId)
                        .queryParam("format", "json")
                        .queryParam("audioformat", "mp32")
                        .queryParam("include", "musicinfo+licenses")
                        .queryParam("artist_name", artistCandidate)
                        .queryParam("limit", (safeLimit / 2).coerceIn(5, 15))
                        .build()
                        .encode()
                        .toUri()
                    parseTrackList(getValidatedJson(artistUri, "searchTracksByArtist").path("results"))
                }.getOrNull()?.let { supplemental.addAll(it) }
            }
            if (supplemental.isEmpty()) {
                primaryTracks
            } else {
                val seen = LinkedHashSet<String>()
                buildList {
                    for (t in supplemental + primaryTracks) {
                        if (seen.add(t.externalId)) add(t)
                    }
                }
            }
        } else {
            primaryTracks
        }

        searchCache.put(cacheKey, mergedTracks, SEARCH_CACHE_TTL_MS)
        mergedTracks.forEach { trackCache.put(it.externalId, it, TRACK_CACHE_TTL_MS) }
        return mergedTracks
    }

    override fun getTrendingTracks(genre: String?, limit: Int, offset: Int): List<ExternalTrackDto> {
        ensureConfigured()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val cleanGenre = genre?.trim()?.takeIf { it.isNotEmpty() }
        val cacheKey = "trending:${cleanGenre ?: "all"}:$safeLimit:$safeOffset"
        searchCache.get(cacheKey)?.let { return it }

        val uriBuilder = UriComponentsBuilder.fromUriString("$baseUrl/tracks/")
            .queryParam("client_id", cfg.clientId)
            .queryParam("format", "json")
            .queryParam("audioformat", "mp32")
            .queryParam("include", "musicinfo+licenses")
            .queryParam("order", "popularity_week")
            .queryParam("limit", safeLimit)
            .queryParam("offset", safeOffset)
        if (cleanGenre != null) {
            uriBuilder.queryParam("fuzzytags", cleanGenre)
        }
        val uri = uriBuilder.build().encode().toUri()

        val tracks = ProviderHttpSupport.execute(provider, "getTrendingTracks") {
            val root = getValidatedJson(uri, "getTrendingTracks")
            parseTrackList(root.path("results"))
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

        val uri = UriComponentsBuilder.fromUriString("$baseUrl/tracks/")
            .queryParam("client_id", cfg.clientId)
            .queryParam("format", "json")
            .queryParam("audioformat", "mp32")
            .queryParam("include", "musicinfo+licenses")
            .queryParam("id", cleanId)
            .build()
            .encode()
            .toUri()

        val track = ProviderHttpSupport.execute(provider, "getTrackDetails") {
            val root = getValidatedJson(uri, "getTrackDetails")
            parseTrackList(root.path("results")).firstOrNull()
        }
        if (track != null) {
            trackCache.put(cleanId, track, TRACK_CACHE_TTL_MS)
        }
        return track
    }

    override fun searchCollections(query: String, limit: Int, offset: Int): List<ExternalCollectionDto> {
        ensureConfigured()
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)

        val uri = UriComponentsBuilder.fromUriString("$baseUrl/albums/")
            .queryParam("client_id", cfg.clientId)
            .queryParam("format", "json")
            .queryParam("namesearch", cleanQuery)
            .queryParam("limit", safeLimit)
            .queryParam("offset", safeOffset)
            .build()
            .encode()
            .toUri()

        return ProviderHttpSupport.execute(provider, "searchCollections") {
            val root = getValidatedJson(uri, "searchCollections")
            val results = root.path("results")
            if (!results.isArray) return@execute emptyList()
            results.mapNotNull { node ->
                val id = node.path("id").asText("").trim()
                val title = node.path("name").asText("").trim()
                if (id.isEmpty() || title.isEmpty()) return@mapNotNull null
                val artist = node.path("artist_name").asText("Unknown Artist").trim()
                val artwork = node.path("image").asText("").trim().takeIf { it.startsWith("http") }
                val shareUrl = node.path("shareurl").asText("").trim().takeIf { it.startsWith("http") }
                val year = node.path("releasedate").asText("").take(4).toIntOrNull() ?: 0
                ExternalCollectionDto(
                    provider = provider.id,
                    externalId = id,
                    title = title,
                    artist = artist,
                    year = year,
                    artworkUrl = artwork,
                    pageUrl = shareUrl,
                    license = LicenseInfoDto(
                        name = "Creative Commons (per-track)",
                        url = shareUrl,
                        attribution = "\"$title\" by $artist on Jamendo",
                    ),
                )
            }
        }
    }

    override fun getCollectionItems(externalId: String): ExternalCollectionDto? {
        ensureConfigured()
        val cleanId = externalId.trim()
        if (cleanId.isEmpty()) return null
        collectionCache.get(cleanId)?.let { return it }

        val uri = UriComponentsBuilder.fromUriString("$baseUrl/albums/tracks/")
            .queryParam("client_id", cfg.clientId)
            .queryParam("format", "json")
            .queryParam("audioformat", "mp32")
            .queryParam("id", cleanId)
            .build()
            .encode()
            .toUri()

        val collection = ProviderHttpSupport.execute(provider, "getCollectionItems") {
            val root = getValidatedJson(uri, "getCollectionItems")
            val albumNode = root.path("results").firstOrNull() ?: return@execute null
            val albumId = albumNode.path("id").asText(cleanId).trim()
            val albumName = albumNode.path("name").asText("").trim()
            val artistName = albumNode.path("artist_name").asText("Unknown Artist").trim()
            val artistId = albumNode.path("artist_id").asText("").trim().ifEmpty { null }
            val albumImage = albumNode.path("image").asText("").trim().takeIf { it.startsWith("http") }
            val year = albumNode.path("releasedate").asText("").take(4).toIntOrNull() ?: 0
            val tracksArray = albumNode.path("tracks")

            val tracks = if (tracksArray.isArray) {
                tracksArray.mapIndexedNotNull { idx, t ->
                    val tId = t.path("id").asText("").trim()
                    val tTitle = t.path("name").asText("").trim()
                    if (tId.isEmpty() || tTitle.isEmpty()) return@mapIndexedNotNull null
                    val audioUrl = t.path("audio").asText("").trim().takeIf { it.startsWith("http") }
                    val licenseUrl = t.path("license_ccurl").asText("").trim().takeIf { it.startsWith("http") }
                    val downloadAllowed = t.path("audiodownload_allowed").asBoolean(false)
                    val licenseInfo = buildLicenseInfo(tTitle, artistName, licenseUrl, downloadAllowed)
                    ExternalTrackDto(
                        provider = provider.id,
                        externalId = tId,
                        title = tTitle,
                        artist = artistName,
                        artistId = artistId,
                        album = albumName,
                        albumId = albumId,
                        trackNumber = t.path("position").asInt(idx + 1),
                        year = year,
                        durationMs = t.path("duration").asLong(0L).coerceAtLeast(0L) * 1000L,
                        format = "MP3",
                        bitrateKbps = 192,
                        artworkUrl = albumImage,
                        pageUrl = "https://www.jamendo.com/track/$tId",
                        directStreamUrl = audioUrl,
                        requiresStreamResolution = audioUrl == null,
                        isStreamable = audioUrl != null,
                        license = licenseInfo,
                    )
                }
            } else {
                emptyList()
            }

            ExternalCollectionDto(
                provider = provider.id,
                externalId = albumId,
                title = albumName.ifEmpty { "Jamendo Album $albumId" },
                artist = artistName,
                year = year,
                artworkUrl = albumImage,
                pageUrl = "https://www.jamendo.com/album/$albumId",
                license = tracks.firstOrNull()?.license ?: LicenseInfoDto(name = "Creative Commons"),
                tracks = tracks,
            )
        }
        if (collection != null) {
            collectionCache.put(cleanId, collection, TRACK_CACHE_TTL_MS)
            collection.tracks.forEach { trackCache.put(it.externalId, it, TRACK_CACHE_TTL_MS) }
        }
        return collection
    }

    override fun resolveStreamUrl(externalId: String): ResolvedStreamDto {
        ensureConfigured()
        val cleanId = externalId.trim()
        if (cleanId.isEmpty()) {
            throw ProviderNotFoundException(provider, "Jamendo track ID is empty")
        }

        // Fetch fresh track metadata (bypassing stale stream URLs) to verify availability
        val uri = UriComponentsBuilder.fromUriString("$baseUrl/tracks/")
            .queryParam("client_id", cfg.clientId)
            .queryParam("format", "json")
            .queryParam("audioformat", "mp32")
            .queryParam("include", "musicinfo+licenses")
            .queryParam("id", cleanId)
            .build()
            .encode()
            .toUri()

        return ProviderHttpSupport.execute(provider, "resolveStreamUrl") {
            val root = getValidatedJson(uri, "resolveStreamUrl")
            val track = parseTrackList(root.path("results"))
                .firstOrNull { it.externalId == cleanId }
                ?: throw ProviderNotFoundException(provider, "Jamendo track '$cleanId' not found")
            val audioUrl = track.directStreamUrl
            if (!track.isStreamable || audioUrl.isNullOrBlank()) {
                throw ProviderUnavailableException(provider, "Jamendo track '$cleanId' has no available audio stream")
            }

            val finalStream = resolveFinalAudioUrl(URI.create(audioUrl))
            if (AudioContentTypeValidator.isRejectedNonAudio(finalStream.second)) {
                throw ProviderUnavailableException(
                    provider,
                    "Jamendo audio CDN returned non-audio content (${finalStream.second})",
                )
            }
            ResolvedStreamDto(
                provider = provider.id,
                externalId = track.externalId,
                streamUrl = finalStream.first,
                format = "MP3",
                mimeType = finalStream.second ?: "audio/mpeg",
                bitrateKbps = 192,
                directCdn = true,
                expiresAtEpochMs = System.currentTimeMillis() + STREAM_VALIDITY_MS,
                requiredHeaders = emptyMap(),
                resolvedTitle = track.title,
                resolvedArtist = track.artist,
                resolvedDurationMs = track.durationMs,
                contentVerified = AudioContentTypeValidator.isVerifiedAudio(finalStream.second),
            )
        }
    }

    private fun resolveFinalAudioUrl(initialUri: URI): Pair<String, String?> {
        var currentUri = initialUri
        for (hop in 0 until MAX_REDIRECT_HOPS) {
            val response = noRedirectRestClient.head()
                .uri(currentUri)
                .retrieve()
                .toBodilessEntity()
            val code = response.statusCode.value()
            if (code in REDIRECT_CODES) {
                val loc = response.headers.location
                    ?: response.headers.getFirst(HttpHeaders.LOCATION)?.let { URI.create(it) }
                    ?: break
                currentUri = currentUri.resolve(loc)
                continue
            }
            if (code in 200..299) {
                val mime = response.headers.contentType?.toString()?.substringBefore(';')?.trim()
                return currentUri.toString() to mime
            }
            throw ProviderUnavailableException(provider, "Jamendo audio CDN returned HTTP $code")
        }
        return currentUri.toString() to "audio/mpeg"
    }

    private fun getValidatedJson(uri: URI, operation: String): JsonNode {
        val raw = restClient.get()
            .uri(uri)
            .retrieve()
            .body(String::class.java)
            ?: throw ProviderUnavailableException(provider, "Empty response from Jamendo")
        val root = objectMapper.readTree(raw)
        val headers = root.path("headers")
        val code = headers.path("code").asInt(0)
        val status = headers.path("status").asText("success")
        if (code != 0 || status.equals("failed", ignoreCase = true)) {
            when (code) {
                22 -> throw ProviderRateLimitException(provider, message = "Jamendo API rate limit exceeded")
                else -> throw ProviderUnavailableException(
                    provider,
                    "Jamendo API error (code=$code) during $operation",
                )
            }
        }
        return root
    }

    private fun parseTrackList(arrayNode: JsonNode): List<ExternalTrackDto> {
        if (!arrayNode.isArray) return emptyList()
        return arrayNode.mapNotNull { mapTrack(it) }
    }

    private fun mapTrack(node: JsonNode): ExternalTrackDto? {
        val id = node.path("id").asText("").trim()
        val title = node.path("name").asText("").trim()
        if (id.isEmpty() || title.isEmpty()) return null

        val artist = node.path("artist_name").asText("Unknown Artist").trim()
        val artistId = node.path("artist_id").asText("").trim().ifEmpty { null }
        val album = node.path("album_name").asText("").trim()
        val albumId = node.path("album_id").asText("").trim().ifEmpty { null }
        val durationSec = node.path("duration").asLong(0L).coerceAtLeast(0L)
        val artwork = node.path("album_image").asText("").trim().takeIf { it.startsWith("http") }
            ?: node.path("image").asText("").trim().takeIf { it.startsWith("http") }
        val audioUrl = node.path("audio").asText("").trim().takeIf { it.startsWith("http") }
        val pageUrl = node.path("shareurl").asText("").trim().takeIf { it.startsWith("http") }
            ?: "https://www.jamendo.com/track/$id"
        val licenseUrl = node.path("license_ccurl").asText("").trim().takeIf { it.startsWith("http") }
        val downloadAllowed = node.path("audiodownload_allowed").asBoolean(false)
        val year = node.path("releasedate").asText("").take(4).toIntOrNull() ?: 0

        val musicInfo = node.path("musicinfo")
        val vocalInstrumental = musicInfo.path("vocalinstrumental").asText("").trim()
        val tagsNode = musicInfo.path("tags")
        val genresNode = tagsNode.path("genres")
        val genre = if (genresNode.isArray && genresNode.size() > 0) {
            genresNode.first().asText("").trim().replaceFirstChar { it.uppercase() }
        } else {
            ""
        }
        val tagList = buildList {
            for (field in listOf("genres", "instruments", "vartags")) {
                val arr = tagsNode.path(field)
                if (arr.isArray) {
                    arr.forEach { el ->
                        el.asText("").trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                    }
                }
            }
        }

        val durationMs = durationSec * 1000L
        val classified = TrackMetadataClassifier.classify(
            title = title,
            artist = artist,
            album = album,
            tags = tagList,
            providerVocalFlag = vocalInstrumental.takeIf { it.isNotEmpty() },
            durationMs = durationMs,
        )
        val licenseInfo = buildLicenseInfo(title, artist, licenseUrl, downloadAllowed)

        return ExternalTrackDto(
            provider = provider.id,
            externalId = id,
            title = title,
            artist = artist,
            artistId = artistId,
            album = album,
            albumId = albumId,
            genre = genre,
            trackNumber = node.path("position").asInt(0),
            year = year,
            durationMs = durationMs,
            format = "MP3",
            bitrateKbps = 192,
            artworkUrl = artwork,
            pageUrl = pageUrl,
            directStreamUrl = audioUrl,
            requiresStreamResolution = audioUrl == null,
            isStreamable = audioUrl != null,
            recordingVersion = classified.recordingVersion.name,
            vocalType = classified.vocalType.name,
            license = licenseInfo,
        )
    }

    private fun ensureConfigured() {
        if (!isEnabled()) {
            throw ProviderNotConfiguredException(provider)
        }
    }

    companion object {
        private const val MAX_REDIRECT_HOPS = 5
        private const val SEARCH_CACHE_TTL_MS = 5L * 60_000L
        private const val TRENDING_CACHE_TTL_MS = 10L * 60_000L
        private const val TRACK_CACHE_TTL_MS = 15L * 60_000L
        private const val STREAM_VALIDITY_MS = 30L * 60_000L
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        internal fun buildLicenseInfo(
            title: String,
            artist: String,
            licenseUrl: String?,
            downloadAllowed: Boolean,
        ): LicenseInfoDto {
            val normalizedUrl = licenseUrl?.trim()?.takeIf { it.isNotEmpty() }
            val lower = normalizedUrl?.lowercase().orEmpty()
            val (name, commercialAllowed) = when {
                lower.contains("creativecommons.org/licenses/") -> {
                    val tail = lower.substringAfter("creativecommons.org/licenses/").trim('/')
                    val parts = tail.split('/')
                    val code = parts.getOrNull(0)?.uppercase().orEmpty()
                    val version = parts.getOrNull(1).orEmpty()
                    val label = if (code.isNotEmpty()) {
                        "CC $code${if (version.isNotEmpty()) " $version" else ""}"
                    } else {
                        "Creative Commons"
                    }
                    val commercial = !code.contains("NC")
                    label to commercial
                }
                lower.contains("creativecommons.org/publicdomain/zero") -> "CC0 Public Domain" to true
                normalizedUrl != null -> "Custom License" to null
                else -> "Jamendo License (verify rights)" to null
            }
            return LicenseInfoDto(
                name = name,
                url = normalizedUrl,
                attribution = "\"$title\" by $artist — Jamendo ($name)",
                downloadAllowed = downloadAllowed,
                commercialUseAllowed = commercialAllowed,
            )
        }
    }
}
