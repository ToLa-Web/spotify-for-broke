package com.sonora.music.backend.service

import com.sonora.music.backend.domain.TrackEntity
import com.sonora.music.backend.domain.TrackSourceType
import com.sonora.music.backend.provider.CatalogCollectionsResponseDto
import com.sonora.music.backend.provider.CatalogRelevanceRanker
import com.sonora.music.backend.provider.CatalogSearchResponseDto
import com.sonora.music.backend.provider.CatalogTrendingResponseDto
import com.sonora.music.backend.provider.ExternalCollectionDto
import com.sonora.music.backend.provider.ExternalTrackDto
import com.sonora.music.backend.provider.LicenseInfoDto
import com.sonora.music.backend.provider.MusicProvider
import com.sonora.music.backend.provider.MusicProviderClient
import com.sonora.music.backend.provider.ProviderErrorDto
import com.sonora.music.backend.provider.ProviderException
import com.sonora.music.backend.provider.ProviderNotFoundException
import com.sonora.music.backend.provider.ProviderStatusDto
import com.sonora.music.backend.provider.ProviderUnavailableException
import com.sonora.music.backend.provider.ResolvedStreamDto
import com.sonora.music.backend.repository.TrackRepository
import jakarta.annotation.PreDestroy
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

data class SaveExternalTrackResult(
    val track: TrackDto,
    val created: Boolean,
)

