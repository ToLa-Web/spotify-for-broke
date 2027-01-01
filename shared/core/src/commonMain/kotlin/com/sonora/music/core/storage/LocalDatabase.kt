package com.sonora.music.core.storage

import com.sonora.music.core.model.LikedTrackRecord
import com.sonora.music.core.model.PersistedPlaybackState
import com.sonora.music.core.model.PlaybackHistoryItem
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession

interface LocalDatabase {
    fun getAllTracks(): List<Track>
    fun getTrackById(id: String): Track?
    fun getTrackByRemoteId(remoteId: String): Track?
    fun getTrackByContentHash(hash: String): Track?
    fun getTrackByProviderAndExternalId(provider: String, externalId: String): Track?
    fun upsertTrack(track: Track)
    fun upsertTracks(tracks: List<Track>)
    fun deleteTrack(id: String)

    fun getActivePlaylists(): List<Playlist>
    fun getAllPlaylistsIncludingDeleted(): List<Playlist>
    fun upsertPlaylist(playlist: Playlist)
    fun softDeletePlaylist(id: String, deletedAt: Long)

    fun getLikedTrackIds(): Set<String>
    fun getAllLikedRecordsIncludingDeleted(): List<LikedTrackRecord>
    fun upsertLikedRecord(record: LikedTrackRecord)

    fun addHistoryEntry(entry: PlaybackHistoryItem)
    fun getRecentHistory(limit: Int = 50): List<PlaybackHistoryItem>
    fun getHistorySince(sinceEpochMs: Long): List<PlaybackHistoryItem>

    fun getPlaybackState(): PersistedPlaybackState?
    fun savePlaybackState(state: PersistedPlaybackState)
}

interface SettingsStore {
    fun loadSession(): UserSession
    fun saveSession(session: UserSession)
    fun clearAuthTokens()
}
