package com.sonora.music.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AudioSourceType {
    LOCAL,
    REMOTE,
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
) {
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
