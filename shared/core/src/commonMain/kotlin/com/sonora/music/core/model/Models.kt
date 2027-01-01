package com.sonora.music.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AudioSourceType {
    LOCAL,
    PERSONAL_SERVER,
    AUDIUS,
    JAMENDO,
    INTERNET_ARCHIVE,

    @Deprecated("Use PERSONAL_SERVER", replaceWith = ReplaceWith("PERSONAL_SERVER"))
    REMOTE;

    val isLocal: Boolean
        get() = this == LOCAL

    @Suppress("DEPRECATION")
    val isPersonalServer: Boolean
        get() = this == PERSONAL_SERVER || this == REMOTE

    val isExternal: Boolean
        get() = this == AUDIUS || this == JAMENDO || this == INTERNET_ARCHIVE

    val isRemote: Boolean
        get() = this != LOCAL

    @Suppress("DEPRECATION")
    fun normalized(): AudioSourceType = if (this == REMOTE) PERSONAL_SERVER else this

    val providerId: String?
        get() = when (this) {
            AUDIUS -> MusicProviderId.AUDIUS.id
            JAMENDO -> MusicProviderId.JAMENDO.id
            INTERNET_ARCHIVE -> MusicProviderId.INTERNET_ARCHIVE.id
            else -> null
        }

    @Suppress("DEPRECATION")
    val displayLabel: String
        get() = when (this) {
            LOCAL -> "Device"
            PERSONAL_SERVER, REMOTE -> "Personal Server"
            AUDIUS -> "Audius"
            JAMENDO -> "Jamendo"
            INTERNET_ARCHIVE -> "Internet Archive"
        }

    companion object {
        fun fromProviderId(provider: String?): AudioSourceType? = when (provider?.trim()?.lowercase()) {
            "audius" -> AUDIUS
            "jamendo" -> JAMENDO
            "internet_archive", "internet-archive", "archive", "ia" -> INTERNET_ARCHIVE
            else -> null
        }

        fun fromStoredValue(raw: String?, provider: String? = null): AudioSourceType {
            fromProviderId(provider)?.let { return it }
            return when (raw?.trim()?.uppercase()) {
                "LOCAL" -> LOCAL
                "REMOTE", "PERSONAL_SERVER" -> PERSONAL_SERVER
                "AUDIUS" -> AUDIUS
                "JAMENDO" -> JAMENDO
                "INTERNET_ARCHIVE", "ARCHIVE", "IA" -> INTERNET_ARCHIVE
                else -> LOCAL
            }
        }
    }
}

@Serializable
enum class MusicProviderId(
    val id: String,
    val displayName: String,
) {
    AUDIUS("audius", "Audius"),
    JAMENDO("jamendo", "Jamendo"),
    INTERNET_ARCHIVE("internet_archive", "Internet Archive");

    fun toAudioSourceType(): AudioSourceType = when (this) {
        AUDIUS -> AudioSourceType.AUDIUS
        JAMENDO -> AudioSourceType.JAMENDO
        INTERNET_ARCHIVE -> AudioSourceType.INTERNET_ARCHIVE
    }

    companion object {
        fun fromId(raw: String?): MusicProviderId? = when (raw?.trim()?.lowercase()) {
            "audius" -> AUDIUS
            "jamendo" -> JAMENDO
            "internet_archive", "internet-archive", "archive", "ia" -> INTERNET_ARCHIVE
            else -> null
        }
    }
}

@Serializable
enum class AudioFormat {
    MP3,
    FLAC,
    WAV,
    OGG,
    M4A,
    OPUS,
    UNKNOWN;

    companion object {
        fun fromExtension(ext: String): AudioFormat = when (ext.lowercase().trimStart('.')) {
            "mp3" -> MP3
            "flac" -> FLAC
            "wav", "wave" -> WAV
            "ogg", "oga" -> OGG
            "m4a", "mp4", "aac" -> M4A
            "opus" -> OPUS
            else -> UNKNOWN
        }

        fun fromMimeType(mime: String?): AudioFormat = when {
            mime == null -> UNKNOWN
            mime.contains("mpeg", ignoreCase = true) || mime.contains("mp3", ignoreCase = true) -> MP3
            mime.contains("flac", ignoreCase = true) -> FLAC
            mime.contains("wav", ignoreCase = true) -> WAV
            mime.contains("ogg", ignoreCase = true) -> OGG
            mime.contains("mp4", ignoreCase = true) || mime.contains("aac", ignoreCase = true) -> M4A
            mime.contains("opus", ignoreCase = true) -> OPUS
            else -> UNKNOWN
        }
    }
}

