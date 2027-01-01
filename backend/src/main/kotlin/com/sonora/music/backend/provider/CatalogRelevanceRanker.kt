package com.sonora.music.backend.provider

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Normalizes music strings (Unicode accent folding, punctuation stripping, contraction folding)
 * so search comparisons work consistently across capitalization, punctuation, and accents.
 */
object TextNormalizer {
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val APOSTROPHE_REGEX = Regex("['\u2018\u2019`]")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val ascii = DIACRITICS_REGEX.replace(decomposed, "")
        return ascii
            .lowercase()
            .replace(APOSTROPHE_REGEX, "")
            .replace('&', ' ')
            .replace(NON_ALNUM_REGEX, " ")
            .trim()
    }

    fun tokenize(raw: String): List<String> =
        normalize(raw).split(' ').filter { it.isNotEmpty() }

    fun tokenSimilarity(queryToken: String, candidateToken: String): Double {
        if (queryToken.isEmpty() || candidateToken.isEmpty()) return 0.0
        if (queryToken == candidateToken) return 1.0

        val minLen = min(queryToken.length, candidateToken.length)
        val maxLen = max(queryToken.length, candidateToken.length)

        // Prefix match (e.g., "begonia" vs "begonias", "instr" vs "instrumental")
        if (minLen >= 3 && (candidateToken.startsWith(queryToken) || queryToken.startsWith(candidateToken))) {
            return if (maxLen - minLen <= 2) 0.92 else 0.80
        }

        // Typo / spelling tolerance via Levenshtein distance
        if (minLen >= 4 && abs(queryToken.length - candidateToken.length) <= 2) {
            val dist = levenshtein(queryToken, candidateToken)
            val allowed = if (maxLen >= 7) 2 else 1
            if (dist <= allowed) {
                return (1.0 - (dist.toDouble() / maxLen.toDouble())).coerceAtLeast(0.72)
            }
        }

        // Substring containment for compound words (e.g., "lofi" in "lofibeats", "radiohead" in "radioheadcover")
        if (minLen >= 4 && (candidateToken.contains(queryToken) || queryToken.contains(candidateToken))) {
            return 0.65
        }

        return 0.0
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}

data class ParsedMusicQuery(
    val raw: String,
    val normalized: String,
    val tokens: List<String>,
    val coreTokens: List<String>,
    val requestedVersions: Set<RecordingVersion>,
    val wantsInstrumental: Boolean,
    val wantsLive: Boolean,
    val wantsMixOrLongSet: Boolean,
    val explicitParts: Pair<String, String>? = null,
)

object QueryAnalyzer {
    private val VERSION_KEYWORDS: Map<String, RecordingVersion> = mapOf(
        "cover" to RecordingVersion.COVER,
        "tribute" to RecordingVersion.COVER,
        "remix" to RecordingVersion.REMIX,
        "rmx" to RecordingVersion.REMIX,
        "bootleg" to RecordingVersion.REMIX,
        "mashup" to RecordingVersion.REMIX,
        "flip" to RecordingVersion.REMIX,
        "nightcore" to RecordingVersion.REMIX,
        "slowed" to RecordingVersion.REMIX,
        "instrumental" to RecordingVersion.INSTRUMENTAL,
        "karaoke" to RecordingVersion.KARAOKE,
        "live" to RecordingVersion.LIVE,
        "concert" to RecordingVersion.LIVE,
        "acoustic" to RecordingVersion.ACOUSTIC,
        "unplugged" to RecordingVersion.ACOUSTIC,
        "extended" to RecordingVersion.EXTENDED,
    )

    private val INSTRUMENTAL_INTENT_KEYWORDS = setOf(
        "instrumental", "karaoke", "beat", "beats", "backing", "piano", "guitar",
        "violin", "cello", "orchestral", "classical", "symphony", "sonata", "nocturne",
        "lofi", "ambient", "chillout", "meditation", "soundtrack", "score", "study",
    )

    private val LIVE_INTENT_KEYWORDS = setOf(
        "live", "concert", "etree", "bootleg", "unplugged", "session", "festival",
    )

