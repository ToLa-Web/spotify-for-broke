package com.sonora.music.android

import com.sonora.music.android.playback.SonoraStreamAuthHolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AndroidStreamAuthTest {

    @Test
    fun streamAuthHolderOnlyAuthorizesConfiguredSonoraBackend() {
        SonoraStreamAuthHolder.setAuthContext(
            serverUrl = "http://192.168.1.50:8080",
            accessToken = "sonora-jwt-token-123",
        )
        SonoraStreamAuthHolder.setExternalStreamHeaders(null, emptyMap())

        // Own backend stream -> receives Bearer token
        assertEquals(
            "Bearer sonora-jwt-token-123",
            SonoraStreamAuthHolder.authorizationHeaderFor("http://192.168.1.50:8080/api/stream/track-1"),
        )

        // External music providers & CDNs -> NEVER receive Sonora JWT
        assertNull(SonoraStreamAuthHolder.authorizationHeaderFor("https://api.audius.co/v1/tracks/abc/stream"))
        assertNull(SonoraStreamAuthHolder.authorizationHeaderFor("https://mp3d.jamendo.com/track/456"))
        assertNull(SonoraStreamAuthHolder.authorizationHeaderFor("https://archive.org/download/item/song.mp3"))
        assertNull(SonoraStreamAuthHolder.authorizationHeaderFor("http://192.168.1.50:9000/api/stream/track-1"))
        assertNull(SonoraStreamAuthHolder.authorizationHeaderFor("content://media/external/audio/media/9"))

        // Sign out clears token
        SonoraStreamAuthHolder.setAuthContext("http://192.168.1.50:8080", null)
        assertNull(SonoraStreamAuthHolder.authorizationHeaderFor("http://192.168.1.50:8080/api/stream/track-1"))
    }

    @Test
    fun externalStreamHeadersAreScopedToExternalOriginAndNeverLeakJwtOrAuth() {
        SonoraStreamAuthHolder.setAuthContext(
            serverUrl = "http://192.168.1.50:8080",
            accessToken = "sonora-jwt-secret",
        )
        SonoraStreamAuthHolder.setExternalStreamHeaders(
            streamUrl = "https://creatornode.audius.co/content/abc",
            headers = mapOf(
                "Accept" to "audio/mpeg",
                "Authorization" to "Bearer evil-leak",
                "Cookie" to "session=bad",
            ),
        )

        // Own backend receives ONLY Sonora JWT (never external headers)
        val backendHeaders = SonoraStreamAuthHolder.requestHeadersFor("http://192.168.1.50:8080/api/stream/track-1")
        assertEquals(mapOf("Authorization" to "Bearer sonora-jwt-secret"), backendHeaders)

        // Matching external origin receives ONLY sanitized non-auth headers (never Sonora JWT, never Cookie)
        val externalHeaders = SonoraStreamAuthHolder.requestHeadersFor("https://creatornode.audius.co/content/abc?range=0")
        assertEquals(mapOf("Accept" to "audio/mpeg"), externalHeaders)
        assertNull(externalHeaders["Authorization"])
        assertNull(externalHeaders["Cookie"])

        // Different external origin (e.g. after cross-origin redirect) receives no headers at all
        val redirectedHeaders = SonoraStreamAuthHolder.requestHeadersFor("https://other-cdn.example.com/file.mp3")
        assertTrue(redirectedHeaders.isEmpty())

        SonoraStreamAuthHolder.setExternalStreamHeaders(null, emptyMap())
        SonoraStreamAuthHolder.setAuthContext("", null)
    }
}
