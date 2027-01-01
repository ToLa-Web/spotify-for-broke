package com.sonora.music.backend.provider

data class ResolvedStreamDto(
    val provider: String,
    val externalId: String,
    val streamUrl: String,
    val format: String = "MP3",
    val mimeType: String = "audio/mpeg",
    val bitrateKbps: Int = 0,
    val directCdn: Boolean = true,
    val expiresAtEpochMs: Long? = null,
    val requiredHeaders: Map<String, String> = emptyMap(),
    val resolvedTitle: String? = null,
    val resolvedArtist: String? = null,
    val resolvedDurationMs: Long = 0L,
    val contentVerified: Boolean = false,
)
