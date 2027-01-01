package com.sonora.music.backend.domain

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table

enum class TrackSourceType {
    LOCAL,
    EXTERNAL,
}

@Entity
@Table(name = "users")
class UserEntity(
    @Id
    @Column(length = 64)
    var id: String,

    @Column(nullable = false, unique = true, length = 64)
    var username: String,

    @Column(nullable = false, unique = true, length = 160)
    var email: String,

    @Column(name = "password_hash", nullable = false, length = 120)
    var passwordHash: String,

    @Column(nullable = false, length = 32)
    var role: String = "USER",

    @Column(name = "created_at", nullable = false)
    var createdAt: Long,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Long,
)

@Entity
@Table(name = "tracks")
class TrackEntity(
    @Id
    @Column(length = 64)
    var id: String,

    @Column(name = "owner_id", nullable = false, length = 64)
    var ownerId: String,

    @Column(nullable = false, length = 255)
    var title: String,

    @Column(nullable = false, length = 255)
    var artist: String,

    @Column(nullable = false, length = 255)
    var album: String,

    @Column(name = "album_artist", nullable = false, length = 255)
    var albumArtist: String,

    @Column(nullable = false, length = 128)
    var genre: String = "",

    @Column(name = "track_number", nullable = false)
    var trackNumber: Int = 0,

    @Column(name = "release_year", nullable = false)
    var releaseYear: Int = 0,

    @Column(name = "duration_ms", nullable = false)
    var durationMs: Long = 0L,

    @Column(nullable = false, length = 16)
    var format: String = "MP3",

    @Column(name = "bitrate_kbps", nullable = false)
    var bitrateKbps: Int = 0,

    @Column(name = "sample_rate_hz", nullable = false)
    var sampleRateHz: Int = 44100,

    @Column(name = "file_path", nullable = true, length = 1024)
    var filePath: String? = null,

    @Column(name = "file_size_bytes", nullable = false)
    var fileSizeBytes: Long = 0L,

    @Column(name = "content_hash", length = 128)
    var contentHash: String? = null,

    @Column(name = "cover_art_path", length = 1024)
    var coverArtPath: String? = null,

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 16)
    var sourceType: TrackSourceType = TrackSourceType.LOCAL,

    @Column(name = "provider", length = 32)
    var provider: String? = null,

    @Column(name = "external_id", length = 512)
    var externalId: String? = null,

    @Column(name = "external_artwork_url", length = 2048)
    var externalArtworkUrl: String? = null,

    @Column(name = "external_page_url", length = 1024)
    var externalPageUrl: String? = null,

    @Column(name = "license_info", length = 1000)
    var licenseInfo: String? = null,

    @Column(name = "added_at", nullable = false)
    var addedAt: Long,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Long,
)

@Entity
@Table(name = "playlists")
class PlaylistEntity(
    @Id
    @Column(length = 64)
    var id: String,

    @Column(name = "owner_id", nullable = false, length = 64)
    var ownerId: String,

    @Column(nullable = false, length = 255)
    var name: String,

    @Column(nullable = false, length = 1000)
    var description: String = "",

    @Column(name = "track_ids_json", nullable = false, columnDefinition = "TEXT")
    var trackIdsJson: String = "[]",

    @Column(name = "created_at", nullable = false)
    var createdAt: Long,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Long,

    @Column(name = "deleted_at")
    var deletedAt: Long? = null,
)

@Entity
@Table(name = "liked_tracks")
class LikedTrackEntity(
    @Id
    @Column(length = 140)
    var id: String,

    @Column(name = "user_id", nullable = false, length = 64)
    var userId: String,

    @Column(name = "track_id", nullable = false, length = 64)
    var trackId: String,

    @Column(name = "liked_at", nullable = false)
    var likedAt: Long,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Long,

    @Column(name = "deleted_at")
    var deletedAt: Long? = null,
)

@Entity
@Table(name = "playback_history")
class PlaybackHistoryEntity(
    @Id
    @Column(length = 64)
    var id: String,

    @Column(name = "user_id", nullable = false, length = 64)
    var userId: String,

    @Column(name = "track_id", nullable = false, length = 64)
    var trackId: String,

    @Column(name = "played_at", nullable = false)
    var playedAt: Long,
)

@Entity
@Table(name = "playback_state")
class PlaybackStateEntity(
    @Id
    @Column(name = "user_id", length = 64)
    var userId: String,

    @Column(name = "current_track_id", length = 64)
    var currentTrackId: String? = null,

    @Column(name = "queue_track_ids_json", nullable = false, columnDefinition = "TEXT")
    var queueTrackIdsJson: String = "[]",

    @Column(name = "position_ms", nullable = false)
    var positionMs: Long = 0L,

    @Column(name = "shuffle_enabled", nullable = false)
    var shuffleEnabled: Boolean = false,

    @Column(name = "repeat_mode", nullable = false, length = 16)
    var repeatMode: String = "OFF",

    @Column(nullable = false)
    var volume: Float = 0.85f,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Long = 0L,

    @Column(name = "device_id", nullable = false, length = 128)
    var deviceId: String = "",
)
