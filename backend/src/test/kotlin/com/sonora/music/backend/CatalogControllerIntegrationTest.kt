package com.sonora.music.backend

import com.fasterxml.jackson.databind.ObjectMapper
import com.sonora.music.backend.provider.CatalogSearchResponseDto
import com.sonora.music.backend.provider.ExternalCollectionDto
import com.sonora.music.backend.provider.ExternalTrackDto
import com.sonora.music.backend.provider.LicenseInfoDto
import com.sonora.music.backend.provider.MusicProvider
import com.sonora.music.backend.provider.ProviderErrorDto
import com.sonora.music.backend.provider.ProviderNotFoundException
import com.sonora.music.backend.provider.ProviderRateLimitException
import com.sonora.music.backend.provider.ProviderStatusDto
import com.sonora.music.backend.provider.ResolvedStreamDto
import com.sonora.music.backend.service.CatalogService
import com.sonora.music.backend.web.RegisterPayload
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogControllerIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @MockitoBean
    private lateinit var catalogService: CatalogService

    private fun obtainJwt(username: String): String {
        val regBody = objectMapper.writeValueAsString(
            RegisterPayload(username, "$username@sonora.local", "StrongPass123"),
        )
        val res = mockMvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(regBody),
        )
            .andExpect(status().isCreated)
            .andReturn()
        return objectMapper.readTree(res.response.contentAsString).get("accessToken").asText()
    }

    @Test
    fun catalogEndpointsEnforceJwtReturnNormalizedDataAndMapProviderErrors() {
        // 1. Unauthenticated requests rejected with 401
        mockMvc.perform(get("/api/catalog/providers")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/catalog/search").param("q", "jazz")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/catalog/trending")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/catalog/audius/tracks/t1/stream-url")).andExpect(status().isUnauthorized)

        val jwt = obtainJwt("catalog_tester")

        // 2. GET /api/catalog/providers exposes status only (no secrets)
        `when`(catalogService.listProviders()).thenReturn(
            listOf(
                ProviderStatusDto("audius", "Audius", true, true, true, false),
                ProviderStatusDto("jamendo", "Jamendo", true, true, true, true),
                ProviderStatusDto("internet_archive", "Internet Archive", true, false, true, true),
            ),
        )
        val provRes = mockMvc.perform(
            get("/api/catalog/providers").header(HttpHeaders.AUTHORIZATION, "Bearer $jwt"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].id").value("audius"))
            .andReturn()
        val provJson = provRes.response.contentAsString
        assertFalse(provJson.contains("apiKey", ignoreCase = true))
        assertFalse(provJson.contains("clientSecret", ignoreCase = true))
        assertFalse(provJson.contains("bearerToken", ignoreCase = true))

        // 3. GET /api/catalog/search with partial provider error
        val sampleTrack = ExternalTrackDto(
            provider = "jamendo",
            externalId = "1348700",
            title = "Rainbow",
            artist = "Alexander Morozov",
            album = "Planet Bubus",
            durationMs = 145_000,
            format = "MP3",
            artworkUrl = "https://usercontent.jamendo.com/sample.jpg",
            license = LicenseInfoDto(
                name = "CC BY-NC-ND 3.0",
                url = "http://creativecommons.org/licenses/by-nc-nd/3.0/",
                attribution = "\"Rainbow\" by Alexander Morozov — Jamendo (CC BY-NC-ND 3.0)",
                downloadAllowed = true,
                commercialUseAllowed = false,
            ),
        )
        `when`(catalogService.searchTracks("ambient", listOf("audius", "jamendo"), 10, 0)).thenReturn(
            CatalogSearchResponseDto(
                query = "ambient",
                limit = 10,
                offset = 0,
                providersQueried = listOf("audius", "jamendo"),
                tracks = listOf(sampleTrack),
                errors = listOf(ProviderErrorDto("audius", "TIMEOUT", "Audius timed out")),
            ),
        )
        mockMvc.perform(
            get("/api/catalog/search")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $jwt")
                .param("q", "ambient")
                .param("providers", "audius,jamendo")
                .param("limit", "10")
                .param("offset", "0"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.tracks[0].title").value("Rainbow"))
            .andExpect(jsonPath("$.tracks[0].license.name").value("CC BY-NC-ND 3.0"))
            .andExpect(jsonPath("$.errors[0].provider").value("audius"))

        // 4. GET /api/catalog/{provider}/tracks/{externalId}/stream-url returns direct CDN stream
        `when`(catalogService.resolveStreamUrl("audius", "Al6w0qR")).thenReturn(
            ResolvedStreamDto(
                provider = "audius",
                externalId = "Al6w0qR",
                streamUrl = "https://creatornode.audius.co/tracks/cidstream/abc",
                format = "MP3",
                mimeType = "audio/mpeg",
                bitrateKbps = 320,
                directCdn = true,
            ),
        )
        mockMvc.perform(
            get("/api/catalog/audius/tracks/Al6w0qR/stream-url")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $jwt"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.directCdn").value(true))
            .andExpect(jsonPath("$.streamUrl").value("https://creatornode.audius.co/tracks/cidstream/abc"))

        // 5. GET /api/catalog/{provider}/items/{externalId}
        `when`(catalogService.getCollectionItems("internet_archive", "gd77-05-08")).thenReturn(
            ExternalCollectionDto(
                provider = "internet_archive",
                externalId = "gd77-05-08",
                title = "Live at Barton Hall",
                artist = "Grateful Dead",
                tracks = listOf(sampleTrack.copy(provider = "internet_archive", externalId = "gd77-05-08::d1t01.mp3")),
            ),
        )
        mockMvc.perform(
            get("/api/catalog/internet_archive/items/gd77-05-08")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $jwt"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.tracks.length()").value(1))

        // 6. Rate-limit & NotFound error mapping
        `when`(catalogService.getTrackDetails("audius", "missing"))
            .thenThrow(ProviderNotFoundException(MusicProvider.AUDIUS, "Track not found"))
        mockMvc.perform(
            get("/api/catalog/audius/tracks/missing").header(HttpHeaders.AUTHORIZATION, "Bearer $jwt"),
        ).andExpect(status().isNotFound)

        `when`(catalogService.resolveStreamUrl("jamendo", "throttled"))
            .thenThrow(ProviderRateLimitException(MusicProvider.JAMENDO, retryAfterSeconds = 60))
        mockMvc.perform(
            get("/api/catalog/jamendo/tracks/throttled/stream-url").header(HttpHeaders.AUTHORIZATION, "Bearer $jwt"),
        )
            .andExpect(status().isTooManyRequests)
            .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
    }
}
