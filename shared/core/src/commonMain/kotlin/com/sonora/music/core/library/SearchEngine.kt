package com.sonora.music.core.library

import com.sonora.music.core.model.Album
import com.sonora.music.core.model.Artist
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.RecordingVersion
import com.sonora.music.core.model.SearchMatchTier
import com.sonora.music.core.model.SearchResults
import com.sonora.music.core.model.Track
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Cross-platform normalized, punctuation/diacritic-tolerant, version-aware local library search engine.
 */
object SearchEngine {

    private val DIACRITIC_MAP = mapOf(
        'á' to 'a', 'à' to 'a', 'â' to 'a', 'ä' to 'a', 'ã' to 'a', 'å' to 'a', 'ā' to 'a',
        'é' to 'e', 'è' to 'e', 'ê' to 'e', 'ë' to 'e', 'ē' to 'e',
        'í' to 'i', 'ì' to 'i', 'î' to 'i', 'ï' to 'i', 'ī' to 'i',
        'ó' to 'o', 'ò' to 'o', 'ô' to 'o', 'ö' to 'o', 'õ' to 'o', 'ø' to 'o', 'ō' to 'o',
        'ú' to 'u', 'ù' to 'u', 'û' to 'u', 'ü' to 'u', 'ū' to 'u',
        'ñ' to 'n', 'ç' to 'c', 'ý' to 'y', 'ÿ' to 'y', 'ž' to 'z', 'š' to 's',
    )
    private val PARENTHETICAL_REGEX = Regex("""\s*(\([^)]*\)|\[[^\]]*\])\s*""")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

    fun normalizeText(raw: String): String {
        if (raw.isBlank()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw.lowercase()) {
            when (ch) {
                '\'', '\u2018', '\u2019', '`' -> Unit // collapse contractions ("don't" -> "dont")
                '&' -> sb.append(' ')
                else -> sb.append(DIACRITIC_MAP[ch] ?: ch)
            }
        }
        return NON_ALNUM_REGEX.replace(sb.toString(), " ").trim()
    }

    fun search(
        query: String,
        tracks: List<Track>,
        albums: List<Album>,
        artists: List<Artist>,
        playlists: List<Playlist>,
    ): SearchResults {
        val normalized = normalizeText(query)
        if (normalized.isEmpty()) {
            return SearchResults(query = query)
        }
        val tokens = normalized.split(' ').filter { it.isNotEmpty() }

        val scoredTracks = tracks.mapNotNull { track ->
            scoreAndAnnotateTrack(track, normalized, tokens)
        }.sortedWith(
            compareBy<Track> {
                when (it.matchTier) {
                    SearchMatchTier.BEST_MATCH -> 0
                    SearchMatchTier.OTHER_VERSION -> 1
                    SearchMatchTier.SIMILAR -> 2
                }
            }
                .thenByDescending { it.relevanceScore }
                .thenBy { it.title.lowercase() },
        )

        val matchedAlbums = albums.filter { album ->
            val hayTokens = normalizeText("${album.title} ${album.artist}").split(' ').filter { it.isNotEmpty() }
            tokens.all { qTok -> bestTokenSimilarity(qTok, hayTokens) >= 0.72 }
        }.sortedBy { it.title.lowercase() }

        val matchedArtists = artists.filter { artist ->
            val hayTokens = normalizeText(artist.name).split(' ').filter { it.isNotEmpty() }
            tokens.all { qTok -> bestTokenSimilarity(qTok, hayTokens) >= 0.72 }
        }.sortedBy { it.name.lowercase() }

        val matchedPlaylists = playlists.filter { playlist ->
            val hayTokens = normalizeText("${playlist.name} ${playlist.description}").split(' ').filter { it.isNotEmpty() }
            tokens.all { qTok -> bestTokenSimilarity(qTok, hayTokens) >= 0.72 }
        }.sortedBy { it.name.lowercase() }

        return SearchResults(
            query = query,
            tracks = scoredTracks,
            albums = matchedAlbums,
            artists = matchedArtists,
            playlists = matchedPlaylists,
        )
    }

