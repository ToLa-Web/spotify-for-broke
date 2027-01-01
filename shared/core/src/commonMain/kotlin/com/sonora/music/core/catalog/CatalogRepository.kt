package com.sonora.music.core.catalog

import com.sonora.music.core.library.LibraryRepository
import com.sonora.music.core.library.SearchEngine
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.CatalogCollectionPage
import com.sonora.music.core.model.CatalogProviderError
import com.sonora.music.core.model.CatalogTrackPage
import com.sonora.music.core.model.CombinedSearchResults
import com.sonora.music.core.model.ExternalCatalogCollection
import com.sonora.music.core.model.ExternalCatalogTrack
import com.sonora.music.core.model.ExternalCollectionDto
import com.sonora.music.core.model.ExternalTrackDto
import com.sonora.music.core.model.LicenseInfoDto
import com.sonora.music.core.model.OnlineProviderStatus
import com.sonora.music.core.model.ProviderErrorDto
import com.sonora.music.core.model.ProviderStatusDto
import com.sonora.music.core.model.RecordingVersion
import com.sonora.music.core.model.RemoteTrackDto
import com.sonora.music.core.model.ResolvedStream
import com.sonora.music.core.model.ResolvedStreamDto
import com.sonora.music.core.model.SearchMatchTier
import com.sonora.music.core.model.SearchResults
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.TrackLicenseInfo
import com.sonora.music.core.model.VocalType
import com.sonora.music.core.network.CatalogApiClient
import com.sonora.music.core.network.CatalogApiException
import com.sonora.music.core.platform.currentTimeMillis
import com.sonora.music.core.storage.LocalDatabase
import com.sonora.music.core.storage.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class CatalogRepository(
    private val catalogApiClient: CatalogApiClient,
    private val database: LocalDatabase,
    private val settingsStore: SettingsStore,
    private val libraryRepository: LibraryRepository,
    private val syncCoordinator: suspend () -> Result<Unit> = { Result.success(Unit) },
) {
    private data class CacheEntry<T>(
        val value: T,
        val expiresAtMs: Long,
    )

    private val cacheMutex = Mutex()
    private var cachedSessionScope: String = ""
    private var providersCache: CacheEntry<List<OnlineProviderStatus>>? = null
    private val searchCache = LinkedHashMap<String, CacheEntry<CatalogTrackPage>>()
    private val trendingCache = LinkedHashMap<String, CacheEntry<CatalogTrackPage>>()
    private val collectionsSearchCache = LinkedHashMap<String, CacheEntry<CatalogCollectionPage>>()
    private val collectionItemsCache = LinkedHashMap<String, CacheEntry<ExternalCatalogCollection>>()
    private val trackDetailsCache = LinkedHashMap<String, CacheEntry<ExternalCatalogTrack>>()

    private val _providers = MutableStateFlow<List<OnlineProviderStatus>>(emptyList())
    val providers: StateFlow<List<OnlineProviderStatus>> = _providers.asStateFlow()

    suspend fun clearCache() {
        cacheMutex.withLock {
            clearCachesLocked()
        }
        _providers.value = emptyList()
    }

    suspend fun getProviders(forceRefresh: Boolean = false): Result<List<OnlineProviderStatus>> {
        val (serverUrl, token) = requireAuthenticatedSession().getOrElse { return Result.failure(it) }
        val now = currentTimeMillis()

        if (!forceRefresh) {
            val hit = cacheMutex.withLock {
                ensureSessionScopeLocked(serverUrl)
                providersCache?.takeIf { it.expiresAtMs > now }?.value
            }
            if (hit != null) {
                _providers.value = hit
                return Result.success(hit)
            }
        }

        return catalogApiClient.getProviders(serverUrl, token).map { list ->
            val mapped = list.map { it.toDomain() }
            cacheMutex.withLock {
                ensureSessionScopeLocked(serverUrl)
                providersCache = CacheEntry(mapped, now + PROVIDERS_TTL_MS)
            }
            _providers.value = mapped
            mapped
        }
    }

    suspend fun searchOnlineTracks(
        query: String,
        providers: List<String>? = null,
        limit: Int = 20,
        offset: Int = 0,
        forceRefresh: Boolean = false,
    ): Result<CatalogTrackPage> {
        val cleanQuery = query.trim()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        if (cleanQuery.isEmpty()) {
            return Result.success(
                CatalogTrackPage(
                    query = "",
                    limit = safeLimit,
                    offset = safeOffset,
                    providersQueried = emptyList(),
                    items = emptyList(),
                    tracks = emptyList(),
                    errors = emptyList(),
                ),
            )
        }

        val (serverUrl, token) = requireAuthenticatedSession().getOrElse { return Result.failure(it) }
        val normalizedProviders = normalizeProviderFilter(providers)
        val cacheKey = "${cleanQuery.lowercase()}|${normalizedProviders?.joinToString(",") ?: "all"}|$safeLimit|$safeOffset"
        val now = currentTimeMillis()

        if (!forceRefresh) {
            val hit = cacheMutex.withLock {
                ensureSessionScopeLocked(serverUrl)
                searchCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.value
            }
            if (hit != null) {
                return Result.success(reconcilePageWithLibrary(hit))
            }
        }

        return catalogApiClient.searchTracks(
            serverUrl = serverUrl,
            token = token,
            query = cleanQuery,
            providers = normalizedProviders,
            limit = safeLimit,
            offset = safeOffset,
        ).map { dto ->
            val items = dto.tracks.map { it.toDomain() }
            val page = CatalogTrackPage(
                query = dto.query,
                limit = dto.limit,
                offset = dto.offset,
                providersQueried = dto.providersQueried,
                items = items,
                tracks = items.map { toReconciledTrack(it) },
                errors = dto.errors.map { it.toDomain() },
                exactMatchFound = dto.exactMatchFound,
            )
            // Only cache clean or partially populated pages when at least one result succeeded or no transient errors
            if (page.items.isNotEmpty() || page.errors.isEmpty()) {
                cacheMutex.withLock {
                    ensureSessionScopeLocked(serverUrl)
                    putBounded(searchCache, cacheKey, CacheEntry(page, now + SEARCH_TTL_MS))
                }
            }
            page
        }
    }

    suspend fun searchCombined(
        query: String,
        includeLocal: Boolean = true,
        includeOnline: Boolean = true,
        providers: List<String>? = null,
        limit: Int = 20,
        offset: Int = 0,
    ): CombinedSearchResults {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return CombinedSearchResults(query = query)
        }

        val localResults = if (includeLocal) {
            SearchEngine.search(
                query = cleanQuery,
                tracks = libraryRepository.tracks.value,
                albums = libraryRepository.albums.value,
                artists = libraryRepository.artists.value,
                playlists = libraryRepository.playlists.value,
            )
        } else {
            SearchResults(query = cleanQuery)
        }

        if (!includeOnline) {
            return CombinedSearchResults(query = cleanQuery, local = localResults)
        }

        val session = settingsStore.loadSession()
        if (!session.isAuthenticated) {
            return CombinedSearchResults(
                query = cleanQuery,
                local = localResults,
                providerErrors = listOf(
                    CatalogProviderError(
                        provider = "catalog",
                        code = "UNAUTHENTICATED",
                        message = "Sign in to your Sonora server to search online music providers",
                    ),
                ),
            )
        }

        return searchOnlineTracks(
            query = cleanQuery,
            providers = providers,
            limit = limit,
            offset = offset,
        ).fold(
            onSuccess = { page ->
                val localExact = localResults.tracks.any { it.matchTier == SearchMatchTier.BEST_MATCH }
                CombinedSearchResults(
                    query = cleanQuery,
                    local = localResults,
                    onlineTracks = page.tracks,
                    onlineCatalogTracks = page.items,
                    providersQueried = page.providersQueried,
                    providerErrors = page.errors,
                    exactMatchFound = page.exactMatchFound || localExact,
                )
            },
            onFailure = { error ->
                val apiError = error as? CatalogApiException
                CombinedSearchResults(
                    query = cleanQuery,
                    local = localResults,
                    providerErrors = listOf(
                        CatalogProviderError(
                            provider = "catalog",
                            code = apiError?.errorCode ?: "UNAVAILABLE",
                            message = error.message ?: "Online catalog is currently unavailable",
                            retryAfterSeconds = apiError?.retryAfterSeconds,
                        ),
                    ),
                )
            },
        )
    }

    suspend fun getTrendingTracks(
        providers: List<String>? = null,
        genre: String? = null,
        limit: Int = 20,
        offset: Int = 0,
        forceRefresh: Boolean = false,
    ): Result<CatalogTrackPage> {
        val (serverUrl, token) = requireAuthenticatedSession().getOrElse { return Result.failure(it) }
        val normalizedProviders = normalizeProviderFilter(providers)
        val cleanGenre = genre?.trim()?.takeIf { it.isNotEmpty() }
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val cacheKey = "${normalizedProviders?.joinToString(",") ?: "all"}|${cleanGenre?.lowercase() ?: ""}|$safeLimit|$safeOffset"
        val now = currentTimeMillis()

        if (!forceRefresh) {
            val hit = cacheMutex.withLock {
                ensureSessionScopeLocked(serverUrl)
                trendingCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.value
            }
            if (hit != null) {
                return Result.success(reconcilePageWithLibrary(hit))
            }
        }

        return catalogApiClient.getTrendingTracks(
            serverUrl = serverUrl,
            token = token,
            providers = normalizedProviders,
            genre = cleanGenre,
            limit = safeLimit,
            offset = safeOffset,
        ).map { dto ->
            val items = dto.tracks.map { it.toDomain() }
            val page = CatalogTrackPage(
                genre = dto.genre,
                limit = dto.limit,
                offset = dto.offset,
                providersQueried = dto.providersQueried,
                items = items,
                tracks = items.map { toReconciledTrack(it) },
                errors = dto.errors.map { it.toDomain() },
            )
            if (page.items.isNotEmpty() || page.errors.isEmpty()) {
                cacheMutex.withLock {
                    ensureSessionScopeLocked(serverUrl)
                    putBounded(trendingCache, cacheKey, CacheEntry(page, now + TRENDING_TTL_MS))
                }
            }
            page
        }
    }

    suspend fun searchCollections(
        query: String,
        providers: List<String>? = null,
        limit: Int = 20,
        offset: Int = 0,
        forceRefresh: Boolean = false,
    ): Result<CatalogCollectionPage> {
        val cleanQuery = query.trim()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        if (cleanQuery.isEmpty()) {
            return Result.success(
                CatalogCollectionPage(
                    query = "",
                    limit = safeLimit,
                    offset = safeOffset,
                    providersQueried = emptyList(),
                    collections = emptyList(),
                    errors = emptyList(),
                ),
            )
        }

        val (serverUrl, token) = requireAuthenticatedSession().getOrElse { return Result.failure(it) }
        val normalizedProviders = normalizeProviderFilter(providers)
        val cacheKey = "${cleanQuery.lowercase()}|${normalizedProviders?.joinToString(",") ?: "all"}|$safeLimit|$safeOffset"
        val now = currentTimeMillis()

        if (!forceRefresh) {
            val hit = cacheMutex.withLock {
                ensureSessionScopeLocked(serverUrl)
                collectionsSearchCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.value
            }
            if (hit != null) return Result.success(hit)
        }

        return catalogApiClient.searchCollections(
            serverUrl = serverUrl,
            token = token,
            query = cleanQuery,
            providers = normalizedProviders,
            limit = safeLimit,
            offset = safeOffset,
        ).map { dto ->
            val page = CatalogCollectionPage(
                query = dto.query,
                limit = dto.limit,
                offset = dto.offset,
                providersQueried = dto.providersQueried,
                collections = dto.collections.map { it.toDomain() },
                errors = dto.errors.map { it.toDomain() },
            )
            if (page.collections.isNotEmpty() || page.errors.isEmpty()) {
                cacheMutex.withLock {
                    ensureSessionScopeLocked(serverUrl)
                    putBounded(collectionsSearchCache, cacheKey, CacheEntry(page, now + SEARCH_TTL_MS))
                }
            }
            page
        }
    }

    suspend fun getCollectionItems(
        provider: String,
        externalId: String,
        forceRefresh: Boolean = false,
    ): Result<ExternalCatalogCollection> {
        val (serverUrl, token) = requireAuthenticatedSession().getOrElse { return Result.failure(it) }
        val cleanProvider = provider.trim().lowercase()
        val cleanId = externalId.trim()
        val cacheKey = "$cleanProvider::$cleanId"
        val now = currentTimeMillis()

        if (!forceRefresh) {
            val hit = cacheMutex.withLock {
                ensureSessionScopeLocked(serverUrl)
                collectionItemsCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.value
            }
            if (hit != null) return Result.success(hit)
        }

        return catalogApiClient.getCollectionItems(serverUrl, token, cleanProvider, cleanId).map { dto ->
            val mapped = dto.toDomain()
            cacheMutex.withLock {
                ensureSessionScopeLocked(serverUrl)
                putBounded(collectionItemsCache, cacheKey, CacheEntry(mapped, now + METADATA_TTL_MS))
            }
            mapped
        }
    }

    suspend fun getTrackDetails(
        provider: String,
        externalId: String,
        forceRefresh: Boolean = false,
    ): Result<ExternalCatalogTrack> {
        val (serverUrl, token) = requireAuthenticatedSession().getOrElse { return Result.failure(it) }
        val cleanProvider = provider.trim().lowercase()
        val cleanId = externalId.trim()
        val cacheKey = "$cleanProvider::$cleanId"
        val now = currentTimeMillis()

        if (!forceRefresh) {
            val hit = cacheMutex.withLock {
                ensureSessionScopeLocked(serverUrl)
                trackDetailsCache[cacheKey]?.takeIf { it.expiresAtMs > now }?.value
            }
            if (hit != null) return Result.success(hit)
        }

        return catalogApiClient.getTrackDetails(serverUrl, token, cleanProvider, cleanId).map { dto ->
            val mapped = dto.toDomain()
            cacheMutex.withLock {
                ensureSessionScopeLocked(serverUrl)
                putBounded(trackDetailsCache, cacheKey, CacheEntry(mapped, now + METADATA_TTL_MS))
            }
            mapped
        }
    }

    /**
     * Always resolves a fresh playable stream URL from the Sonora backend right before playback.
     * Never persists expiring CDN URLs and strips any disallowed auth headers before passing to players.
     */
    suspend fun resolveStreamUrl(
        provider: String,
        externalId: String,
    ): Result<ResolvedStream> {
        val (serverUrl, token) = requireAuthenticatedSession().getOrElse { return Result.failure(it) }
        val expectedProvider = provider.trim().lowercase()
        val expectedExternalId = externalId.trim()
        return catalogApiClient.resolveStreamUrl(serverUrl, token, expectedProvider, expectedExternalId).mapCatching { dto ->
            val resolved = dto.toDomain()
            val url = resolved.streamUrl.trim()
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                throw IllegalStateException("Resolved stream URL has unsupported scheme")
            }
            if (!resolved.provider.equals(expectedProvider, ignoreCase = true)) {
                throw IllegalStateException(
                    "Stream verification failed: expected provider '$expectedProvider' but resolved '${resolved.provider}'",
                )
            }
            val exactIdMatch = resolved.externalId == expectedExternalId
            val singleItemArchiveMatch = expectedProvider == "internet_archive" &&
                !expectedExternalId.contains("::") &&
                resolved.externalId.startsWith("$expectedExternalId::")
            if (!exactIdMatch && !singleItemArchiveMatch) {
                throw IllegalStateException(
                    "Stream verification failed: expected track '$expectedExternalId' but resolved '${resolved.externalId}'",
                )
            }
            resolved.copy(
                streamUrl = url,
                requiredHeaders = sanitizeExternalStreamHeaders(resolved.requiredHeaders),
            )
        }
    }

    suspend fun resolvePlayableStream(track: Track): Result<ResolvedStream> {
        if (!track.isExternal) {
            return Result.failure(IllegalArgumentException("Track '${track.id}' is not an external catalog track"))
        }
        val provider = track.effectiveProviderId
            ?: return Result.failure(IllegalStateException("Missing music provider for track '${track.title}'"))
        val externalId = track.externalId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return Result.failure(IllegalStateException("Missing external track ID for '${track.title}'"))
        return resolveStreamUrl(provider, externalId)
    }

    /**
     * Persists an external track into the user's personal library via the backend save API,
     * upserts the canonical Track (with deterministic backend UUID) into local SQLite,
     * refreshes LibraryRepository, and optionally triggers synchronization.
     */
    suspend fun saveExternalTrack(
        provider: String,
        externalId: String,
        triggerSync: Boolean = false,
    ): Result<Track> {
        val (serverUrl, token) = requireAuthenticatedSession().getOrElse { return Result.failure(it) }
        return catalogApiClient.saveExternalTrack(serverUrl, token, provider, externalId).map { dto ->
            val existing = database.getTrackById(dto.id)
                ?: dto.provider?.let { p -> dto.externalId?.let { e -> database.getTrackByProviderAndExternalId(p, e) } }
            val canonicalTrack = dto.toCanonicalExternalTrack(existing)
            database.upsertTrack(canonicalTrack)
            libraryRepository.refreshFromDatabase()
            if (triggerSync) {
                runCatching { syncCoordinator() }
            }
            libraryRepository.tracks.value.firstOrNull { it.id == canonicalTrack.id } ?: canonicalTrack
        }
    }

    suspend fun ensureExternalTrackSaved(track: Track, triggerSync: Boolean = false): Result<Track> {
        if (!track.isExternal) return Result.success(track)
        val provider = track.effectiveProviderId
            ?: return Result.failure(IllegalStateException("Missing provider for '${track.title}'"))
        val externalId = track.externalId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return Result.failure(IllegalStateException("Missing external ID for '${track.title}'"))

        // If already saved locally with a canonical backend remoteId, return it immediately
        val existing = database.getTrackByProviderAndExternalId(provider, externalId)
        if (existing != null && !existing.remoteId.isNullOrBlank()) {
            return Result.success(libraryRepository.tracks.value.firstOrNull { it.id == existing.id } ?: existing)
        }
        return saveExternalTrack(provider, externalId, triggerSync = triggerSync)
    }

    suspend fun toggleLikeExternalTrack(track: Track): Result<Boolean> {
        val saved = ensureExternalTrackSaved(track).getOrElse { return Result.failure(it) }
        val liked = libraryRepository.toggleLike(saved.id)
        if (settingsStore.loadSession().autoSyncEnabled) {
            runCatching { syncCoordinator() }
        }
        return Result.success(liked)
    }

    suspend fun addExternalTrackToPlaylist(playlistId: String, track: Track): Result<Track> {
        val saved = ensureExternalTrackSaved(track).getOrElse { return Result.failure(it) }
        libraryRepository.addTrackToPlaylist(playlistId, saved.id)
        if (settingsStore.loadSession().autoSyncEnabled) {
            runCatching { syncCoordinator() }
        }
        return Result.success(saved)
    }

    private fun reconcilePageWithLibrary(page: CatalogTrackPage): CatalogTrackPage =
        page.copy(tracks = page.items.map { toReconciledTrack(it) })

    private fun toReconciledTrack(item: ExternalCatalogTrack): Track {
        val saved = database.getTrackByProviderAndExternalId(item.provider, item.externalId)
        val enrichedSaved = saved?.let { s ->
            libraryRepository.tracks.value.firstOrNull { it.id == s.id } ?: s
        }
        return item.toTrack(enrichedSaved)
    }

    private fun requireAuthenticatedSession(): Result<Pair<String, String>> {
        val session = settingsStore.loadSession()
        val serverUrl = session.serverUrl.trim().trimEnd('/')
        val token = session.accessToken?.trim()
        if (serverUrl.isEmpty() || token.isNullOrEmpty()) {
            return Result.failure(IllegalStateException("Sign in to your Sonora server to browse or stream online music"))
        }
        return Result.success(serverUrl to token)
    }

    private fun ensureSessionScopeLocked(serverUrl: String) {
        val scope = "${serverUrl.trim().trimEnd('/')}|${settingsStore.loadSession().userId.orEmpty()}"
        if (scope != cachedSessionScope) {
            clearCachesLocked()
            cachedSessionScope = scope
        }
    }

    private fun clearCachesLocked() {
        providersCache = null
        searchCache.clear()
        trendingCache.clear()
        collectionsSearchCache.clear()
        collectionItemsCache.clear()
        trackDetailsCache.clear()
    }

    private fun <T> putBounded(map: LinkedHashMap<String, CacheEntry<T>>, key: String, entry: CacheEntry<T>) {
        map.remove(key)
        map[key] = entry
        while (map.size > MAX_CACHE_ENTRIES) {
            val oldest = map.entries.firstOrNull()?.key ?: break
            map.remove(oldest)
        }
    }

    private fun normalizeProviderFilter(providers: List<String>?): List<String>? =
        providers
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.sorted()
            ?.takeIf { it.isNotEmpty() }

    companion object {
        private const val PROVIDERS_TTL_MS = 5L * 60L * 1000L
        private const val SEARCH_TTL_MS = 2L * 60L * 1000L
        private const val TRENDING_TTL_MS = 5L * 60L * 1000L
        private const val METADATA_TTL_MS = 5L * 60L * 1000L
        private const val MAX_CACHE_ENTRIES = 64

        private val DISALLOWED_EXTERNAL_HEADERS = setOf(
            "authorization",
            "cookie",
            "proxy-authorization",
            "host",
            "content-length",
        )

        fun sanitizeExternalStreamHeaders(headers: Map<String, String>): Map<String, String> =
            headers.entries
                .filter { (k, v) ->
                    val normalized = k.trim().lowercase()
                    normalized.isNotEmpty() &&
                        v.isNotBlank() &&
                        normalized !in DISALLOWED_EXTERNAL_HEADERS
                }
                .associate { (k, v) -> k.trim() to v.trim() }

        fun RemoteTrackDto.toCanonicalExternalTrack(existing: Track? = null): Track {
            val normalizedProvider = provider?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            val resolvedSource = AudioSourceType.fromProviderId(normalizedProvider)
                ?: AudioSourceType.fromStoredValue(sourceType, normalizedProvider)
            val artwork = externalArtworkUrl?.trim()?.takeIf { it.isNotEmpty() }
                ?: existing?.externalArtworkUrl
            return Track(
                id = id,
                remoteId = id,
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist.ifBlank { artist },
                genre = genre,
                trackNumber = trackNumber,
                year = year,
                durationMs = durationMs,
                format = AudioFormat.fromExtension(format),
                bitrateKbps = bitrateKbps,
                sampleRateHz = sampleRateHz,
                sourceType = resolvedSource,
                localUri = null,
                streamUrl = null,
                coverArtPath = artwork ?: existing?.coverArtPath,
                contentHash = null,
                fileSizeBytes = 0L,
                addedAt = if (addedAt > 0L) addedAt else existing?.addedAt ?: currentTimeMillis(),
                isLiked = existing?.isLiked ?: false,
                provider = normalizedProvider,
                externalId = externalId?.trim()?.takeIf { it.isNotEmpty() },
                externalArtworkUrl = artwork,
                externalPageUrl = externalPageUrl?.trim()?.takeIf { it.isNotEmpty() } ?: existing?.externalPageUrl,
                licenseInfo = licenseInfo?.trim()?.takeIf { it.isNotEmpty() } ?: existing?.licenseInfo,
            )
        }
    }
}

