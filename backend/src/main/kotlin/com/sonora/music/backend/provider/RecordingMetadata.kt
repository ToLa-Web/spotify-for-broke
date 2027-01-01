package com.sonora.music.backend.provider

enum class RecordingVersion {
    ORIGINAL,
    COVER,
    REMIX,
    INSTRUMENTAL,
    KARAOKE,
    LIVE,
    ACOUSTIC,
    EXTENDED,
    UNKNOWN,
}

enum class VocalType {
    VOCAL,
    INSTRUMENTAL,
    UNKNOWN,
}

enum class SearchMatchTier {
    BEST_MATCH,
    OTHER_VERSION,
    SIMILAR,
}

data class ClassifiedTrackMetadata(
    val recordingVersion: RecordingVersion,
    val vocalType: VocalType,
    val cleanTitle: String,
    val embeddedArtistHint: String? = null,
    val isLikelyThirdPartyUpload: Boolean = false,
)

/**
 * Classifies recording versions and vocal/instrumental status strictly from observed
 * provider metadata. Never invents vocal claims or version labels without evidence.
 */
object TrackMetadataClassifier {

    private val KARAOKE_REGEX = Regex(
        """\b(karaoke|backing\s*track|minus\s*one|sing[\s-]*along)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val INSTRUMENTAL_REGEX = Regex(
        """\b(instrumental|inst\.?|no\s*vocals?|without\s*vocals?|type\s*beat|hip[\s-]*hop\s*beat|background\s*music)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val REMIX_REGEX = Regex(
        """\b(remix|rmx|bootleg|mashup|vip\s*mix|vip|flip|rework|sped\s*up|slowed|reverb|nightcore|edit|dub\s*mix)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val LOFI_VARIANT_REGEX = Regex(
        """(\(|\[|-\s*)(lo[\s-]*fi|lofi)(\s*(version|remix|flip|cover|edit))?(\)|\]|$)""",
        RegexOption.IGNORE_CASE,
    )
    private val COVER_REGEX = Regex(
        """\b(cover|tribute|rendition|arr\.?\s*for|arranged\s*for|piano\s*version|guitar\s*version|violin\s*version|cello\s*version|orchestral\s*version|music\s*box\s*version)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val DESCRIPTION_ORIGINAL_ATTRIBUTION_REGEX = Regex(
        """\b(original\s+(song\s+)?by|originally\s+(performed\s+)?by|lagu\s+original\s+oleh|cover\s+of|tribute\s+to)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val LIVE_REGEX = Regex(
        """(\b(live\s+at|live\s+on|live\s+from|in\s+concert|concert\s+recording)\b|(\(|\[)[^)\]]*\blive\b[^)\]]*(\)|\]))""",
        RegexOption.IGNORE_CASE,
    )
    private val ACOUSTIC_REGEX = Regex(
        """\b(acoustic|unplugged|stripped)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val EXTENDED_REGEX = Regex(
        """\b(extended(\s+mix|\s+version)?|club\s+mix|dj\s+mix|dj\s+set|yearmix|megamix|full\s+mix|12"\s*mix)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val PARENTHETICAL_SUFFIX_REGEX = Regex(
        """\s*(\([^)]*\)|\[[^\]]*\])\s*""",
    )
    private val SEPARATOR_REGEX = Regex("""\s+[-–—|]\s+""")

    fun classify(
        title: String,
        artist: String,
        album: String = "",
        description: String = "",
        tags: List<String> = emptyList(),
        providerVocalFlag: String? = null,
        hasRemixParent: Boolean = false,
        isLiveCollection: Boolean = false,
        isCollection: Boolean = false,
        isArtistVerified: Boolean = false,
        durationMs: Long = 0L,
    ): ClassifiedTrackMetadata {
        val trimmedTitle = title.trim()
        val trimmedArtist = artist.trim()
        val normalizedArtist = TextNormalizer.normalize(trimmedArtist)
        val joinedTags = tags.joinToString(" ")
        val titleAndAlbum = "$trimmedTitle $album"
        val combinedText = "$trimmedTitle $album $joinedTags"

        // Detect embedded "Artist - Title" or "Title - Artist" patterns when uploader artist differs
        val (cleanTitle, embeddedHint, likelyThirdParty) = analyzeTitleStructure(
            title = trimmedTitle,
            normalizedArtist = normalizedArtist,
            description = description,
            isArtistVerified = isArtistVerified,
        )

        // 1. Vocal vs Instrumental (NEVER guess VOCAL without explicit provider metadata)
        val vocalFlagLower = providerVocalFlag?.trim()?.lowercase().orEmpty()
        val hasInstrumentalSignal = vocalFlagLower == "instrumental" ||
            KARAOKE_REGEX.containsMatchIn(combinedText) ||
            INSTRUMENTAL_REGEX.containsMatchIn(trimmedTitle) ||
            tags.any { it.equals("instrumental", ignoreCase = true) || it.equals("karaoke", ignoreCase = true) }

        val vocalType = when {
            vocalFlagLower == "instrumental" || hasInstrumentalSignal -> VocalType.INSTRUMENTAL
            vocalFlagLower == "vocal" -> VocalType.VOCAL
            else -> VocalType.UNKNOWN
        }

        // 2. Recording Version classification (priority order of explicit evidence)
        val descriptionAttribution = description.isNotBlank() && DESCRIPTION_ORIGINAL_ATTRIBUTION_REGEX.containsMatchIn(description)
        val version = when {
            KARAOKE_REGEX.containsMatchIn(combinedText) -> RecordingVersion.KARAOKE
            hasRemixParent || REMIX_REGEX.containsMatchIn(trimmedTitle) || LOFI_VARIANT_REGEX.containsMatchIn(trimmedTitle) ->
                RecordingVersion.REMIX
            COVER_REGEX.containsMatchIn(trimmedTitle) || COVER_REGEX.containsMatchIn(description) || descriptionAttribution ->
                RecordingVersion.COVER
            vocalType == VocalType.INSTRUMENTAL -> RecordingVersion.INSTRUMENTAL
            isLiveCollection || LIVE_REGEX.containsMatchIn(titleAndAlbum) -> RecordingVersion.LIVE
            ACOUSTIC_REGEX.containsMatchIn(trimmedTitle) -> RecordingVersion.ACOUSTIC
            EXTENDED_REGEX.containsMatchIn(titleAndAlbum) -> RecordingVersion.EXTENDED
            isCollection || likelyThirdParty -> RecordingVersion.UNKNOWN
            normalizedArtist.isBlank() || normalizedArtist == "unknown artist" || normalizedArtist == "various" || normalizedArtist == "various artists" ->
                RecordingVersion.UNKNOWN
            durationMs in 1L..24_999L -> RecordingVersion.UNKNOWN
            else -> RecordingVersion.ORIGINAL
        }

        return ClassifiedTrackMetadata(
            recordingVersion = version,
            vocalType = vocalType,
            cleanTitle = cleanTitle.ifBlank { trimmedTitle },
            embeddedArtistHint = embeddedHint,
            isLikelyThirdPartyUpload = likelyThirdParty || descriptionAttribution,
        )
    }

    private fun analyzeTitleStructure(
        title: String,
        normalizedArtist: String,
        description: String,
        isArtistVerified: Boolean,
    ): Triple<String, String?, Boolean> {
        val strippedParentheticals = title.replace(PARENTHETICAL_SUFFIX_REGEX, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { title }

        val parts = SEPARATOR_REGEX.split(strippedParentheticals).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) {
            val descThirdParty = !isArtistVerified && description.isNotBlank() &&
                DESCRIPTION_ORIGINAL_ATTRIBUTION_REGEX.containsMatchIn(description)
            return Triple(strippedParentheticals, null, descThirdParty)
        }

        val left = parts[0]
        val right = parts[1]
        val normLeft = TextNormalizer.normalize(left)
        val normRight = TextNormalizer.normalize(right)

        val artistMatchesLeft = normalizedArtist.isNotBlank() &&
            (normLeft == normalizedArtist || normLeft.contains(normalizedArtist) || normalizedArtist.contains(normLeft))
        val artistMatchesRight = normalizedArtist.isNotBlank() &&
            (normRight == normalizedArtist || normRight.contains(normalizedArtist) || normalizedArtist.contains(normRight))

        // Ignore version tags on the right side like "Song - Zaza Remix" or "Song - Acoustic"
        val rightIsVersionSuffix = REMIX_REGEX.containsMatchIn(right) ||
            COVER_REGEX.containsMatchIn(right) ||
            ACOUSTIC_REGEX.containsMatchIn(right) ||
            EXTENDED_REGEX.containsMatchIn(right) ||
            INSTRUMENTAL_REGEX.containsMatchIn(right) ||
            KARAOKE_REGEX.containsMatchIn(right) ||
            LIVE_REGEX.containsMatchIn(right)

        return when {
            artistMatchesLeft -> Triple(right, left, false)
            artistMatchesRight -> Triple(left, right, false)
            rightIsVersionSuffix -> Triple(left, null, false)
            !isArtistVerified && normalizedArtist.isNotBlank() && normalizedArtist != "unknown artist" -> {
                // Title has "A - B" where neither side matches the uploader's artist handle -> likely re-upload / cover
                Triple(strippedParentheticals, "$left | $right", true)
            }
            else -> Triple(strippedParentheticals, null, false)
        }
    }
}

/**
 * Validates HTTP Content-Type headers on resolved CDN stream URLs so HTML error pages
 * or JSON error bodies returning HTTP 200 are never passed to audio players.
 */
object AudioContentTypeValidator {
    private val REJECTED_PREFIXES = listOf(
        "text/html",
        "text/plain",
        "application/json",
        "application/xml",
        "text/xml",
        "image/",
    )

    fun isRejectedNonAudio(contentType: String?): Boolean {
        val clean = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) return false
        return REJECTED_PREFIXES.any { clean.startsWith(it) }
    }

    fun isVerifiedAudio(contentType: String?): Boolean {
        val clean = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return clean.startsWith("audio/") || clean == "application/ogg" || clean == "application/octet-stream"
    }
}