@Service
class CatalogService @Autowired constructor(
    private val providerClients: List<MusicProviderClient>,
    private val trackRepository: TrackRepository?,
    private val mediaLibraryService: MediaLibraryService?,
) {
    constructor(providerClients: List<MusicProviderClient>) : this(providerClients, null, null)

    private fun clientFor(provider: MusicProvider): MusicProviderClient? =
        providerClients.firstOrNull { it.provider == provider }

    private val executor = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "sonora-catalog-worker").apply { isDaemon = true }
    }

    @PreDestroy
    fun shutdown() {
        executor.shutdownNow()
    }

    fun listProviders(): List<ProviderStatusDto> =
        MusicProvider.entries.mapNotNull { clientFor(it) }.map { client ->
            ProviderStatusDto(
                id = client.provider.id,
                displayName = client.provider.displayName,
                enabled = client.isEnabled(),
                requiresCredentials = client.requiresCredentials,
                supportsTrending = client.supportsTrending,
                supportsCollections = client.supportsCollections,
            )
        }

    fun searchTracks(
        query: String,
        requestedProviders: List<String>? = null,
        limit: Int = 20,
        offset: Int = 0,
    ): CatalogSearchResponseDto {
        val cleanQuery = query.trim()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val (clients, selectionErrors) = resolveClients(requestedProviders)

        if (cleanQuery.isEmpty() || clients.isEmpty()) {
            return CatalogSearchResponseDto(
                query = cleanQuery,
                limit = safeLimit,
                offset = safeOffset,
                providersQueried = clients.map { it.provider.id },
                tracks = emptyList(),
                errors = selectionErrors,
            )
        }

        val perProviderLimit = if (safeOffset == 0) safeLimit.coerceIn(15, 30) else safeLimit
        val (resultsByProvider, errors) = fanOut(clients) { client ->
            client.searchTracks(cleanQuery, perProviderLimit, safeOffset)
        }

        val allCandidates = resultsByProvider.flatten()
        val ranked = CatalogRelevanceRanker.rankAndFilter(
            rawQuery = cleanQuery,
            candidates = allCandidates,
            maxResults = safeLimit * clients.size,
        )
        return CatalogSearchResponseDto(
            query = cleanQuery,
            limit = safeLimit,
            offset = safeOffset,
            providersQueried = clients.map { it.provider.id },
            tracks = ranked.tracks,
            errors = selectionErrors + errors,
            exactMatchFound = ranked.exactMatchFound,
        )
    }

    fun getTrendingTracks(
        requestedProviders: List<String>? = null,
        genre: String? = null,
        limit: Int = 20,
        offset: Int = 0,
    ): CatalogTrendingResponseDto {
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val (clients, selectionErrors) = resolveClients(requestedProviders)
        val trendingClients = clients.filter { it.supportsTrending }

        val (resultsByProvider, errors) = fanOut(trendingClients) { client ->
            client.getTrendingTracks(genre, safeLimit, safeOffset)
        }

        val merged = interleave(resultsByProvider, safeLimit * trendingClients.size.coerceAtLeast(1))
        return CatalogTrendingResponseDto(
            genre = genre?.trim()?.takeIf { it.isNotEmpty() },
            limit = safeLimit,
            offset = safeOffset,
            providersQueried = trendingClients.map { it.provider.id },
            tracks = merged,
            errors = selectionErrors + errors,
        )
    }

    fun searchCollections(
        query: String,
        requestedProviders: List<String>? = null,
        limit: Int = 20,
        offset: Int = 0,
    ): CatalogCollectionsResponseDto {
        val cleanQuery = query.trim()
        val safeLimit = limit.coerceIn(1, 50)
        val safeOffset = offset.coerceAtLeast(0)
        val (clients, selectionErrors) = resolveClients(requestedProviders)
        val collectionClients = clients.filter { it.supportsCollections }

        if (cleanQuery.isEmpty() || collectionClients.isEmpty()) {
            return CatalogCollectionsResponseDto(
                query = cleanQuery,
                limit = safeLimit,
                offset = safeOffset,
                providersQueried = collectionClients.map { it.provider.id },
                collections = emptyList(),
                errors = selectionErrors,
            )
        }

        val (resultsByProvider, errors) = fanOut(collectionClients) { client ->
            client.searchCollections(cleanQuery, safeLimit, safeOffset)
        }

        val merged = interleave(resultsByProvider, safeLimit * collectionClients.size)
        return CatalogCollectionsResponseDto(
            query = cleanQuery,
            limit = safeLimit,
            offset = safeOffset,
            providersQueried = collectionClients.map { it.provider.id },
            collections = merged,
            errors = selectionErrors + errors,
        )
    }

    fun getTrackDetails(providerId: String, externalId: String): ExternalTrackDto {
        val client = requireEnabledClient(providerId)
        return client.getTrackDetails(externalId)
            ?: throw ProviderNotFoundException(client.provider, "Track '$externalId' not found on ${client.provider.displayName}")
    }

    fun getCollectionItems(providerId: String, externalId: String): ExternalCollectionDto {
        val client = requireEnabledClient(providerId)
        if (!client.supportsCollections) {
            throw ProviderNotFoundException(client.provider, "${client.provider.displayName} does not support collection items")
        }
        return client.getCollectionItems(externalId)
            ?: throw ProviderNotFoundException(client.provider, "Collection '$externalId' not found on ${client.provider.displayName}")
    }

    fun resolveStreamUrl(providerId: String, externalId: String): ResolvedStreamDto {
        val client = requireEnabledClient(providerId)
        val resolved = client.resolveStreamUrl(externalId)
        if (!resolved.provider.equals(client.provider.id, ignoreCase = true)) {
            throw ProviderUnavailableException(
                client.provider,
                "Resolved stream provider mismatch: expected '${client.provider.id}', got '${resolved.provider}'",
            )
        }
        return resolved
    }

    /**
     * Validates an external track against its upstream provider and saves it idempotently
     * into the authenticated user's personal library without downloading audio or persisting
     * temporary CDN stream URLs.
     */
    fun saveExternalTrack(ownerId: String, providerId: String, externalId: String): SaveExternalTrackResult {
        val repo = trackRepository ?: error("TrackRepository is not wired")
        val library = mediaLibraryService ?: error("MediaLibraryService is not wired")
        val cleanExternalId = externalId.trim()
        if (cleanExternalId.isEmpty()) {
            throw IllegalArgumentException("externalId must not be blank")
        }

        val client = requireEnabledClient(providerId)
        val canonicalProvider = client.provider.id

        // Idempotent fast-path if already saved by this user under this externalId
        repo.findByOwnerIdAndProviderAndExternalId(ownerId, canonicalProvider, cleanExternalId)?.let { existing ->
            return SaveExternalTrackResult(track = library.toTrackDto(existing), created = false)
        }

        // Retrieve authoritative metadata directly from the upstream provider (never trust client metadata)
        val externalTrack = client.getTrackDetails(cleanExternalId)
            ?: throw ProviderNotFoundException(
                client.provider,
                "Track '$cleanExternalId' not found on ${client.provider.displayName}",
            )

        if (!externalTrack.isStreamable) {
            throw ProviderUnavailableException(
                client.provider,
                "Track '${externalTrack.externalId}' is not streamable on ${client.provider.displayName}",
            )
        }

        val resolvedExternalId = externalTrack.externalId.trim().take(512)
        if (resolvedExternalId.isEmpty()) {
            throw ProviderUnavailableException(client.provider, "Provider returned an empty external track ID")
        }

        // Secondary idempotency check in case item-level ID resolved to canonical track-level ID (e.g. Internet Archive)
        if (resolvedExternalId != cleanExternalId) {
            repo.findByOwnerIdAndProviderAndExternalId(ownerId, canonicalProvider, resolvedExternalId)?.let { existing ->
                return SaveExternalTrackResult(track = library.toTrackDto(existing), created = false)
            }
        }

        val now = System.currentTimeMillis()
        val artist = externalTrack.artist.trim().ifEmpty { "Unknown Artist" }.take(255)
        val album = externalTrack.album.trim().ifEmpty { client.provider.displayName }.take(255)
        val entity = TrackEntity(
            id = deterministicExternalTrackId(ownerId, canonicalProvider, resolvedExternalId),
            ownerId = ownerId,
            title = externalTrack.title.trim().ifEmpty { resolvedExternalId }.take(255),
            artist = artist,
            album = album,
            albumArtist = artist,
            genre = externalTrack.genre.trim().take(128),
            trackNumber = externalTrack.trackNumber.coerceAtLeast(0),
            releaseYear = externalTrack.year.coerceAtLeast(0),
            durationMs = externalTrack.durationMs.coerceAtLeast(0L),
            format = externalTrack.format.trim().uppercase().ifEmpty { "MP3" }.take(16),
            bitrateKbps = externalTrack.bitrateKbps.coerceAtLeast(0),
            sampleRateHz = 44100,
            filePath = null,
            fileSizeBytes = 0L,
            contentHash = null,
            coverArtPath = null,
            sourceType = TrackSourceType.EXTERNAL,
            provider = canonicalProvider,
            externalId = resolvedExternalId,
            externalArtworkUrl = externalTrack.artworkUrl?.trim()?.takeIf { it.startsWith("http") }?.take(2048),
            externalPageUrl = externalTrack.pageUrl?.trim()?.takeIf { it.startsWith("http") }?.take(1024),
            licenseInfo = formatLicenseInfo(externalTrack.license),
            addedAt = now,
            updatedAt = now,
        )

        return try {
            val saved = repo.saveAndFlush(entity)
            SaveExternalTrackResult(track = library.toTrackDto(saved), created = true)
        } catch (ex: DataIntegrityViolationException) {
            val existing = repo.findByOwnerIdAndProviderAndExternalId(ownerId, canonicalProvider, resolvedExternalId)
                ?: throw ex
            SaveExternalTrackResult(track = library.toTrackDto(existing), created = false)
        }
    }

    private fun deterministicExternalTrackId(ownerId: String, provider: String, externalId: String): String {
        val seed = "sonora:ext:$ownerId:$provider:$externalId"
        return UUID.nameUUIDFromBytes(seed.toByteArray(StandardCharsets.UTF_8)).toString()
    }

    private fun formatLicenseInfo(license: LicenseInfoDto): String? {
        val parts = buildList {
            license.name.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            license.attribution.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            license.url?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        return parts.joinToString(" | ").takeIf { it.isNotBlank() }?.take(1000)
    }

    private fun requireEnabledClient(providerId: String): MusicProviderClient {
        val provider = MusicProvider.fromId(providerId)
            ?: throw IllegalArgumentException("Unknown music provider: '$providerId'")
        val client = clientFor(provider)
            ?: throw ProviderUnavailableException(provider, "${provider.displayName} client is not registered")
        if (!client.isEnabled()) {
            throw ProviderUnavailableException(provider, "${provider.displayName} is not configured on this server")
        }
        return client
    }

    private fun resolveClients(requestedProviders: List<String>?): Pair<List<MusicProviderClient>, List<ProviderErrorDto>> {
        val errors = mutableListOf<ProviderErrorDto>()
        val selected = if (requestedProviders.isNullOrEmpty()) {
            MusicProvider.entries.mapNotNull { clientFor(it) }.filter { it.isEnabled() }
        } else {
            val resolved = LinkedHashSet<MusicProviderClient>()
            for (raw in requestedProviders) {
                val p = MusicProvider.fromId(raw)
                if (p == null) {
                    errors.add(ProviderErrorDto(raw.trim(), "UNKNOWN_PROVIDER", "Unknown provider '$raw'"))
                    continue
                }
                val client = clientFor(p)
                if (client == null || !client.isEnabled()) {
                    errors.add(ProviderErrorDto(p.id, "NOT_CONFIGURED", "${p.displayName} is not configured"))
                    continue
                }
                resolved.add(client)
            }
            resolved.toList()
        }
        return selected to errors
    }

    private fun <T> fanOut(
        clients: List<MusicProviderClient>,
        action: (MusicProviderClient) -> List<T>,
    ): Pair<List<List<T>>, List<ProviderErrorDto>> {
        if (clients.isEmpty()) return emptyList<List<T>>() to emptyList()
        val futures = clients.map { client ->
            client to executor.submit(Callable { action(client) })
        }

        val successes = mutableListOf<List<T>>()
        val errors = mutableListOf<ProviderErrorDto>()

        for ((client, future) in futures) {
            try {
                successes.add(future.get(PER_PROVIDER_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            } catch (_: TimeoutException) {
                future.cancel(true)
                errors.add(
                    ProviderErrorDto(
                        provider = client.provider.id,
                        code = "TIMEOUT",
                        message = "${client.provider.displayName} timed out after ${PER_PROVIDER_TIMEOUT_SECONDS}s",
                    ),
                )
            } catch (ex: Exception) {
                val cause = ex.cause ?: ex
                if (cause is ProviderException) {
                    errors.add(
                        ProviderErrorDto(
                            provider = cause.provider.id,
                            code = cause.errorCode,
                            message = cause.message,
                            retryAfterSeconds = cause.retryAfterSeconds,
                        ),
                    )
                } else {
                    errors.add(
                        ProviderErrorDto(
                            provider = client.provider.id,
                            code = "UNAVAILABLE",
                            message = "${client.provider.displayName} request failed",
                        ),
                    )
                }
            }
        }
        return successes to errors
    }

    private fun <T> interleave(lists: List<List<T>>, maxTotal: Int): List<T> {
        if (lists.isEmpty()) return emptyList()
        val result = ArrayList<T>()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in lists) {
                if (i < list.size) {
                    result.add(list[i])
                    if (result.size >= maxTotal) return result
                }
            }
        }
        return result
    }

    companion object {
        private const val PER_PROVIDER_TIMEOUT_SECONDS = 12L
    }
}
