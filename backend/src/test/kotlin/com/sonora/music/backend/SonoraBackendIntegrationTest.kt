package com.sonora.music.backend

import com.fasterxml.jackson.databind.ObjectMapper
import com.sonora.music.backend.config.SonoraProperties
import com.sonora.music.backend.service.HistoryDto
import com.sonora.music.backend.service.LikeDto
import com.sonora.music.backend.service.PlaybackStateDto
import com.sonora.music.backend.service.PlaylistDto
import com.sonora.music.backend.service.SyncRequest
import com.sonora.music.backend.web.LoginPayload
import com.sonora.music.backend.web.PlaylistUpsertPayload
import com.sonora.music.backend.web.RegisterPayload
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SonoraBackendIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var sonoraProperties: SonoraProperties

    @Test
    fun protectedEndpointsRejectUnauthenticatedAccessAndSecretsAreRedacted() {
        mockMvc.perform(get("/api/tracks")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/playlists")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/stream/nonexistent-id")).andExpect(status().isUnauthorized)
        mockMvc.perform(
            post("/api/sync")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"),
        ).andExpect(status().isUnauthorized)

        val sampleProps = SonoraProperties(
            security = SonoraProperties.SecurityProperties(jwtSecret = "top-secret-jwt-value"),
            providers = SonoraProperties.ProvidersProperties(
                audius = SonoraProperties.AudiusProperties(apiKey = "audius-secret-key", bearerToken = "audius-secret-bearer"),
                jamendo = SonoraProperties.JamendoProperties(clientId = "jamendo-secret-id", clientSecret = "jamendo-secret-val"),
            ),
        )
        val rendered = sampleProps.toString()
        assertFalse(rendered.contains("top-secret-jwt-value"))
        assertFalse(rendered.contains("audius-secret-key"))
        assertFalse(rendered.contains("audius-secret-bearer"))
        assertFalse(rendered.contains("jamendo-secret-id"))
        assertFalse(rendered.contains("jamendo-secret-val"))
        assertTrue(sonoraProperties.providers.internetArchive.baseUrl.startsWith("https://"))
    }

    @Test
    fun fullEndToEndAuthUploadRangeStreamingAndCrossDeviceSync() {
        // 1. Health endpoint is public
        mockMvc.perform(get("/api/health"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("UP"))

        // 2. Protected endpoints reject unauthenticated access
        mockMvc.perform(get("/api/tracks"))
            .andExpect(status().isUnauthorized)

        // 3. Register and Login
        val regBody = objectMapper.writeValueAsString(
            RegisterPayload("alex_music", "alex@sonora.local", "SuperSecret123"),
        )
        val regRes = mockMvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(regBody),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.accessToken").isNotEmpty)
            .andExpect(jsonPath("$.user.username").value("alex_music"))
            .andReturn()

        val loginBody = objectMapper.writeValueAsString(LoginPayload("alex_music", "SuperSecret123"))
        val loginRes = mockMvc.perform(
            post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(loginBody),
        )
            .andExpect(status().isOk)
            .andReturn()

        val token = objectMapper.readTree(loginRes.response.contentAsString).get("accessToken").asText()
        assertTrue(token.isNotBlank())
        assertTrue(regRes.response.contentAsString.contains("alex@sonora.local"))

        // 4. Upload real WAV audio file
        val wavBytes = generateTestWav(sampleRate = 44100, durationSeconds = 1)
        val multipartFile = MockMultipartFile("file", "aurora_test.wav", "audio/wav", wavBytes)
        val uploadRes = mockMvc.perform(
            multipart("/api/tracks/upload")
                .file(multipartFile)
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token"),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.format").value("WAV"))
            .andReturn()

        val trackId = objectMapper.readTree(uploadRes.response.contentAsString).get("id").asText()

        // 5. Verify HTTP Range streaming (206 Partial Content + async dispatch + full 200 OK + 416)
        val rangeStart = 100
        val rangeEnd = 1099
        val rangeAsync = mockMvc.perform(
            get("/api/stream/$trackId")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .header(HttpHeaders.RANGE, "bytes=$rangeStart-$rangeEnd"),
        )
            .andExpect(request().asyncStarted())
            .andReturn()

        val rangeRes = mockMvc.perform(asyncDispatch(rangeAsync))
            .andExpect(status().isPartialContent)
            .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
            .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes $rangeStart-$rangeEnd/${wavBytes.size}"))
            .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 1000L))
            .andReturn()

        val streamedSlice = rangeRes.response.contentAsByteArray
        assertArrayEquals(wavBytes.copyOfRange(rangeStart, rangeEnd + 1), streamedSlice)

        // Full 200 OK async stream dispatch (also verifies DispatcherType.ASYNC authorization)
        val fullAsync = mockMvc.perform(
            get("/api/stream/$trackId")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token"),
        )
            .andExpect(request().asyncStarted())
            .andReturn()

        val fullRes = mockMvc.perform(asyncDispatch(fullAsync))
            .andExpect(status().isOk)
            .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
            .andReturn()
        assertArrayEquals(wavBytes, fullRes.response.contentAsByteArray)

        // Unauthenticated stream access still rejected with 401
        mockMvc.perform(get("/api/stream/$trackId"))
            .andExpect(status().isUnauthorized)

        // Invalid range -> 416
        mockMvc.perform(
            get("/api/stream/$trackId")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .header(HttpHeaders.RANGE, "bytes=${wavBytes.size + 100}-${wavBytes.size + 500}"),
        )
            .andExpect(status().isRequestedRangeNotSatisfiable)

        // 6. Playlist CRUD
        val plCreate = mockMvc.perform(
            post("/api/playlists")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(PlaylistUpsertPayload("Road Trip", "Highway hi-fi", listOf(trackId)))),
        )
            .andExpect(status().isCreated)
            .andReturn()
        val playlistId = objectMapper.readTree(plCreate.response.contentAsString).get("id").asText()

        mockMvc.perform(
            put("/api/playlists/$playlistId")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(PlaylistUpsertPayload("Road Trip 2026", "Updated", listOf(trackId)))),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Road Trip 2026"))

        // 7. Cross-Device Sync: Samsung Android pushes a like, playlist, history, and last playback position
        val now = System.currentTimeMillis()
        val androidPlaylistId = UUID.randomUUID().toString()
        val androidSync = SyncRequest(
            deviceId = "android-galaxy-s25",
            lastSyncedAt = 0L,
            playlists = listOf(
                PlaylistDto(
                    id = androidPlaylistId,
                    name = "Galaxy Commute",
                    description = "From phone",
                    trackIds = listOf(trackId),
                    createdAt = now,
                    updatedAt = now,
                ),
            ),
            likes = listOf(LikeDto(trackId = trackId, likedAt = now, updatedAt = now, deletedAt = null)),
            history = listOf(HistoryDto(id = UUID.randomUUID().toString(), trackId = trackId, playedAt = now)),
            playbackState = PlaybackStateDto(
                currentTrackId = trackId,
                queueTrackIds = listOf(trackId),
                positionMs = 37_250L,
                shuffleEnabled = true,
                repeatMode = "ALL",
                volume = 0.8f,
                updatedAt = now,
                deviceId = "android-galaxy-s25",
            ),
        )

        mockMvc.perform(
            post("/api/sync")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(androidSync)),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.tracks.length()").value(1))
            .andExpect(jsonPath("$.likes.length()").value(1))

        // 8. Windows Desktop syncs and receives the exact like, playlist, history, and resume position from Android!
        val windowsSyncRes = mockMvc.perform(
            post("/api/sync")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SyncRequest(deviceId = "windows-pc"))),
        )
            .andExpect(status().isOk)
            .andReturn()

        val root = objectMapper.readTree(windowsSyncRes.response.contentAsString)
        assertEquals(37_250L, root.get("playbackState").get("positionMs").asLong())
        assertEquals(trackId, root.get("playbackState").get("currentTrackId").asText())
        assertTrue(root.get("playlists").any { it.get("name").asText() == "Galaxy Commute" })
        assertTrue(root.get("likes").any { it.get("trackId").asText() == trackId && it.get("deletedAt").isNull })
        assertEquals(1, root.get("history").size())
    }

    private fun generateTestWav(sampleRate: Int, durationSeconds: Int): ByteArray {
        val channels = 2
        val bitsPerSample = 16
        val numSamples = sampleRate * durationSeconds
        val dataSize = numSamples * channels * (bitsPerSample / 8)
        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataSize)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * channels * (bitsPerSample / 8))
            putShort((channels * (bitsPerSample / 8)).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray())
            putInt(dataSize)
        }
        out.write(header.array())
        val pcm = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until numSamples) {
            val v = (sin(2.0 * PI * 440.0 * i / sampleRate) * 10_000).toInt().toShort()
            pcm.putShort(v)
            pcm.putShort(v)
        }
        out.write(pcm.array())
        return out.toByteArray()
    }
}
