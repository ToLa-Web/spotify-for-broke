package com.sonora.music.core.library

import com.sonora.music.core.model.Album
import com.sonora.music.core.model.Artist
import com.sonora.music.core.model.LikedTrackRecord
import com.sonora.music.core.model.PlaybackHistoryItem
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.Track
import com.sonora.music.core.platform.currentTimeMillis
import com.sonora.music.core.platform.randomUuid
import com.sonora.music.core.storage.LocalDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface LocalAudioImporter {
    suspend fun scanDefaultMusicFolders(): List<Track>
    suspend fun importFromPathOrUri(uriOrPath: String): List<Track>
}

class LibraryRepository(
    private val database: LocalDatabase,
) {
    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()

    private val _albums = MutableStateFlow<List<Album>>(emptyList())
    val albums: StateFlow<List<Album>> = _albums.asStateFlow()

    private val _artists = MutableStateFlow<List<Artist>>(emptyList())
    val artists: StateFlow<List<Artist>> = _artists.asStateFlow()

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private val _likedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val likedTrackIds: StateFlow<Set<String>> = _likedTrackIds.asStateFlow()

    private val _recentlyPlayed = MutableStateFlow<List<Track>>(emptyList())
    val recentlyPlayed: StateFlow<List<Track>> = _recentlyPlayed.asStateFlow()

    private val _recentlyAdded = MutableStateFlow<List<Track>>(emptyList())
    val recentlyAdded: StateFlow<List<Track>> = _recentlyAdded.asStateFlow()

    init {
        refreshFromDatabase()
    }

    fun refreshFromDatabase() {
        val liked = database.getLikedTrackIds()
        val rawTracks = database.getAllTracks().map { it.copy(isLiked = it.id in liked) }
        val sortedByAdded = rawTracks.sortedByDescending { it.addedAt }

        _likedTrackIds.value = liked
        _tracks.value = rawTracks
        _recentlyAdded.value = sortedByAdded.take(40)
        _albums.value = buildAlbums(rawTracks)
        _artists.value = buildArtists(rawTracks)
        _playlists.value = database.getActivePlaylists().sortedByDescending { it.updatedAt }

        val byId = rawTracks.associateBy { it.id }
        val history = database.getRecentHistory(limit = 100)
        val seen = LinkedHashSet<String>()
        val recentList = mutableListOf<Track>()
        for (entry in history) {
            if (seen.add(entry.trackId)) {
                byId[entry.trackId]?.let { recentList.add(it) }
            }
            if (recentList.size >= 30) break
        }
        _recentlyPlayed.value = recentList
    }

    fun upsertImportedTracks(imported: List<Track>): Int {
        if (imported.isEmpty()) return 0
        val existing = database.getAllTracks()
        val existingByUri = existing.mapNotNull { t -> t.localUri?.let { it to t } }.toMap()
        val existingByHash = existing.mapNotNull { t -> t.contentHash?.let { it to t } }.toMap()

        val toSave = imported.map { candidate ->
            val match = candidate.localUri?.let { existingByUri[it] }
                ?: candidate.contentHash?.let { existingByHash[it] }
            if (match != null) {
                candidate.copy(
                    id = match.id,
                    remoteId = match.remoteId ?: candidate.remoteId,
                    streamUrl = match.streamUrl ?: candidate.streamUrl,
                    addedAt = if (match.addedAt > 0L) match.addedAt else candidate.addedAt,
                )
            } else {
                candidate
            }
        }
        database.upsertTracks(toSave)
        refreshFromDatabase()
        return toSave.size
    }

    fun deleteTrack(trackId: String) {
        database.deleteTrack(trackId)
        refreshFromDatabase()
    }

    fun toggleLike(trackId: String): Boolean {
        val now = currentTimeMillis()
        val currentlyLiked = trackId in _likedTrackIds.value
        val record = if (currentlyLiked) {
            LikedTrackRecord(
                trackId = trackId,
                likedAt = now,
                updatedAt = now,
                deletedAt = now,
            )
        } else {
            LikedTrackRecord(
                trackId = trackId,
                likedAt = now,
                updatedAt = now,
                deletedAt = null,
            )
        }
        database.upsertLikedRecord(record)
        refreshFromDatabase()
        return !currentlyLiked
    }

    fun getLikedTracks(): List<Track> {
        val liked = _likedTrackIds.value
        return _tracks.value.filter { it.id in liked }
    }

    fun createPlaylist(name: String, description: String = "", initialTrackIds: List<String> = emptyList()): Playlist {
        val now = currentTimeMillis()
        val playlist = Playlist(
            id = randomUuid(),
            name = name.trim().ifEmpty { "Untitled Playlist" },
            description = description.trim(),
            trackIds = initialTrackIds.distinct(),
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
        )
        database.upsertPlaylist(playlist)
        refreshFromDatabase()
        return playlist
    }

    fun renamePlaylist(playlistId: String, newName: String, newDescription: String? = null) {
        val existing = _playlists.value.firstOrNull { it.id == playlistId } ?: return
        val updated = existing.copy(
            name = newName.trim().ifEmpty { existing.name },
            description = newDescription?.trim() ?: existing.description,
            updatedAt = currentTimeMillis(),
        )
        database.upsertPlaylist(updated)
        refreshFromDatabase()
    }

    fun deletePlaylist(playlistId: String) {
        database.softDeletePlaylist(playlistId, currentTimeMillis())
        refreshFromDatabase()
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) {
        val existing = _playlists.value.firstOrNull { it.id == playlistId } ?: return
        if (trackId in existing.trackIds) return
        val updated = existing.copy(
            trackIds = existing.trackIds + trackId,
            updatedAt = currentTimeMillis(),
        )
        database.upsertPlaylist(updated)
        refreshFromDatabase()
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        val existing = _playlists.value.firstOrNull { it.id == playlistId } ?: return
        val updated = existing.copy(
            trackIds = existing.trackIds.filterNot { it == trackId },
            updatedAt = currentTimeMillis(),
        )
        database.upsertPlaylist(updated)
        refreshFromDatabase()
    }

    fun reorderPlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        val existing = _playlists.value.firstOrNull { it.id == playlistId } ?: return
        if (fromIndex !in existing.trackIds.indices || toIndex !in existing.trackIds.indices) return
        val mutable = existing.trackIds.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        database.upsertPlaylist(existing.copy(trackIds = mutable, updatedAt = currentTimeMillis()))
        refreshFromDatabase()
    }

    fun getTracksForPlaylist(playlist: Playlist): List<Track> {
        val byId = _tracks.value.associateBy { it.id }
        return playlist.trackIds.mapNotNull { byId[it] }
    }

    fun recordPlay(trackId: String) {
        val entry = PlaybackHistoryItem(
            id = randomUuid(),
            trackId = trackId,
            playedAt = currentTimeMillis(),
        )
        database.addHistoryEntry(entry)
        refreshFromDatabase()
    }

    private fun buildAlbums(tracks: List<Track>): List<Album> {
        return tracks.groupBy { "${it.album.lowercase()}::${it.albumArtist.ifBlank { it.artist }.lowercase()}" }
            .map { (key, albumTracks) ->
                val sorted = albumTracks.sortedWith(compareBy<Track> { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }.thenBy { it.title.lowercase() })
                val lead = sorted.first()
                Album(
                    id = key,
                    title = lead.album.ifBlank { "Unknown Album" },
                    artist = lead.albumArtist.ifBlank { lead.artist },
                    year = sorted.maxOfOrNull { it.year } ?: 0,
                    coverArtPath = sorted.firstNotNullOfOrNull { it.coverArtPath },
                    tracks = sorted,
                )
            }
            .sortedBy { it.title.lowercase() }
    }

    private fun buildArtists(tracks: List<Track>): List<Artist> {
        return tracks.groupBy { it.artist.trim().ifBlank { "Unknown Artist" }.lowercase() }
            .map { (key, artistTracks) ->
                val sorted = artistTracks.sortedWith(compareBy<Track> { it.album.lowercase() }.thenBy { it.trackNumber }.thenBy { it.title.lowercase() })
                val albumCount = sorted.map { it.album.lowercase() }.distinct().size
                Artist(
                    id = key,
                    name = sorted.first().artist.ifBlank { "Unknown Artist" },
                    coverArtPath = sorted.firstNotNullOfOrNull { it.coverArtPath },
                    albumCount = albumCount,
                    tracks = sorted,
                )
            }
            .sortedBy { it.name.lowercase() }
    }
}
