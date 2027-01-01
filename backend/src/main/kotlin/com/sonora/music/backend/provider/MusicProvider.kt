package com.sonora.music.backend.provider

enum class MusicProvider(
    val id: String,
    val displayName: String,
) {
    AUDIUS("audius", "Audius"),
    JAMENDO("jamendo", "Jamendo"),
    INTERNET_ARCHIVE("internet_archive", "Internet Archive");

    companion object {
        fun fromId(raw: String?): MusicProvider? {
            val normalized = raw?.trim()?.lowercase()?.replace('-', '_') ?: return null
            return when (normalized) {
                "audius" -> AUDIUS
                "jamendo" -> JAMENDO
                "internet_archive", "archive", "archive.org" -> INTERNET_ARCHIVE
                else -> null
            }
        }
    }
}
