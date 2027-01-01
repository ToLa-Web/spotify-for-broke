package com.sonora.music.core.network

/**
 * Strictly matches whether a target URL belongs to the same HTTP(S) origin
 * (scheme + host + effective port) as the configured Sonora backend server.
 *
 * Used to ensure the Sonora JWT Bearer token is never leaked to external
 * music providers, third-party CDNs, or external artwork hosts.
 */
object BackendOriginMatcher {

    private data class ParsedOrigin(
        val scheme: String,
        val host: String,
        val port: Int,
    )

    fun isSameBackendOrigin(targetUrl: String?, backendServerUrl: String?): Boolean {
        val target = parseOrigin(targetUrl) ?: return false
        val backend = parseOrigin(backendServerUrl) ?: return false
        return target == backend
    }

    fun resolveBackendAuthToken(
        targetUrl: String?,
        backendServerUrl: String?,
        accessToken: String?,
    ): String? {
        val token = accessToken?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (isSameBackendOrigin(targetUrl, backendServerUrl)) token else null
    }

    private fun parseOrigin(rawUrl: String?): ParsedOrigin? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val schemeSeparator = trimmed.indexOf("://")
        if (schemeSeparator <= 0) return null

        val scheme = trimmed.substring(0, schemeSeparator).lowercase()
        if (scheme != "http" && scheme != "https") return null

        val afterScheme = trimmed.substring(schemeSeparator + 3)
        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#')).let {
            if (it == -1) afterScheme.length else it
        }
        val authorityRaw = afterScheme.substring(0, authorityEnd)
        if (authorityRaw.isEmpty()) return null

        // Strip optional userinfo (user:pass@host)
        val hostPort = authorityRaw.substringAfterLast('@')
        if (hostPort.isEmpty()) return null

        val host: String
        val explicitPort: Int?
        if (hostPort.startsWith("[")) {
            val closeBracket = hostPort.indexOf(']')
            if (closeBracket <= 1) return null
            host = hostPort.substring(1, closeBracket).lowercase()
            val remainder = hostPort.substring(closeBracket + 1)
            explicitPort = when {
                remainder.isEmpty() -> null
                remainder.startsWith(":") -> remainder.substring(1).toIntOrNull() ?: return null
                else -> return null
            }
        } else {
            val colonIdx = hostPort.lastIndexOf(':')
            if (colonIdx >= 0) {
                host = hostPort.substring(0, colonIdx).lowercase()
                explicitPort = hostPort.substring(colonIdx + 1).toIntOrNull() ?: return null
            } else {
                host = hostPort.lowercase()
                explicitPort = null
            }
        }

        if (host.isEmpty() || host.any { it.isWhitespace() }) return null
        val effectivePort = explicitPort ?: if (scheme == "https") 443 else 80
        if (effectivePort !in 1..65535) return null

        return ParsedOrigin(scheme = scheme, host = host, port = effectivePort)
    }
}
