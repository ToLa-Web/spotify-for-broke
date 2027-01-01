package com.sonora.music.backend.repository

import com.sonora.music.backend.domain.LikedTrackEntity
import com.sonora.music.backend.domain.PlaybackHistoryEntity
import com.sonora.music.backend.domain.PlaybackStateEntity
import com.sonora.music.backend.domain.PlaylistEntity
import com.sonora.music.backend.domain.TrackEntity
import com.sonora.music.backend.domain.TrackSourceType
import com.sonora.music.backend.domain.UserEntity
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository

interface UserRepository : JpaRepository<UserEntity, String> {
    fun findByUsernameIgnoreCase(username: String): UserEntity?
    fun findByEmailIgnoreCase(email: String): UserEntity?
    fun existsByUsernameIgnoreCase(username: String): Boolean
    fun existsByEmailIgnoreCase(email: String): Boolean
}

interface TrackRepository : JpaRepository<TrackEntity, String> {
    fun findAllByOwnerIdOrderByAddedAtDesc(ownerId: String): List<TrackEntity>
    fun findAllByOwnerIdAndSourceTypeOrderByAddedAtDesc(ownerId: String, sourceType: TrackSourceType): List<TrackEntity>
    fun findByIdAndOwnerId(id: String, ownerId: String): TrackEntity?
    fun findByOwnerIdAndFilePath(ownerId: String, filePath: String): TrackEntity?
    fun findByOwnerIdAndContentHash(ownerId: String, contentHash: String): TrackEntity?
    fun findByOwnerIdAndProviderAndExternalId(ownerId: String, provider: String, externalId: String): TrackEntity?
}

interface PlaylistRepository : JpaRepository<PlaylistEntity, String> {
    fun findAllByOwnerId(ownerId: String): List<PlaylistEntity>
    fun findAllByOwnerIdAndDeletedAtIsNullOrderByUpdatedAtDesc(ownerId: String): List<PlaylistEntity>
    fun findByIdAndOwnerId(id: String, ownerId: String): PlaylistEntity?
}

interface LikedTrackRepository : JpaRepository<LikedTrackEntity, String> {
    fun findAllByUserId(userId: String): List<LikedTrackEntity>
    fun findByUserIdAndTrackId(userId: String, trackId: String): LikedTrackEntity?
}

interface PlaybackHistoryRepository : JpaRepository<PlaybackHistoryEntity, String> {
    fun findAllByUserIdOrderByPlayedAtDesc(userId: String, pageable: Pageable): List<PlaybackHistoryEntity>
}

interface PlaybackStateRepository : JpaRepository<PlaybackStateEntity, String>