private fun ProviderStatusDto.toDomain(): OnlineProviderStatus = OnlineProviderStatus(
    id = id,
    displayName = displayName,
    enabled = enabled,
    requiresCredentials = requiresCredentials,
    supportsTrending = supportsTrending,
    supportsCollections = supportsCollections,
)

private fun LicenseInfoDto.toDomain(): TrackLicenseInfo = TrackLicenseInfo(
    name = name,
    url = url,
    attribution = attribution,
    downloadAllowed = downloadAllowed,
    commercialUseAllowed = commercialUseAllowed,
)

private fun ProviderErrorDto.toDomain(): CatalogProviderError = CatalogProviderError(
    provider = provider,
    code = code,
    message = message,
    retryAfterSeconds = retryAfterSeconds,
)

private fun ExternalTrackDto.toDomain(): ExternalCatalogTrack = ExternalCatalogTrack(
    provider = provider.trim().lowercase(),
    externalId = externalId.trim(),
    title = title,
    artist = artist,
    artistId = artistId,
    album = album,
    albumId = albumId,
    genre = genre,
    trackNumber = trackNumber,
    year = year,
    durationMs = durationMs,
    format = AudioFormat.fromExtension(format),
    bitrateKbps = bitrateKbps,
    artworkUrl = artworkUrl,
    pageUrl = pageUrl,
    requiresStreamResolution = requiresStreamResolution,
    isStreamable = isStreamable,
    isCollection = isCollection,
    recordingVersion = RecordingVersion.fromStoredValue(recordingVersion),
    vocalType = VocalType.fromStoredValue(vocalType),
    matchTier = SearchMatchTier.fromStoredValue(matchTier),
    relevanceScore = relevanceScore,
    matchReason = matchReason,
    license = license.toDomain(),
)

private fun ExternalCollectionDto.toDomain(): ExternalCatalogCollection = ExternalCatalogCollection(
    provider = provider.trim().lowercase(),
    externalId = externalId.trim(),
    title = title,
    artist = artist,
    description = description,
    year = year,
    artworkUrl = artworkUrl,
    pageUrl = pageUrl,
    license = license.toDomain(),
    tracks = tracks.map { it.toDomain() },
)

private fun ResolvedStreamDto.toDomain(): ResolvedStream {
    val formatFromMime = AudioFormat.fromMimeType(mimeType)
    val resolvedFormat = if (formatFromMime != AudioFormat.UNKNOWN) formatFromMime else AudioFormat.fromExtension(format)
    return ResolvedStream(
        provider = provider.trim().lowercase(),
        externalId = externalId.trim(),
        streamUrl = streamUrl,
        format = resolvedFormat,
        mimeType = mimeType,
        bitrateKbps = bitrateKbps,
        directCdn = directCdn,
        expiresAtEpochMs = expiresAtEpochMs,
        requiredHeaders = requiredHeaders,
        resolvedTitle = resolvedTitle,
        resolvedArtist = resolvedArtist,
        resolvedDurationMs = resolvedDurationMs,
        contentVerified = contentVerified,
    )
}
