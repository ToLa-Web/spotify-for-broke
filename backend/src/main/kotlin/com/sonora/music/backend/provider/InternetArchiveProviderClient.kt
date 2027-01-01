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
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Internet Archive public audio/music provider using a lazy two-step strategy:
 * 1. Search & trending execute a single fast Advanced Search API query (no N+1 metadata fetches).
 * 2. Item metadata (/metadata/{identifier}) is fetched lazily on collection expansion, track details,
 *    or stream resolution and cached in memory.
 */
@Component
class InternetArchiveProviderClient(
    private val properties: SonoraProperties,
    @Qualifier("providerRestClient") private val restClient: RestClient,
    @Qualifier("providerNoRedirectRestClient") private val noRedirectRestClient: RestClient,
    private val objectMapper: ObjectMapper,
) : MusicProviderClient {

    override val provider: MusicProvider = MusicProvider.INTERNET_ARCHIVE
    override val requiresCredentials: Boolean = false
    override val supportsTrending: Boolean = true
    override val supportsCollections: Boolean = true

    private val searchCache = TtlCache<String, List<ExternalTrackDto>>(maxEntries = 128)
    private val collectionSearchCache = TtlCache<String, List<ExternalCollectionDto>>(maxEntries = 128)
    private val metadataCache = TtlCache<String, ExternalCollectionDto>(maxEntries = 256)

    private val cfg get() = properties.providers.internetArchive
    private val baseUrl get() = cfg.baseUrl.trimEnd('/')

    override fun isEnabled(): Boolean = true

    override fun searchTracks(query: String, limit: Int, offset: Int): List<ExternalTrackDto> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val cacheKey = "search:$cleanQuery:$safeLimit:$safeOffset"
        searchCache.get(cacheKey)?.let { return it }

        val parsed = QueryAnalyzer.analyze(cleanQuery)
        val baseFilter = if (parsed.wantsLive) COLLECTION_SOLR_FILTER else TRACK_MUSIC_SOLR_FILTER
        val boostedTerms = buildFieldBoostedSolrClause(cleanQuery)
        val solrQuery = "$baseFilter AND ($boostedTerms)"
        val items = executeAdvancedSearch(
            solrQuery = solrQuery,
            limit = safeLimit,
            offset = safeOffset,
            operation = "searchTracks",
            sortByDownloads = false,
        ).map { it.toSummaryTrack() }

        searchCache.put(cacheKey, items, SEARCH_CACHE_TTL_MS)
        return items
    }

    override fun getTrendingTracks(genre: String?, limit: Int, offset: Int): List<ExternalTrackDto> {
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val cleanGenre = genre?.trim()?.takeIf { it.isNotEmpty() }
        val cacheKey = "trending:${cleanGenre ?: "all"}:$safeLimit:$safeOffset"
        searchCache.get(cacheKey)?.let { return it }

        val solrQuery = if (cleanGenre != null) {
            "$COLLECTION_SOLR_FILTER AND (${sanitizeSolrTerm(cleanGenre)})"
        } else {
            COLLECTION_SOLR_FILTER
        }
        val items = executeAdvancedSearch(
            solrQuery = solrQuery,
            limit = safeLimit,
            offset = safeOffset,
            operation = "getTrendingTracks",
            sortByDownloads = true,
        ).map { it.toSummaryTrack() }

        searchCache.put(cacheKey, items, TRENDING_CACHE_TTL_MS)
        return items
    }

    override fun searchCollections(query: String, limit: Int, offset: Int): List<ExternalCollectionDto> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val cacheKey = "collections:$cleanQuery:$safeLimit:$safeOffset"
        collectionSearchCache.get(cacheKey)?.let { return it }

        val solrQuery = "$COLLECTION_SOLR_FILTER AND (${buildFieldBoostedSolrClause(cleanQuery)})"
        val collections = executeAdvancedSearch(
            solrQuery = solrQuery,
            limit = safeLimit,
            offset = safeOffset,
            operation = "searchCollections",
            sortByDownloads = cleanQuery.equals("live concert", ignoreCase = true),
        ).map { it.toCollectionSummary() }

        collectionSearchCache.put(cacheKey, collections, SEARCH_CACHE_TTL_MS)
        return collections
    }

    /**
     * Lazy step 2: Fetches /metadata/{identifier}, verifies public rights/availability,
     * and selects the best cross-platform audio file per track stem (MP3 > OGG > FLAC > WAV).
     */
    override fun getCollectionItems(externalId: String): ExternalCollectionDto? {
        val identifier = externalId.substringBefore(TRACK_ID_SEPARATOR).trim()
        if (identifier.isEmpty()) return null
        metadataCache.get(identifier)?.let { return it }

        val uri = UriComponentsBuilder.fromUriString("$baseUrl/metadata/{identifier}")
            .buildAndExpand(identifier)
            .encode()
            .toUri()

        val collection = ProviderHttpSupport.execute(provider, "getCollectionItems") {
            val root = getJson(uri)
            parseMetadataCollection(identifier, root)
        }
        if (collection != null) {
            metadataCache.put(identifier, collection, METADATA_CACHE_TTL_MS)
        }
        return collection
    }

    override fun getTrackDetails(externalId: String): ExternalTrackDto? {
        val clean = externalId.trim()
        if (clean.isEmpty()) return null
        val identifier = clean.substringBefore(TRACK_ID_SEPARATOR).trim()
        val requestedFile = clean.substringAfter(TRACK_ID_SEPARATOR, "").trim()
            .takeIf { it.isNotEmpty() }
            ?.let { decodeFileToken(it) }
        val collection = getCollectionItems(identifier) ?: return null
        return if (requestedFile != null) {
            val expectedId = buildTrackExternalId(identifier, requestedFile)
            collection.tracks.firstOrNull {
                it.externalId == expectedId ||
                    it.externalId == "$identifier$TRACK_ID_SEPARATOR$requestedFile" ||
                    decodeFileToken(it.externalId.substringAfter(TRACK_ID_SEPARATOR, "")) == requestedFile
            }
        } else {
            // Only auto-select a track from an item-level ID when the item has exactly one audio recording
            collection.tracks.singleOrNull()
        }
    }

    override fun resolveStreamUrl(externalId: String): ResolvedStreamDto {
        val clean = externalId.trim()
        if (clean.isEmpty()) {
            throw ProviderNotFoundException(provider, "Internet Archive track ID is empty")
        }

        val identifier = clean.substringBefore(TRACK_ID_SEPARATOR).trim()
        val hasExplicitFile = clean.contains(TRACK_ID_SEPARATOR) &&
            clean.substringAfter(TRACK_ID_SEPARATOR, "").trim().isNotEmpty()
        if (!hasExplicitFile) {
            val collection = getCollectionItems(identifier)
                ?: throw ProviderNotFoundException(provider, "Internet Archive item '$identifier' not found")
            if (collection.tracks.size > 1) {
                throw ProviderNotFoundException(
                    provider,
                    "Internet Archive item '$identifier' contains ${collection.tracks.size} tracks; open the collection to select a specific recording",
                )
            }
        }

        val track = getTrackDetails(clean)
            ?: throw ProviderNotFoundException(provider, "No playable public audio files found for Internet Archive item '$clean'")

        val downloadUrl = track.directStreamUrl
            ?: throw ProviderUnavailableException(provider, "No playable audio URL available for '$clean'")

        return ProviderHttpSupport.execute(provider, "resolveStreamUrl") {
            val resolved = resolveDownloadRedirect(URI.create(downloadUrl))
            if (AudioContentTypeValidator.isRejectedNonAudio(resolved.second)) {
                throw ProviderUnavailableException(
                    provider,
                    "Internet Archive storage returned non-audio content (${resolved.second})",
                )
            }
            val mime = resolved.second ?: mimeTypeForFormat(track.format)
            ResolvedStreamDto(
                provider = provider.id,
                externalId = track.externalId,
                streamUrl = resolved.first,
                format = track.format,
                mimeType = mime,
                bitrateKbps = track.bitrateKbps,
                directCdn = true,
                expiresAtEpochMs = System.currentTimeMillis() + STREAM_VALIDITY_MS,
                requiredHeaders = emptyMap(),
                resolvedTitle = track.title,
                resolvedArtist = track.artist,
                resolvedDurationMs = track.durationMs,
                contentVerified = AudioContentTypeValidator.isVerifiedAudio(resolved.second),
            )
        }
    }

    private fun executeAdvancedSearch(
        solrQuery: String,
        limit: Int,
        offset: Int,
        operation: String,
        sortByDownloads: Boolean,
    ): List<ArchiveSearchDoc> {
        val page = (offset / limit) + 1
        val uriBuilder = UriComponentsBuilder.fromUriString("$baseUrl/advancedsearch.php")
            .queryParam("q", solrQuery)
            .queryParam("fl[]", "identifier", "title", "creator", "date", "mediatype", "collection", "licenseurl", "rights")
            .queryParam("rows", limit)
            .queryParam("page", page)
            .queryParam("output", "json")
        if (sortByDownloads) {
            uriBuilder.queryParam("sort[]", "downloads desc")
        }
        val uri = uriBuilder.build().encode().toUri()

        return ProviderHttpSupport.execute(provider, operation) {
            val root = getJson(uri)
            val docs = root.path("response").path("docs")
            if (!docs.isArray) return@execute emptyList()
            docs.mapNotNull { doc ->
                val identifier = doc.path("identifier").asText("").trim()
                if (identifier.isEmpty()) return@mapNotNull null
                val title = readTextOrFirstArrayElement(doc.path("title")).ifEmpty { identifier }
                val creator = readTextOrFirstArrayElement(doc.path("creator")).ifEmpty { "Unknown Artist" }
                val year = readTextOrFirstArrayElement(doc.path("date")).take(4).toIntOrNull() ?: 0
                val licenseUrl = readTextOrFirstArrayElement(doc.path("licenseurl")).takeIf { it.startsWith("http") }
                val rights = readTextOrFirstArrayElement(doc.path("rights"))
                val collections = if (doc.path("collection").isArray) {
                    doc.path("collection").map { it.asText("") }.filter { it.isNotBlank() }
                } else {
                    listOf(doc.path("collection").asText("")).filter { it.isNotBlank() }
                }
                // Skip restricted / borrow-only lending items
                if (collections.any { it.equals("inlibrary", ignoreCase = true) || it.equals("printdisabled", ignoreCase = true) }) {
                    return@mapNotNull null
                }
                ArchiveSearchDoc(
                    identifier = identifier,
                    title = title,
                    creator = creator,
                    year = year,
                    licenseUrl = licenseUrl,
                    rights = rights,
                    mediaType = doc.path("mediatype").asText("audio"),
                )
            }
        }
    }

    private fun parseMetadataCollection(identifier: String, root: JsonNode): ExternalCollectionDto? {
        if (root.isEmpty || root.path("is_dark").asBoolean(false)) return null
        val metadata = root.path("metadata")
        if (metadata.isMissingNode || metadata.isNull) return null
        if (metadata.path("access-restricted-item").asText("").equals("true", ignoreCase = true)) {
            return null
        }

        val itemTitle = readTextOrFirstArrayElement(metadata.path("title")).ifEmpty { identifier }
        val itemCreator = readTextOrFirstArrayElement(metadata.path("creator")).ifEmpty { "Unknown Artist" }
        val description = readTextOrFirstArrayElement(metadata.path("description")).take(500)
        val year = readTextOrFirstArrayElement(metadata.path("year")).take(4).toIntOrNull()
            ?: readTextOrFirstArrayElement(metadata.path("date")).take(4).toIntOrNull()
            ?: 0
        val licenseUrl = readTextOrFirstArrayElement(metadata.path("licenseurl")).takeIf { it.startsWith("http") }
        val rights = readTextOrFirstArrayElement(metadata.path("rights"))
        val licenseInfo = buildArchiveLicense(itemTitle, itemCreator, licenseUrl, rights)
        val artworkUrl = "$baseUrl/services/img/$identifier"
        val pageUrl = "$baseUrl/details/$identifier"

        val filesNode = root.path("files")
        if (!filesNode.isArray) return null

        val candidateFiles = filesNode.mapNotNull { fileNode ->
            val name = fileNode.path("name").asText("").trim()
            if (name.isEmpty()) return@mapNotNull null
            if (fileNode.path("private").asText("").equals("true", ignoreCase = true)) return@mapNotNull null
            val rawFormat = fileNode.path("format").asText("").trim()
            val normalizedFormat = detectCrossPlatformFormat(name, rawFormat) ?: return@mapNotNull null
            ArchiveAudioFile(
                name = name,
                stem = name.substringBeforeLast('.').lowercase(),
                format = normalizedFormat,
                priority = formatPriority(normalizedFormat, rawFormat),
                title = fileNode.path("title").asText("").trim(),
                artist = fileNode.path("artist").asText("").trim().ifEmpty { fileNode.path("creator").asText("").trim() },
                album = fileNode.path("album").asText("").trim(),
                trackNumber = fileNode.path("track").asText("").substringBefore('/').toIntOrNull() ?: 0,
                durationMs = parseArchiveDurationMs(fileNode.path("length").asText("")),
                bitrateKbps = fileNode.path("bitrate").asText("").toDoubleOrNull()?.toInt() ?: 0,
            )
        }

        val itemCollections = if (metadata.path("collection").isArray) {
            metadata.path("collection").map { it.asText("").lowercase() }
        } else {
            listOf(metadata.path("collection").asText("").lowercase()).filter { it.isNotBlank() }
        }
        val isLiveItem = metadata.path("mediatype").asText("").equals("etree", ignoreCase = true) ||
            itemCollections.any { it == "etree" }

        // Deduplicate derivatives of the same track stem, selecting best cross-platform format
        // while preserving tags from sibling files if the chosen file lacked a title/duration.
        val groupedByStem = candidateFiles.groupBy { it.stem }
        val selectedTracks = groupedByStem.values.mapIndexed { idx, group ->
            val chosen = group.minBy { it.priority }
            val resolvedTitle = chosen.title.ifEmpty {
                group.firstNotNullOfOrNull { it.title.takeIf(String::isNotBlank) }
                    ?: chosen.name.substringAfterLast('/').substringBeforeLast('.')
            }
            val resolvedArtist = chosen.artist.ifEmpty {
                group.firstNotNullOfOrNull { it.artist.takeIf(String::isNotBlank) } ?: itemCreator
            }
            val resolvedAlbum = chosen.album.ifEmpty { itemTitle }
            val resolvedTrackNum = chosen.trackNumber.takeIf { it > 0 }
                ?: group.firstNotNullOfOrNull { it.trackNumber.takeIf { n -> n > 0 } }
                ?: (idx + 1)
            val resolvedDuration = chosen.durationMs.takeIf { it > 0L }
                ?: group.firstNotNullOfOrNull { it.durationMs.takeIf { d -> d > 0L } }
                ?: 0L
            val classified = TrackMetadataClassifier.classify(
                title = resolvedTitle,
                artist = resolvedArtist,
                album = resolvedAlbum,
                description = description,
                isLiveCollection = isLiveItem,
                isCollection = false,
                durationMs = resolvedDuration,
            )

            ExternalTrackDto(
                provider = provider.id,
                externalId = buildTrackExternalId(identifier, chosen.name),
                title = resolvedTitle,
                artist = resolvedArtist,
                album = resolvedAlbum,
                albumId = identifier,
                trackNumber = resolvedTrackNum,
                year = year,
                durationMs = resolvedDuration,
                format = chosen.format,
                bitrateKbps = chosen.bitrateKbps,
                artworkUrl = artworkUrl,
                pageUrl = pageUrl,
                directStreamUrl = buildDownloadUrl(identifier, chosen.name),
                requiresStreamResolution = true,
                isStreamable = true,
                isCollection = false,
                recordingVersion = classified.recordingVersion.name,
                vocalType = classified.vocalType.name,
                license = licenseInfo,
            )
        }.sortedWith(compareBy<ExternalTrackDto> { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }.thenBy { it.externalId })

        return ExternalCollectionDto(
            provider = provider.id,
            externalId = identifier,
            title = itemTitle,
            artist = itemCreator,
            description = description,
            year = year,
            artworkUrl = artworkUrl,
            pageUrl = pageUrl,
            license = licenseInfo,
            tracks = selectedTracks,
        )
    }

    private fun resolveDownloadRedirect(initialUri: URI): Pair<String, String?> {
        var currentUri = initialUri
        for (hop in 0 until MAX_REDIRECT_HOPS) {
            val response = noRedirectRestClient.head()
                .uri(currentUri)
                .header(HttpHeaders.USER_AGENT, cfg.userAgent)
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
            throw ProviderUnavailableException(provider, "Internet Archive storage returned HTTP $code")
        }
        return currentUri.toString() to null
    }

    private fun getJson(uri: URI): JsonNode {
        val raw = restClient.get()
            .uri(uri)
            .header(HttpHeaders.USER_AGENT, cfg.userAgent)
            .retrieve()
            .body(String::class.java)
            ?: throw ProviderUnavailableException(provider, "Empty response from Internet Archive")
        return objectMapper.readTree(raw)
    }

    private fun buildDownloadUrl(identifier: String, fileName: String): String {
        val encodedSegments = fileName.split('/').joinToString("/") { segment ->
            URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20")
        }
        return "$baseUrl/download/$identifier/$encodedSegments"
    }

    private fun ArchiveSearchDoc.toSummaryTrack(): ExternalTrackDto {
        val licenseInfo = buildArchiveLicense(title, creator, licenseUrl, rights)
        val classified = TrackMetadataClassifier.classify(
            title = title,
            artist = creator,
            album = title,
            isLiveCollection = mediaType.equals("etree", ignoreCase = true),
            isCollection = true,
            durationMs = 0L,
        )
        return ExternalTrackDto(
            provider = MusicProvider.INTERNET_ARCHIVE.id,
            externalId = identifier,
            title = title,
            artist = creator,
            album = title,
            albumId = identifier,
            year = year,
            format = "MP3",
            artworkUrl = "$baseUrl/services/img/$identifier",
            pageUrl = "$baseUrl/details/$identifier",
            directStreamUrl = null,
            requiresStreamResolution = true,
            isStreamable = true,
            isCollection = true,
            recordingVersion = classified.recordingVersion.name,
            vocalType = classified.vocalType.name,
            license = licenseInfo,
        )
    }

    private fun ArchiveSearchDoc.toCollectionSummary(): ExternalCollectionDto = ExternalCollectionDto(
        provider = MusicProvider.INTERNET_ARCHIVE.id,
        externalId = identifier,
        title = title,
        artist = creator,
        year = year,
        artworkUrl = "$baseUrl/services/img/$identifier",
        pageUrl = "$baseUrl/details/$identifier",
        license = buildArchiveLicense(title, creator, licenseUrl, rights),
    )

    private data class ArchiveSearchDoc(
        val identifier: String,
        val title: String,
        val creator: String,
        val year: Int,
        val licenseUrl: String?,
        val rights: String,
        val mediaType: String,
    )

    private data class ArchiveAudioFile(
        val name: String,
        val stem: String,
        val format: String,
        val priority: Int,
        val title: String,
        val artist: String,
        val album: String,
        val trackNumber: Int,
        val durationMs: Long,
        val bitrateKbps: Int,
    )

    companion object {
        const val TRACK_ID_SEPARATOR = "::"
        private const val B64_PREFIX = "b64_"
        private val SAFE_PATH_FILENAME_REGEX = Regex("^[A-Za-z0-9._-]+$")

        internal fun buildTrackExternalId(identifier: String, fileName: String): String {
            val token = if (!SAFE_PATH_FILENAME_REGEX.matches(fileName)) {
                B64_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(fileName.toByteArray(StandardCharsets.UTF_8))
            } else {
                fileName
            }
            return "$identifier$TRACK_ID_SEPARATOR$token"
        }

        internal fun decodeFileToken(token: String): String =
            if (token.startsWith(B64_PREFIX)) {
                runCatching {
                    String(Base64.getUrlDecoder().decode(token.removePrefix(B64_PREFIX)), StandardCharsets.UTF_8)
                }.getOrDefault(token)
            } else {
                token
            }
        private const val MAX_REDIRECT_HOPS = 6
        private const val SEARCH_CACHE_TTL_MS = 5L * 60_000L
        private const val TRENDING_CACHE_TTL_MS = 15L * 60_000L
        private const val METADATA_CACHE_TTL_MS = 30L * 60_000L
        private const val STREAM_VALIDITY_MS = 30L * 60_000L
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        private const val TRACK_MUSIC_SOLR_FILTER =
            "mediatype:audio AND collection:(audio_music OR netlabels OR opensource_audio) AND NOT collection:(etree OR librivoxaudio OR podcasts OR radio OR newsandpublicaffairs OR audio_bookspoetry OR audio_religion) AND NOT access-restricted-item:true"

        private const val COLLECTION_SOLR_FILTER =
            "mediatype:(audio OR etree) AND collection:(audio_music OR etree OR netlabels OR opensource_audio) AND NOT collection:(librivoxaudio OR podcasts OR radio OR newsandpublicaffairs) AND NOT access-restricted-item:true"

        internal fun buildFieldBoostedSolrClause(raw: String): String {
            val cleaned = sanitizeSolrTerm(raw)
            val terms = cleaned.split(' ').filter { it.isNotBlank() }
            if (terms.isEmpty()) return "\"\""
            if (terms.size == 1) {
                val t = terms[0]
                return "title:($t)^5 OR creator:($t)^4 OR ($t)"
            }
            val andExpr = terms.joinToString(" AND ")
            return "title:(\"$cleaned\")^6 OR title:($andExpr)^4 OR creator:(\"$cleaned\")^5 OR creator:($andExpr)^3 OR ($andExpr)"
        }

        internal fun sanitizeSolrTerm(raw: String): String =
            raw.replace(Regex("[+\\-!(){}\\[\\]^\"~*?:\\\\/]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()

        private val SUPPORTED_AUDIO_EXTENSIONS = setOf("mp3", "ogg", "oga", "flac", "wav", "wave")

        internal fun detectCrossPlatformFormat(fileName: String, rawFormat: String): String? {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext !in SUPPORTED_AUDIO_EXTENSIONS) return null
            val fmt = rawFormat.lowercase()
            if (fmt.contains("fingerprint") || fmt.contains("checksum") || fmt.contains("m3u") || fmt.contains("playlist")) {
                return null
            }
            return when (ext) {
                "mp3" -> "MP3"
                "ogg", "oga" -> "OGG"
                "flac" -> "FLAC"
                "wav", "wave" -> "WAV"
                else -> null
            }
        }

        internal fun formatPriority(normalizedFormat: String, rawFormat: String): Int = when (normalizedFormat) {
            "MP3" -> if (rawFormat.contains("VBR", ignoreCase = true)) 1 else 2
            "OGG" -> 3
            "FLAC" -> 4
            "WAV" -> 5
            else -> 99
        }

        internal fun mimeTypeForFormat(format: String): String = when (format.uppercase()) {
            "MP3" -> "audio/mpeg"
            "OGG" -> "audio/ogg"
            "FLAC" -> "audio/flac"
            "WAV" -> "audio/wav"
            else -> "application/octet-stream"
        }

        internal fun parseArchiveDurationMs(raw: String): Long {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return 0L
            if (trimmed.contains(':')) {
                val parts = trimmed.split(':').mapNotNull { it.toDoubleOrNull() }
                val seconds = when (parts.size) {
                    2 -> parts[0] * 60.0 + parts[1]
                    3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
                    else -> 0.0
                }
                return (seconds * 1000.0).toLong().coerceAtLeast(0L)
            }
            return ((trimmed.toDoubleOrNull() ?: 0.0) * 1000.0).toLong().coerceAtLeast(0L)
        }

        private fun readTextOrFirstArrayElement(node: JsonNode): String = when {
            node.isArray && node.size() > 0 -> node.first().asText("").trim()
            node.isTextual || node.isNumber -> node.asText("").trim()
            else -> ""
        }

        private fun buildArchiveLicense(
            title: String,
            creator: String,
            licenseUrl: String?,
            rights: String,
        ): LicenseInfoDto {
            val lower = licenseUrl?.lowercase().orEmpty()
            val name = when {
                lower.contains("publicdomain/mark") || lower.contains("publicdomain/zero") -> "Public Domain"
                lower.contains("creativecommons.org/licenses/") -> {
                    val code = lower.substringAfter("creativecommons.org/licenses/").substringBefore('/').uppercase()
                    "CC $code"
                }
                rights.isNotBlank() -> rights.take(120)
                else -> "Internet Archive Public Audio"
            }
            return LicenseInfoDto(
                name = name,
                url = licenseUrl,
                attribution = "\"$title\" by $creator — Internet Archive ($name)",
                downloadAllowed = true,
                commercialUseAllowed = if (lower.contains("nc")) false else null,
            )
        }
    }
}