    private val MIX_INTENT_KEYWORDS = setOf(
        "mix", "dj", "set", "yearmix", "megamix", "extended", "playlist", "compilation", "continuous",
    )

    private val DASH_SPLIT_REGEX = Regex("""\s+[-–—]\s+""")
    private val BY_SPLIT_REGEX = Regex("""\s+by\s+""", RegexOption.IGNORE_CASE)

    fun analyze(rawQuery: String): ParsedMusicQuery {
        val trimmed = rawQuery.trim()
        val normalized = TextNormalizer.normalize(trimmed)
        val tokens = normalized.split(' ').filter { it.isNotEmpty() }

        val requestedVersions = mutableSetOf<RecordingVersion>()
        for (token in tokens) {
            VERSION_KEYWORDS[token]?.let { requestedVersions.add(it) }
        }
        if (normalized.contains("lo fi") || normalized.contains("lofi")) {
            // Do not force REMIX on "lofi chillout", but note instrumental/chill tolerance
        }

        val wantsInstrumental = tokens.any { it in INSTRUMENTAL_INTENT_KEYWORDS } ||
            normalized.contains("lo fi")
        val wantsLive = tokens.any { it in LIVE_INTENT_KEYWORDS }
        val wantsMix = tokens.any { it in MIX_INTENT_KEYWORDS }

        val coreTokens = tokens.filter { it !in VERSION_KEYWORDS }.ifEmpty { tokens }

        val explicitParts = when {
            DASH_SPLIT_REGEX.containsMatchIn(trimmed) -> {
                val p = DASH_SPLIT_REGEX.split(trimmed, limit = 2).map { it.trim() }
                if (p.size == 2 && p[0].isNotEmpty() && p[1].isNotEmpty()) p[0] to p[1] else null
            }
            BY_SPLIT_REGEX.containsMatchIn(trimmed) -> {
                val p = BY_SPLIT_REGEX.split(trimmed, limit = 2).map { it.trim() }
                if (p.size == 2 && p[0].isNotEmpty() && p[1].isNotEmpty()) p[0] to p[1] else null
            }
            else -> null
        }

        return ParsedMusicQuery(
            raw = trimmed,
            normalized = normalized,
            tokens = tokens,
            coreTokens = coreTokens,
            requestedVersions = requestedVersions,
            wantsInstrumental = wantsInstrumental,
            wantsLive = wantsLive,
            wantsMixOrLongSet = wantsMix,
            explicitParts = explicitParts,
        )
    }
}

data class RankedSearchResult(
    val tracks: List<ExternalTrackDto>,
    val exactMatchFound: Boolean,
)

/**
 * Global cross-provider relevance ranker, deduplicator, and honest tier classifier.
 * Works uniformly for any song, artist, album, genre, and provider without special-casing.
 */
object CatalogRelevanceRanker {

    private const val NOISE_FLOOR_SCORE = 26.0
    private const val BEST_MATCH_THRESHOLD = 66.0
    private val PARENTHETICAL_REGEX = Regex("""\s*(\([^)]*\)|\[[^\]]*\])\s*""")

    fun rankAndFilter(
        rawQuery: String,
        candidates: List<ExternalTrackDto>,
        maxResults: Int,
    ): RankedSearchResult {
        val parsed = QueryAnalyzer.analyze(rawQuery)
        if (parsed.tokens.isEmpty() || candidates.isEmpty()) {
            return RankedSearchResult(tracks = emptyList(), exactMatchFound = false)
        }

        val scored = candidates.mapNotNull { candidate ->
            if (!candidate.isStreamable) return@mapNotNull null
            evaluateCandidate(candidate, parsed)
        }

        // Deduplicate near-identical recordings within the same provider (e.g., duplicate Jamendo uploads)
        val deduped = deduplicateRanked(scored)

        val sorted = deduped.sortedWith(
            compareBy<ExternalTrackDto> { tierOrder(it.matchTier) }
                .thenByDescending { it.relevanceScore }
                .thenByDescending { if (it.artworkUrl != null) 1 else 0 }
                .thenByDescending { if (it.durationMs > 0L) 1 else 0 }
                .thenBy { it.title.lowercase() },
        ).take(maxResults.coerceAtLeast(1))

        val exactMatchFound = sorted.any { it.matchTier == SearchMatchTier.BEST_MATCH.name }
        return RankedSearchResult(tracks = sorted, exactMatchFound = exactMatchFound)
    }