    private fun scoreAndAnnotateTrack(
        track: Track,
        fullQuery: String,
        tokens: List<String>,
    ): Track? {
        val cleanTitle = normalizeText(PARENTHETICAL_REGEX.replace(track.title, " "))
            .ifBlank { normalizeText(track.title) }
        val fullTitle = normalizeText(track.title)
        val artist = normalizeText(track.artist)
        val album = normalizeText(track.album)
        val genre = normalizeText(track.genre)
        val provider = normalizeText(track.provider.orEmpty())

        val titleTokens = fullTitle.split(' ').filter { it.isNotEmpty() }
        val artistTokens = artist.split(' ').filter { it.isNotEmpty() }
        val albumTokens = album.split(' ').filter { it.isNotEmpty() }
        val auxTokens = (genre.split(' ') + provider.split(' ')).filter { it.isNotEmpty() }

        var simSum = 0.0
        var matchedCore = 0
        var missingTokens = 0
        for (qTok in tokens) {
            val tSim = bestTokenSimilarity(qTok, titleTokens)
            val aSim = bestTokenSimilarity(qTok, artistTokens)
            val albSim = bestTokenSimilarity(qTok, albumTokens)
            val auxSim = bestTokenSimilarity(qTok, auxTokens) * 0.6
            val bestCore = max(tSim, max(aSim, albSim))
            val bestAny = max(bestCore, auxSim)
            simSum += bestAny
            if (bestCore >= 0.72) {
                matchedCore++
            } else if (auxSim < 0.5) {
                missingTokens++
            }
        }

        val coverage = simSum / tokens.size.coerceAtLeast(1)
        if (matchedCore == 0 && coverage < 0.55) return null
        // Require majority of tokens to match for multi-word local queries
        if (tokens.size >= 2 && coverage < 0.50) return null

        var score = coverage * 50.0
        val exactTitle = cleanTitle == fullQuery || fullTitle == fullQuery
        val exactArtist = artist.isNotBlank() && artist == fullQuery
        when {
            exactTitle -> score += 36.0
            cleanTitle.startsWith(fullQuery) -> score += 24.0
            cleanTitle.contains(fullQuery) -> score += 16.0
        }
        when {
            exactArtist -> score += 30.0
            artist.isNotBlank() && fullQuery.contains(artist) -> score += 22.0
            artist.startsWith(fullQuery) -> score += 18.0
            artist.contains(fullQuery) -> score += 12.0
        }
        if (album.contains(fullQuery)) score += 10.0
        if (missingTokens > 0) {
            score -= (missingTokens.toDouble() / tokens.size.toDouble()) * 28.0
        }

        val clamped = score.coerceIn(0.0, 100.0)
        if (clamped < 28.0) return null

        val inferredVersion = inferLocalVersion(track)
        val tier = when {
            clamped >= 66.0 && missingTokens == 0 && !inferredVersion.isVariant -> SearchMatchTier.BEST_MATCH
            inferredVersion.isVariant -> SearchMatchTier.OTHER_VERSION
            else -> SearchMatchTier.SIMILAR
        }

        return track.copy(
            recordingVersion = if (track.recordingVersion != RecordingVersion.UNKNOWN) track.recordingVersion else inferredVersion,
            matchTier = tier,
            relevanceScore = clamped,
            matchReason = when (tier) {
                SearchMatchTier.BEST_MATCH -> "In your library"
                SearchMatchTier.OTHER_VERSION -> inferredVersion.displayLabel ?: "Alternate version"
                SearchMatchTier.SIMILAR -> "Similar library match"
            },
        )
    }

    private fun inferLocalVersion(track: Track): RecordingVersion {
        if (track.recordingVersion != RecordingVersion.UNKNOWN) return track.recordingVersion
        val lower = track.title.lowercase()
        return when {
            lower.contains("karaoke") || lower.contains("backing track") -> RecordingVersion.KARAOKE
            lower.contains("remix") || lower.contains("bootleg") || lower.contains("mashup") -> RecordingVersion.REMIX
            lower.contains("cover") || lower.contains("tribute") -> RecordingVersion.COVER
            lower.contains("instrumental") -> RecordingVersion.INSTRUMENTAL
            lower.contains("(live") || lower.contains("live at") -> RecordingVersion.LIVE
            lower.contains("acoustic") || lower.contains("unplugged") -> RecordingVersion.ACOUSTIC
            lower.contains("extended") -> RecordingVersion.EXTENDED
            else -> RecordingVersion.ORIGINAL
        }
    }

    private fun bestTokenSimilarity(queryToken: String, candidateTokens: List<String>): Double {
        var best = 0.0
        for (cTok in candidateTokens) {
            val sim = tokenSimilarity(queryToken, cTok)
            if (sim > best) {
                best = sim
                if (best == 1.0) return 1.0
            }
        }
        return best
    }

    private fun tokenSimilarity(q: String, c: String): Double {
        if (q == c) return 1.0
        val minLen = min(q.length, c.length)
        val maxLen = max(q.length, c.length)
        if (minLen >= 3 && (c.startsWith(q) || q.startsWith(c))) {
            return if (maxLen - minLen <= 2) 0.92 else 0.80
        }
        if (minLen >= 4 && abs(q.length - c.length) <= 2) {
            val dist = levenshtein(q, c)
            val allowed = if (maxLen >= 7) 2 else 1
            if (dist <= allowed) {
                return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceAtLeast(0.72)
            }
        }
        if (minLen >= 4 && (c.contains(q) || q.contains(c))) return 0.65
        return 0.0
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
