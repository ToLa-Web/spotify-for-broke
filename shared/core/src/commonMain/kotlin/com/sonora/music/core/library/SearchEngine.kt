package com.sonora.music.core.library

import com.sonora.music.core.model.Album
import com.sonora.music.core.model.Artist
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.SearchResults
import com.sonora.music.core.model.Track

object SearchEngine {
    fun search(
        query: String,
        tracks: List<Track>,
        albums: List<Album>,
        artists: List<Artist>,
        playlists: List<Playlist>,
    ): SearchResults {
        val normalized = query.trim().lowercase()
        if (normalized.isEmpty()) {
            return SearchResults(query = query)
        }
        val tokens = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }

        val scoredTracks = tracks.mapNotNull { track ->
            val score = scoreTrack(track, normalized, tokens)
            if (score > 0) track to score else null
        }.sortedWith(compareByDescending<Pair<Track, Int>> { it.second }.thenBy { it.first.title.lowercase() })
            .map { it.first }

        val matchedAlbums = albums.filter { album ->
            val hay = "${album.title} ${album.artist}".lowercase()
            tokens.all { hay.contains(it) }
        }.sortedBy { it.title.lowercase() }

        val matchedArtists = artists.filter { artist ->
            val hay = artist.name.lowercase()
            tokens.all { hay.contains(it) }
        }.sortedBy { it.name.lowercase() }

        val matchedPlaylists = playlists.filter { playlist ->
            val hay = "${playlist.name} ${playlist.description}".lowercase()
            tokens.all { hay.contains(it) }
        }.sortedBy { it.name.lowercase() }

        return SearchResults(
            query = query,
            tracks = scoredTracks,
            albums = matchedAlbums,
            artists = matchedArtists,
            playlists = matchedPlaylists,
        )
    }

    private fun scoreTrack(track: Track, fullQuery: String, tokens: List<String>): Int {
        val title = track.title.lowercase()
        val artist = track.artist.lowercase()
        val album = track.album.lowercase()
        val genre = track.genre.lowercase()
        val combined = "$title $artist $album ${track.albumArtist.lowercase()} $genre"
        if (!tokens.all { combined.contains(it) }) return 0

        var score = 10
        if (title == fullQuery) score += 100
        else if (title.startsWith(fullQuery)) score += 60
        else if (title.contains(fullQuery)) score += 35

        if (artist == fullQuery) score += 80
        else if (artist.startsWith(fullQuery)) score += 45
        else if (artist.contains(fullQuery)) score += 25

        if (album.contains(fullQuery)) score += 20
        if (genre.contains(fullQuery)) score += 10
        return score
    }
}