    internal fun evaluateCandidate(
        track: ExternalTrackDto,
        query: ParsedMusicQuery,
    ): ExternalTrackDto? {
        val version = runCatching { RecordingVersion.valueOf(track.recordingVersion.uppercase()) }
            .getOrDefault(RecordingVersion.UNKNOWN)
        val vocalType = runCatching { VocalType.valueOf(track.vocalType.uppercase()) }
            .getOrDefault(VocalType.UNKNOWN)

        val cleanTitleRaw = track.title.replace(PARENTHETICAL_REGEX, " ").replace(Regex("\\s+"), " ").trim()
            .ifBlank { track.title }
        val normCleanTitle = TextNormalizer.normalize(cleanTitleRaw)
        val normFullTitle = TextNormalizer.normalize(track.title)
        val normArtist = TextNormalizer.normalize(track.artist)
        val normAlbum = TextNormalizer.normalize(track.album)
        val normGenre = TextNormalizer.normalize(track.genre)

        val cleanTitleTokens = normCleanTitle.split(' ').filter { it.isNotEmpty() }
        val fullTitleTokens = normFullTitle.split(' ').filter { it.isNotEmpty() }
        val artistTokens = normArtist.split(' ').filter { it.isNotEmpty() }
            .filterNot { normArtist == "unknown artist" || normArtist == "various" || normArtist == "various artists" }
        val albumTokens = if (normAlbum != normFullTitle) normAlbum.split(' ').filter { it.isNotEmpty() } else emptyList()
        val genreTokens = normGenre.split(' ').filter { it.isNotEmpty() }

        // Per-token best similarity in title, artist, album, genre
        val queryTokens = query.coreTokens
        var titleSimSum = 0.0
        var artistSimSum = 0.0
        var combinedMetaSimSum = 0.0
        var exactOrStrongMatchedCount = 0
        var artistMatchedCount = 0
        var titleMatchedCount = 0
        var unmatchedTokens = 0

        for (qTok in queryTokens) {
            val tSim = bestTokenMatch(qTok, fullTitleTokens)
            val aSim = bestTokenMatch(qTok, artistTokens)
            val albSim = bestTokenMatch(qTok, albumTokens)
            val gSim = bestTokenMatch(qTok, genreTokens) * 0.55 // Genre alone cannot carry a song match

            titleSimSum += tSim
            artistSimSum += aSim

            val bestCore = max(tSim, max(aSim, albSim))
            val bestAny = max(bestCore, gSim)
            combinedMetaSimSum += bestAny

            if (tSim >= 0.72) titleMatchedCount++
            if (aSim >= 0.72) artistMatchedCount++
            if (bestCore >= 0.72) {
                exactOrStrongMatchedCount++
            } else if (gSim < 0.50) {
                unmatchedTokens++
            }
        }

        val tokenCount = queryTokens.size.coerceAtLeast(1)
        val titleCoverage = titleSimSum / tokenCount
        val artistCoverage = artistSimSum / tokenCount
        val combinedCoverage = combinedMetaSimSum / tokenCount

        // Drop completely unrelated tracks (e.g., matched only via hidden Jamendo tags or a lone year token)
        if (exactOrStrongMatchedCount == 0 && combinedCoverage < 0.45) {
            return null
        }

        // Exact & phrase-level matches
        val exactCleanTitle = normCleanTitle == query.normalized
        val exactFullTitle = normFullTitle == query.normalized
        val exactArtist = normArtist.isNotBlank() && normArtist == query.normalized
        val cleanTitleStartsWithQuery = normCleanTitle.startsWith(query.normalized) && query.normalized.length >= 3
        val cleanTitleContainsQuery = normCleanTitle.contains(query.normalized) && query.normalized.length >= 3
        val queryContainsCleanTitle = normCleanTitle.length >= 3 && query.normalized.contains(normCleanTitle)
        val queryContainsArtist = normArtist.length >= 3 &&
            normArtist != "unknown artist" &&
            query.normalized.contains(normArtist)

        // Check whether the user's query looks like "Title + Artist" or "Artist + Title"
        // (i.e., query has tokens outside the track's title)
        val queryExtraTokensBeyondTitle = queryTokens.count { bestTokenMatch(it, fullTitleTokens) < 0.70 }
        val extraTokensMatchedByArtistOrAlbum = queryTokens.count { qTok ->
            bestTokenMatch(qTok, fullTitleTokens) < 0.70 &&
                max(bestTokenMatch(qTok, artistTokens), bestTokenMatch(qTok, albumTokens)) >= 0.70
        }
        val missingArtistOrExtraTokens = queryExtraTokensBeyondTitle - extraTokensMatchedByArtistOrAlbum

        // Detect explicit third-party upload stuffing another artist into title (e.g. "About You - The 1975" by "Arif Project")
        val titleEmbedsQueryArtistNotMatchingUploader = queryTokens.size >= 3 &&
            titleMatchedCount == tokenCount &&
            artistMatchedCount == 0 &&
            (version == RecordingVersion.COVER || version == RecordingVersion.REMIX || version == RecordingVersion.UNKNOWN) &&
            (track.title.contains(" - ") || track.title.contains(" – ") || track.title.contains(" — "))

        // Detect how completely the track's own clean title is covered by the query (handles "Title Artist" + typos)
        val titleTokenPrecision = if (cleanTitleTokens.isEmpty()) 0.0 else {
            val matchedCleanTitleTokens = cleanTitleTokens.count { cTok ->
                queryTokens.any { qTok -> TextNormalizer.tokenSimilarity(qTok, cTok) >= 0.72 }
            }
            matchedCleanTitleTokens.toDouble() / cleanTitleTokens.size.toDouble()
        }
        val cleanTitleAvgMatch = if (cleanTitleTokens.isEmpty()) 0.0 else {
            cleanTitleTokens.sumOf { cTok ->
                queryTokens.maxOfOrNull { qTok -> TextNormalizer.tokenSimilarity(qTok, cTok) } ?: 0.0
            } / cleanTitleTokens.size.toDouble()
        }

        // Compute base score (0..100)
        var score = 0.0

        // 1. Core token coverage across title + artist + album (up to 48 pts)
        score += combinedCoverage * 48.0

        // 2. Title exactness / phrase bonuses (up to 32 pts)
        when {
            exactCleanTitle || exactFullTitle -> score += 32.0
            queryContainsCleanTitle && titleTokenPrecision >= 0.85 -> score += 24.0
            cleanTitleAvgMatch >= 0.85 && titleMatchedCount >= cleanTitleTokens.size -> score += 22.0
            cleanTitleStartsWithQuery -> score += 18.0 + (titleTokenPrecision * 8.0)
            cleanTitleContainsQuery -> score += 14.0 + (titleTokenPrecision * 6.0)
            titleCoverage >= 0.80 -> score += 12.0 + (titleTokenPrecision * 8.0)
        }

        // 3. Artist match bonuses (up to 28 pts)
        when {
            exactArtist -> score += 28.0
            queryContainsArtist -> score += 24.0
            artistMatchedCount > 0 && titleMatchedCount > 0 -> score += 18.0 * (artistMatchedCount.toDouble() / tokenCount)
            artistCoverage >= 0.75 -> score += 20.0
            artistMatchedCount > 0 -> score += 8.0
        }

        // 4. Explicit "Artist - Title" / "Title by Artist" split alignment
        query.explicitParts?.let { (left, right) ->
            val leftNorm = TextNormalizer.normalize(left)
            val rightNorm = TextNormalizer.normalize(right)
            val leftMatchesTitleRightArtist = phraseOverlap(leftNorm, normCleanTitle) >= 0.75 &&
                phraseOverlap(rightNorm, normArtist) >= 0.75
            val leftMatchesArtistRightTitle = phraseOverlap(leftNorm, normArtist) >= 0.75 &&
                phraseOverlap(rightNorm, normCleanTitle) >= 0.75
            if (leftMatchesTitleRightArtist || leftMatchesArtistRightTitle) {
                score += 18.0
            }
        }

        // 5. Missing artist/query tokens penalty (CRITICAL: stops wrong-artist songs from ranking high!)
        if (missingArtistOrExtraTokens > 0) {
            val missingRatio = missingArtistOrExtraTokens.toDouble() / tokenCount.toDouble()
            score -= missingRatio * 34.0
        }
        if (titleEmbedsQueryArtistNotMatchingUploader) {
            score -= 16.0
        }

        // 6. Recording version alignment with user intent
        val versionRequestedByUser = version in query.requestedVersions
        val isVariantVersion = version in setOf(
            RecordingVersion.COVER,
            RecordingVersion.REMIX,
            RecordingVersion.INSTRUMENTAL,
            RecordingVersion.KARAOKE,
            RecordingVersion.LIVE,
            RecordingVersion.ACOUSTIC,
            RecordingVersion.EXTENDED,
        )

        if (versionRequestedByUser) {
            score += 14.0
        } else {
            when (version) {
                RecordingVersion.ORIGINAL -> score += 4.0
                RecordingVersion.ACOUSTIC -> score -= 6.0
                RecordingVersion.EXTENDED -> score -= 8.0
                RecordingVersion.LIVE -> if (!query.wantsLive) score -= 12.0
                RecordingVersion.REMIX -> score -= 12.0
                RecordingVersion.COVER -> score -= 14.0
                RecordingVersion.INSTRUMENTAL -> {
                    if (query.wantsInstrumental) {
                        score += 6.0
                    } else if (queryTokens.size >= 2) {
                        score -= 18.0
                    } else {
                        score -= 10.0
                    }
                }
                RecordingVersion.KARAOKE -> score -= 24.0
                RecordingVersion.UNKNOWN -> score -= 2.0
            }
        }

        // 7. Audio duration & metadata quality adjustments
        if (track.durationMs in 1L..24_999L) {
            score -= 18.0 // Snippet / intro clip
        } else if (track.durationMs > 1_200_000L && !query.wantsMixOrLongSet && !query.wantsLive) {
            score -= 14.0 // Long DJ set / yearmix on an ordinary song query
        }
        if (track.isCollection) {
            score -= 8.0 // Unexpanded archive collection container
        }
        if (normArtist.isBlank() || normArtist == "unknown artist") {
            score -= 6.0
        }
        if (track.artworkUrl != null) {
            score += 1.5
        }

        val clampedScore = score.coerceIn(0.0, 100.0)
        if (clampedScore < NOISE_FLOOR_SCORE) {
            return null
        }

        // Honest Match Tier determination
        val isShortSnippet = track.durationMs in 1L..24_999L
        val artistCompatible = missingArtistOrExtraTokens == 0 && !titleEmbedsQueryArtistNotMatchingUploader
        val versionAcceptableForBest = when {
            versionRequestedByUser -> true
            version == RecordingVersion.INSTRUMENTAL && query.wantsInstrumental -> true
            version == RecordingVersion.LIVE && query.wantsLive -> true
            !isVariantVersion -> true
            else -> false
        }

        val strongBestCandidate = clampedScore >= BEST_MATCH_THRESHOLD &&
            artistCompatible &&
            versionAcceptableForBest &&
            !isShortSnippet &&
            !track.isCollection &&
            (exactCleanTitle || exactFullTitle || exactArtist ||
                (queryContainsArtist && titleCoverage >= 0.5) ||
                (combinedCoverage >= 0.85 && (titleTokenPrecision >= 0.65 || artistCoverage >= 0.80)))

        val isOtherVersion = !strongBestCandidate && (
            (isVariantVersion && (titleCoverage >= 0.55 || exactOrStrongMatchedCount >= max(1, tokenCount / 2))) ||
                titleEmbedsQueryArtistNotMatchingUploader ||
                (exactCleanTitle && missingArtistOrExtraTokens > 0)
            )

        val tier = when {
            strongBestCandidate -> SearchMatchTier.BEST_MATCH
            isOtherVersion -> SearchMatchTier.OTHER_VERSION
            else -> SearchMatchTier.SIMILAR
        }

        val reason = buildMatchReason(
            tier = tier,
            version = version,
            vocalType = vocalType,
            exactCleanTitle = exactCleanTitle,
            exactArtist = exactArtist,
            queryContainsArtist = queryContainsArtist,
            missingArtistOrExtraTokens = missingArtistOrExtraTokens,
            titleEmbedsQueryArtistNotMatchingUploader = titleEmbedsQueryArtistNotMatchingUploader,
            isCollection = track.isCollection,
        )

        return track.copy(
            recordingVersion = version.name,
            vocalType = vocalType.name,
            matchTier = tier.name,
            relevanceScore = kotlin.math.round(clampedScore * 10.0) / 10.0,
            matchReason = reason,
        )
    }