@Serializable
enum class RecordingVersion(val displayLabel: String?) {
    ORIGINAL(null),
    COVER("Cover"),
    REMIX("Remix"),
    INSTRUMENTAL("Instrumental"),
    KARAOKE("Karaoke"),
    LIVE("Live"),
    ACOUSTIC("Acoustic"),
    EXTENDED("Extended"),
    UNKNOWN(null);

    val isVariant: Boolean
        get() = this != ORIGINAL && this != UNKNOWN

    companion object {
        fun fromStoredValue(raw: String?): RecordingVersion =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

@Serializable
enum class VocalType {
    VOCAL,
    INSTRUMENTAL,
    UNKNOWN;

    companion object {
        fun fromStoredValue(raw: String?): VocalType =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

@Serializable
enum class SearchMatchTier {
    BEST_MATCH,
    OTHER_VERSION,
    SIMILAR;

    companion object {
        fun fromStoredValue(raw: String?): SearchMatchTier =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SIMILAR
    }
}

@Serializable
data class Track(
    val id: String,
    val remoteId: String? = null,
    val title: String,
    val artist: String = "Unknown Artist",
    val album: String = "Unknown Album",
    val albumArtist: String = artist,
    val genre: String = "",
    val trackNumber: Int = 0,
    val year: Int = 0,
    val durationMs: Long = 0L,
    val format: AudioFormat = AudioFormat.MP3,
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 44100,
    val sourceType: AudioSourceType = AudioSourceType.LOCAL,
    val localUri: String? = null,
    val streamUrl: String? = null,
    val coverArtPath: String? = null,
    val contentHash: String? = null,
    val fileSizeBytes: Long = 0L,
    val addedAt: Long = 0L,
    val isLiked: Boolean = false,
    val provider: String? = null,
    val externalId: String? = null,
    val externalArtworkUrl: String? = null,
    val externalPageUrl: String? = null,
    val licenseInfo: String? = null,
    val recordingVersion: RecordingVersion = RecordingVersion.UNKNOWN,
    val vocalType: VocalType = VocalType.UNKNOWN,
    val matchTier: SearchMatchTier = SearchMatchTier.SIMILAR,
    val relevanceScore: Double = 0.0,
    val matchReason: String? = null,
    val isCollectionItem: Boolean = false,
) {
    val isExternal: Boolean
        get() = sourceType.isExternal || (!provider.isNullOrBlank() && !externalId.isNullOrBlank())

    val isLocal: Boolean
        get() = sourceType.isLocal && !isExternal

    val isPersonalServer: Boolean
        get() = sourceType.isPersonalServer && !isExternal

    val effectiveProviderId: String?
        get() = provider?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: sourceType.providerId

    val effectiveArtworkUrlOrPath: String?
        get() = coverArtPath?.takeIf { it.isNotBlank() } ?: externalArtworkUrl?.takeIf { it.isNotBlank() }

    val qualityLabel: String
        get() = buildString {
            append(format.name)
            if (bitrateKbps > 0) {
                append(" · ")
                append(bitrateKbps)
                append(" kbps")
            } else if (format == AudioFormat.FLAC || format == AudioFormat.WAV) {
                append(" · Lossless")
            }
        }
}

data class Album(
    val id: String,
    val title: String,
    val artist: String,
    val year: Int,
    val coverArtPath: String?,
    val tracks: List<Track>,
) {
    val trackCount: Int get() = tracks.size
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
}

data class Artist(
    val id: String,
    val name: String,
    val coverArtPath: String?,
    val albumCount: Int,
    val tracks: List<Track>,
) {
    val trackCount: Int get() = tracks.size
}

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val description: String = "",
    val trackIds: List<String> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
) {
    val isDeleted: Boolean get() = deletedAt != null
}

@Serializable
data class LikedTrackRecord(
    val trackId: String,
    val likedAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
) {
    val isActive: Boolean get() = deletedAt == null
}

@Serializable
data class PlaybackHistoryItem(
    val id: String,
    val trackId: String,
    val playedAt: Long,
)

@Serializable
enum class RepeatMode {
    OFF,
    ALL,
    ONE;

    fun next(): RepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

@Serializable
data class PersistedPlaybackState(
    val currentTrackId: String? = null,
    val queueTrackIds: List<String> = emptyList(),
    val positionMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val volume: Float = 0.85f,
    val updatedAt: Long = 0L,
    val deviceId: String = "",
)

data class PlaybackSnapshot(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val volume: Float = 0.85f,
    val isMuted: Boolean = false,
    val error: String? = null,
) {
    val progress: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    val upNext: List<Track>
        get() = if (currentIndex in queue.indices && currentIndex + 1 < queue.size) {
            queue.subList(currentIndex + 1, queue.size)
        } else {
            emptyList()
        }
}

@Serializable
data class UserSession(
    val serverUrl: String = "http://192.168.1.100:8080",
    val accessToken: String? = null,
    val userId: String? = null,
    val username: String? = null,
    val email: String? = null,
    val deviceId: String = "",
    val lastSyncedAt: Long = 0L,
    val autoSyncEnabled: Boolean = true,
) {
    val isAuthenticated: Boolean get() = !accessToken.isNullOrBlank()
}

enum class SyncStatus {
    IDLE,
    SYNCING,
    SUCCESS,
    ERROR,
}

data class SyncSummary(
    val status: SyncStatus = SyncStatus.IDLE,
    val lastSyncedAt: Long = 0L,
    val message: String = "",
    val syncedTracks: Int = 0,
    val syncedPlaylists: Int = 0,
    val syncedLikes: Int = 0,
)

enum class LibrarySortOrder(val label: String) {
    RECENTLY_ADDED("Recently Added"),
    TITLE("Title"),
    ARTIST("Artist"),
    ALBUM("Album"),
    DURATION("Duration"),
}

data class SearchResults(
    val query: String = "",
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
) {
    val isEmpty: Boolean
        get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
}

data class OnlineProviderStatus(
    val id: String,
    val displayName: String,
    val enabled: Boolean,
    val requiresCredentials: Boolean,
    val supportsTrending: Boolean,
    val supportsCollections: Boolean,
)

data class TrackLicenseInfo(
    val name: String = "",
    val url: String? = null,
    val attribution: String = "",
    val downloadAllowed: Boolean = false,
    val commercialUseAllowed: Boolean? = null,
) {
    fun formattedSummary(): String? {
        val parts = buildList {
            name.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            attribution.trim().takeIf { it.isNotEmpty() }?.let { add(it) }
            url?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        return parts.joinToString(" | ").takeIf { it.isNotBlank() }
    }
}

data class CatalogProviderError(
    val provider: String,
    val code: String,
    val message: String,
    val retryAfterSeconds: Long? = null,
)

data class ExternalCatalogTrack(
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
    val format: AudioFormat = AudioFormat.MP3,
    val bitrateKbps: Int = 0,
    val artworkUrl: String? = null,
    val pageUrl: String? = null,
    val requiresStreamResolution: Boolean = true,
    val isStreamable: Boolean = true,
    val isCollection: Boolean = false,
    val recordingVersion: RecordingVersion = RecordingVersion.UNKNOWN,
    val vocalType: VocalType = VocalType.UNKNOWN,
    val matchTier: SearchMatchTier = SearchMatchTier.SIMILAR,
    val relevanceScore: Double = 0.0,
    val matchReason: String? = null,
    val license: TrackLicenseInfo = TrackLicenseInfo(),
) {
    fun previewTrackId(): String = "ext:${provider.trim().lowercase()}:${externalId.trim()}"

    fun toTrack(savedTrack: Track? = null): Track {
        val normalizedProvider = provider.trim().lowercase()
        val resolvedSource = AudioSourceType.fromProviderId(normalizedProvider) ?: AudioSourceType.PERSONAL_SERVER
        val resolvedArtwork = artworkUrl?.takeIf { it.isNotBlank() } ?: savedTrack?.externalArtworkUrl
        return Track(
            id = savedTrack?.id ?: previewTrackId(),
            remoteId = savedTrack?.remoteId,
            title = title.ifBlank { savedTrack?.title ?: externalId },
            artist = artist.ifBlank { savedTrack?.artist ?: "Unknown Artist" },
            album = album.ifBlank { savedTrack?.album ?: resolvedSource.displayLabel },
            albumArtist = artist.ifBlank { savedTrack?.albumArtist ?: "Unknown Artist" },
            genre = genre.ifBlank { savedTrack?.genre.orEmpty() },
            trackNumber = if (trackNumber > 0) trackNumber else savedTrack?.trackNumber ?: 0,
            year = if (year > 0) year else savedTrack?.year ?: 0,
            durationMs = if (durationMs > 0L) durationMs else savedTrack?.durationMs ?: 0L,
            format = format,
            bitrateKbps = if (bitrateKbps > 0) bitrateKbps else savedTrack?.bitrateKbps ?: 0,
            sampleRateHz = savedTrack?.sampleRateHz ?: 44100,
            sourceType = resolvedSource,
            localUri = null,
            streamUrl = null,
            coverArtPath = resolvedArtwork ?: savedTrack?.coverArtPath,
            contentHash = null,
            fileSizeBytes = 0L,
            addedAt = savedTrack?.addedAt ?: 0L,
            isLiked = savedTrack?.isLiked ?: false,
            provider = normalizedProvider,
            externalId = externalId,
            externalArtworkUrl = resolvedArtwork,
            externalPageUrl = pageUrl?.takeIf { it.isNotBlank() } ?: savedTrack?.externalPageUrl,
            licenseInfo = license.formattedSummary() ?: savedTrack?.licenseInfo,
            recordingVersion = recordingVersion,
            vocalType = vocalType,
            matchTier = matchTier,
            relevanceScore = relevanceScore,
            matchReason = matchReason,
            isCollectionItem = isCollection,
        )
    }
}

data class ExternalCatalogCollection(
    val provider: String,
    val externalId: String,
    val title: String,
    val artist: String,
    val description: String = "",
    val year: Int = 0,
    val artworkUrl: String? = null,
    val pageUrl: String? = null,
    val license: TrackLicenseInfo = TrackLicenseInfo(),
    val tracks: List<ExternalCatalogTrack> = emptyList(),
)

data class ResolvedStream(
    val provider: String,
    val externalId: String,
    val streamUrl: String,
    val format: AudioFormat = AudioFormat.MP3,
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

data class CatalogTrackPage(
    val query: String? = null,
    val genre: String? = null,
    val limit: Int,
    val offset: Int,
    val providersQueried: List<String>,
    val items: List<ExternalCatalogTrack>,
    val tracks: List<Track>,
    val errors: List<CatalogProviderError> = emptyList(),
    val exactMatchFound: Boolean = false,
)

data class CatalogCollectionPage(
    val query: String,
    val limit: Int,
    val offset: Int,
    val providersQueried: List<String>,
    val collections: List<ExternalCatalogCollection>,
    val errors: List<CatalogProviderError> = emptyList(),
)

data class CombinedSearchResults(
    val query: String,
    val local: SearchResults = SearchResults(query = query),
    val onlineTracks: List<Track> = emptyList(),
    val onlineCatalogTracks: List<ExternalCatalogTrack> = emptyList(),
    val providersQueried: List<String> = emptyList(),
    val providerErrors: List<CatalogProviderError> = emptyList(),
    val exactMatchFound: Boolean = false,
) {
    val allTracks: List<Track>
        get() {
            val seenIds = LinkedHashSet<String>()
            val seenExternalKeys = LinkedHashSet<Pair<String, String>>()
            val merged = mutableListOf<Track>()
            for (track in local.tracks) {
                if (seenIds.add(track.id)) {
                    val prov = track.effectiveProviderId
                    val extId = track.externalId
                    if (prov != null && !extId.isNullOrBlank()) {
                        seenExternalKeys.add(prov to extId)
                    }
                    merged.add(track)
                }
            }
            for (track in onlineTracks) {
                val prov = track.effectiveProviderId
                val extId = track.externalId
                val extKey = if (prov != null && !extId.isNullOrBlank()) prov to extId else null
                if (extKey != null && extKey in seenExternalKeys) continue
                if (seenIds.add(track.id)) {
                    if (extKey != null) seenExternalKeys.add(extKey)
                    merged.add(track)
                }
            }
            return merged
        }

    val isEmpty: Boolean
        get() = local.isEmpty && onlineTracks.isEmpty()
}