    private fun bestTokenMatch(queryToken: String, candidateTokens: List<String>): Double {
        var best = 0.0
        for (cTok in candidateTokens) {
            val sim = TextNormalizer.tokenSimilarity(queryToken, cTok)
            if (sim > best) {
                best = sim
                if (best == 1.0) return 1.0
            }
        }
        return best
    }

    private fun phraseOverlap(phraseNorm: String, fieldNorm: String): Double {
        if (phraseNorm.isBlank() || fieldNorm.isBlank()) return 0.0
        if (phraseNorm == fieldNorm) return 1.0
        val pTokens = phraseNorm.split(' ').filter { it.isNotEmpty() }
        val fTokens = fieldNorm.split(' ').filter { it.isNotEmpty() }
        if (pTokens.isEmpty() || fTokens.isEmpty()) return 0.0
        return pTokens.sumOf { bestTokenMatch(it, fTokens) } / pTokens.size.toDouble()
    }

    private fun deduplicateRanked(items: List<ExternalTrackDto>): List<ExternalTrackDto> {
        val grouped = LinkedHashMap<String, ExternalTrackDto>()
        for (item in items) {
            val key = "${item.provider}|${TextNormalizer.normalize(item.title)}|${TextNormalizer.normalize(item.artist)}|${item.durationMs / 3000L}"
            val existing = grouped[key]
            if (existing == null || item.relevanceScore > existing.relevanceScore) {
                grouped[key] = item
            }
        }
        return grouped.values.toList()
    }

    private fun tierOrder(tierName: String): Int = when (tierName.uppercase()) {
        SearchMatchTier.BEST_MATCH.name -> 0
        SearchMatchTier.OTHER_VERSION.name -> 1
        else -> 2
    }

    private fun buildMatchReason(
        tier: SearchMatchTier,
        version: RecordingVersion,
        vocalType: VocalType,
        exactCleanTitle: Boolean,
        exactArtist: Boolean,
        queryContainsArtist: Boolean,
        missingArtistOrExtraTokens: Int,
        titleEmbedsQueryArtistNotMatchingUploader: Boolean,
        isCollection: Boolean,
    ): String = when {
        isCollection -> "Archive collection — open to choose track"
        tier == SearchMatchTier.BEST_MATCH && exactCleanTitle && queryContainsArtist -> "Exact title & artist match"
        tier == SearchMatchTier.BEST_MATCH && exactArtist -> "Artist match"
        tier == SearchMatchTier.BEST_MATCH && exactCleanTitle -> "Exact title match"
        tier == SearchMatchTier.BEST_MATCH -> "Strong metadata match"
        titleEmbedsQueryArtistNotMatchingUploader -> "Third-party upload / cover"
        version == RecordingVersion.COVER -> "Cover version"
        version == RecordingVersion.REMIX -> "Remix / edit"
        version == RecordingVersion.KARAOKE -> "Karaoke / backing track"
        version == RecordingVersion.INSTRUMENTAL || vocalType == VocalType.INSTRUMENTAL -> "Instrumental recording"
        version == RecordingVersion.LIVE -> "Live recording"
        version == RecordingVersion.ACOUSTIC -> "Acoustic version"
        version == RecordingVersion.EXTENDED -> "Extended / DJ mix"
        missingArtistOrExtraTokens > 0 -> "Different artist or partial match"
        else -> "Similar title or metadata"
    }
}
