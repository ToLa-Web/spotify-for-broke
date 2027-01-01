package com.sonora.music.backend

import com.fasterxml.jackson.databind.ObjectMapper
import com.sonora.music.backend.domain.TrackSourceType
import com.sonora.music.backend.provider.AudiusProviderClient
import com.sonora.music.backend.provider.ExternalTrackDto
import com.sonora.music.backend.provider.InternetArchiveProviderClient
import com.sonora.music.backend.provider.JamendoProviderClient
import com.sonora.music.backend.provider.LicenseInfoDto
import com.sonora.music.backend.provider.MusicProvider
import com.sonora.music.backend.provider.ProviderRateLimitException
import com.sonora.music.backend.provider.ProviderUnavailableException
import com.sonora.music.backend.repository.TrackRepository
import com.sonora.music.backend.service.HistoryDto
import com.sonora.music.backend.service.LikeDto
import com.sonora.music.backend.service.PlaybackStateDto
import com.sonora.music.backend.service.PlaylistDto
import com.sonora.music.backend.service.SyncRequest
import com.sonora.music.backend.web.PlaylistUpsertPayload
import com.sonora.music.backend.web.RegisterPayload
import com.sonora.music.backend.web.SaveExternalTrackPayload
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.sql.DriverManager
import java.sql.SQLException
import java.util.UUID
import kotlin.math.PI
import kotlin.math.sin

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ExternalTrackDomainIntegrationTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @Autowired
    private lateinit var trackRepository: TrackRepository

    @MockitoBean
    private lateinit var audiusProviderClient: AudiusProviderClient

    @MockitoBean
    private lateinit var jamendoProviderClient: JamendoProviderClient

    @MockitoBean
    private lateinit var internetArchiveProviderClient: InternetArchiveProviderClient

    @BeforeEach
    fun configureProviderStubs() {
        `when`(audiusProviderClient.provider).thenReturn(MusicProvider.AUDIUS)
        `when`(audiusProviderClient.isEnabled()).thenReturn(true)
        `when`(audiusProviderClient.requiresCredentials).thenReturn(true)

        `when`(jamendoProviderClient.provider).thenReturn(MusicProvider.JAMENDO)
        `when`(jamendoProviderClient.isEnabled()).thenReturn(true)
        `when`(jamendoProviderClient.requiresCredentials).thenReturn(true)

        `when`(internetArchiveProviderClient.provider).thenReturn(MusicProvider.INTERNET_ARCHIVE)
        `when`(internetArchiveProviderClient.isEnabled()).thenReturn(true)
        `when`(internetArchiveProviderClient.requiresCredentials).thenReturn(false)
    }

    @Test
    fun flywayV2MigratesPopulatedV1DatabasePreservesLocalTracksAndEnforcesConstraints() {
        val dbUrl = "jdbc:h2:mem:sonora_v1_to_v2_${UUID.randomUUID().toString().replace("-", "")};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"

        // 1. Migrate strictly to V1
        val v1Flyway = Flyway.configure()
            .dataSource(dbUrl, "sa", "")
            .locations("classpath:db/migration")
            .target("1")
            .load()
        val v1Result = v1Flyway.migrate()
        assertEquals(1, v1Result.migrationsExecuted)

        // 2. Populate existing user and local track on V1 schema
        DriverManager.getConnection(dbUrl, "sa", "").use { conn ->
            val now = System.currentTimeMillis()
            conn.createStatement().use { st ->
                st.execute(
                    """
                    INSERT INTO users (id, username, email, password_hash, role, created_at, updated_at)
                    VALUES ('u1', 'legacy_user', 'legacy@sonora.local', 'hash', 'USER', $now, $now),
                           ('u2', 'second_user', 'second@sonora.local', 'hash', 'USER', $now, $now)
                    """.trimIndent(),
                )
                st.execute(
                    """
                    INSERT INTO tracks (
                        id, owner_id, title, artist, album, album_artist, genre, track_number,
                        release_year, duration_ms, format, bitrate_kbps, sample_rate_hz,
                        file_path, file_size_bytes, content_hash, cover_art_path, added_at, updated_at
                    ) VALUES (
                        'local-1', 'u1', 'Legacy FLAC Track', 'Analog Artist', 'Vault', 'Analog Artist',
                        'Jazz', 1, 2024, 240000, 'FLAC', 900, 44100,
                        '/data/media/legacy.flac', 28000000, 'hash123', '/data/covers/c1.jpg', $now, $now
                    )
                    """.trimIndent(),
                )
            }
        }

        // 3. Apply V2 migration on top of populated V1 DB
        val v2Flyway = Flyway.configure()
            .dataSource(dbUrl, "sa", "")
            .locations("classpath:db/migration")
            .load()
        val v2Result = v2Flyway.migrate()
        assertEquals(1, v2Result.migrationsExecuted)

        // 4. Verify existing local track survived intact with source_type = 'LOCAL'
        DriverManager.getConnection(dbUrl, "sa", "").use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT title, file_path, source_type, provider, external_id FROM tracks WHERE id = 'local-1'").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("Legacy FLAC Track", rs.getString("title"))
                    assertEquals("/data/media/legacy.flac", rs.getString("file_path"))
                    assertEquals("LOCAL", rs.getString("source_type"))
                    assertNull(rs.getString("provider"))
                    assertNull(rs.getString("external_id"))
                }

                val now = System.currentTimeMillis()
                // Second local track for same user (both have NULL provider/external_id) MUST succeed
                st.execute(
                    """
                    INSERT INTO tracks (
                        id, owner_id, title, artist, album, album_artist, file_path, source_type, added_at, updated_at
                    ) VALUES ('local-2', 'u1', 'Second Local', 'A', 'B', 'A', '/data/media/two.mp3', 'LOCAL', $now, $now)
                    """.trimIndent(),
                )

                // Valid external track with NULL file_path MUST succeed
                st.execute(
                    """
                    INSERT INTO tracks (
                        id, owner_id, title, artist, album, album_artist, file_path, source_type, provider, external_id, added_at, updated_at
                    ) VALUES ('ext-u1', 'u1', 'Online Song', 'Artist', 'Audius', 'Artist', NULL, 'EXTERNAL', 'audius', 'aud-1', $now, $now)
                    """.trimIndent(),
                )

                // Different owner saving same external track MUST succeed
                st.execute(
                    """
                    INSERT INTO tracks (
                        id, owner_id, title, artist, album, album_artist, file_path, source_type, provider, external_id, added_at, updated_at
                    ) VALUES ('ext-u2', 'u2', 'Online Song', 'Artist', 'Audius', 'Artist', NULL, 'EXTERNAL', 'audius', 'aud-1', $now, $now)
                    """.trimIndent(),
                )

                // Duplicate (owner_id, provider, external_id) MUST fail UNIQUE constraint
                assertThrows(SQLException::class.java) {
                    st.execute(
                        """
                        INSERT INTO tracks (
                            id, owner_id, title, artist, album, album_artist, file_path, source_type, provider, external_id, added_at, updated_at
                        ) VALUES ('ext-u1-dup', 'u1', 'Dup', 'Artist', 'Audius', 'Artist', NULL, 'EXTERNAL', 'audius', 'aud-1', $now, $now)
                        """.trimIndent(),
                    )
                }

                // LOCAL track with NULL file_path MUST fail CHECK constraint
                assertThrows(SQLException::class.java) {
                    st.execute(
                        """
                        INSERT INTO tracks (
                            id, owner_id, title, artist, album, album_artist, file_path, source_type, added_at, updated_at
                        ) VALUES ('bad-local', 'u1', 'Bad Local', 'A', 'B', 'A', NULL, 'LOCAL', $now, $now)
                        """.trimIndent(),
                    )
                }

                // EXTERNAL track with unknown provider MUST fail CHECK constraint
                assertThrows(SQLException::class.java) {
                    st.execute(
                        """
                        INSERT INTO tracks (
                            id, owner_id, title, artist, album, album_artist, file_path, source_type, provider, external_id, added_at, updated_at
                        ) VALUES ('bad-prov', 'u1', 'Bad Prov', 'A', 'B', 'A', NULL, 'EXTERNAL', 'unknown_svc', 'x1', $now, $now)
                        """.trimIndent(),
                    )
                }

                // EXTERNAL track with non-null file_path MUST fail CHECK constraint
                assertThrows(SQLException::class.java) {
                    st.execute(
                        """
                        INSERT INTO tracks (
                            id, owner_id, title, artist, album, album_artist, file_path, source_type, provider, external_id, added_at, updated_at
                        ) VALUES ('bad-ext-file', 'u1', 'Bad Ext', 'A', 'B', 'A', '/illegal.mp3', 'EXTERNAL', 'audius', 'x2', $now, $now)
                        """.trimIndent(),
                    )
                }
            }
        }
    }

    @Test
    fun saveExternalTracksAcrossAllThreeProvidersEnforcesIdempotencyOwnershipPlaylistsLikesAndSync() {
        val (userAId, tokenA) = registerUser("phase3_user_a_${UUID.randomUUID().toString().take(6)}")
        val (userBId, tokenB) = registerUser("phase3_user_b_${UUID.randomUUID().toString().take(6)}")

        // Stub authoritative provider metadata (including temporary directStreamUrl that MUST NOT be persisted)
        `when`(audiusProviderClient.getTrackDetails("Al6w0qR")).thenReturn(
            ExternalTrackDto(
                provider = "audius",
                externalId = "Al6w0qR",
                title = "Waiting Game",
                artist = "Zonii",
                genre = "House",
                year = 2026,
                durationMs = 230_000L,
                format = "MP3",
                bitrateKbps = 320,
                artworkUrl = "https://audius-cdn.example/480x480.jpg",
                pageUrl = "https://audius.co/zonii/waiting-game",
                directStreamUrl = "https://creatornode.audius.co/ephemeral-signed-url",
                isStreamable = true,
                license = LicenseInfoDto(
                    name = "Audius Stream",
                    url = "https://audius.co/zonii/waiting-game",
                    attribution = "\"Waiting Game\" by Zonii on Audius",
                ),
            ),
        )
        `when`(jamendoProviderClient.getTrackDetails("1348700")).thenReturn(
            ExternalTrackDto(
                provider = "jamendo",
                externalId = "1348700",
                title = "Rainbow",
                artist = "Alexander Morozov",
                album = "Planet Bubus",
                genre = "Ambient",
                year = 2016,
                durationMs = 145_000L,
                format = "MP3",
                bitrateKbps = 192,
                artworkUrl = "https://usercontent.jamendo.com/alb159132.jpg",
                pageUrl = "https://www.jamendo.com/track/1348700",
                directStreamUrl = "https://prod-1.storage.jamendo.com/ephemeral",
                isStreamable = true,
                license = LicenseInfoDto(
                    name = "CC BY-NC-ND 3.0",
                    url = "http://creativecommons.org/licenses/by-nc-nd/3.0/",
                    attribution = "\"Rainbow\" by Alexander Morozov — Jamendo (CC BY-NC-ND 3.0)",
                    downloadAllowed = true,
                    commercialUseAllowed = false,
                ),
            ),
        )
        val archiveCanonicalTrack = ExternalTrackDto(
            provider = "internet_archive",
            externalId = "gd77-05-08::d1t01.mp3",
            title = "Minglewood Blues",
            artist = "Grateful Dead",
            album = "Live at Barton Hall 1977",
            trackNumber = 1,
            year = 1977,
            durationMs = 381_000L,
            format = "MP3",
            bitrateKbps = 192,
            artworkUrl = "https://archive.org/services/img/gd77-05-08",
            pageUrl = "https://archive.org/details/gd77-05-08",
            directStreamUrl = "https://ia800100.us.archive.org/ephemeral.mp3",
            isStreamable = true,
            license = LicenseInfoDto(
                name = "Internet Archive Public Audio",
                attribution = "\"Live at Barton Hall 1977\" by Grateful Dead — Internet Archive",
            ),
        )
        `when`(internetArchiveProviderClient.getTrackDetails("gd77-05-08")).thenReturn(archiveCanonicalTrack)
        `when`(internetArchiveProviderClient.getTrackDetails("gd77-05-08::d1t01.mp3")).thenReturn(archiveCanonicalTrack)

        // 1. Unauthenticated save rejected
        mockMvc.perform(
            post("/api/catalog/tracks/save")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("audius", "Al6w0qR"))),
        ).andExpect(status().isUnauthorized)

        // 2. Save Audius track -> 201 Created
        val audiusSave1 = mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("audius", "Al6w0qR"))),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.title").value("Waiting Game"))
            .andExpect(jsonPath("$.artist").value("Zonii"))
            .andExpect(jsonPath("$.sourceType").value("EXTERNAL"))
            .andExpect(jsonPath("$.provider").value("audius"))
            .andExpect(jsonPath("$.externalId").value("Al6w0qR"))
            .andExpect(jsonPath("$.externalArtworkUrl").value("https://audius-cdn.example/480x480.jpg"))
            .andExpect(jsonPath("$.hasCoverArt").value(false))
            .andReturn()
        val audiusTrackIdA = objectMapper.readTree(audiusSave1.response.contentAsString).get("id").asText()

        // Verify stored entity has NULL file_path and does NOT persist temporary CDN URL
        val storedAudius = trackRepository.findByIdAndOwnerId(audiusTrackIdA, userAId)!!
        assertEquals(TrackSourceType.EXTERNAL, storedAudius.sourceType)
        assertNull(storedAudius.filePath)
        assertFalse(audiusSave1.response.contentAsString.contains("ephemeral-signed-url"))

        // 3. Idempotent re-save by same user -> 200 OK, exact same ID, zero duplicate row, no redundant provider call
        val audiusSave2 = mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("audius", "Al6w0qR"))),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(audiusTrackIdA))
            .andReturn()
        assertEquals(audiusTrackIdA, objectMapper.readTree(audiusSave2.response.contentAsString).get("id").asText())
        verify(audiusProviderClient, times(1)).getTrackDetails("Al6w0qR")

        // 4. Different user saves the SAME Audius track -> 201 Created with distinct owned record
        val audiusSaveUserB = mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenB")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("audius", "Al6w0qR"))),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.provider").value("audius"))
            .andReturn()
        val audiusTrackIdB = objectMapper.readTree(audiusSaveUserB.response.contentAsString).get("id").asText()
        assertNotEquals(audiusTrackIdA, audiusTrackIdB)
        assertNull(trackRepository.findByIdAndOwnerId(audiusTrackIdA, userBId))

        // User B cannot access User A's saved track via cover or stream endpoints
        mockMvc.perform(get("/api/tracks/$audiusTrackIdA/cover").header(HttpHeaders.AUTHORIZATION, "Bearer $tokenB"))
            .andExpect(status().isNotFound)
        mockMvc.perform(get("/api/stream/$audiusTrackIdA").header(HttpHeaders.AUTHORIZATION, "Bearer $tokenB"))
            .andExpect(status().isNotFound)

        // 5. Save Jamendo track -> preserves CC license info
        val jamendoSave = mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("jamendo", "1348700"))),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.provider").value("jamendo"))
            .andExpect(jsonPath("$.licenseInfo").value(org.hamcrest.Matchers.containsString("CC BY-NC-ND 3.0")))
            .andReturn()
        val jamendoTrackIdA = objectMapper.readTree(jamendoSave.response.contentAsString).get("id").asText()

        // 6. Save Internet Archive track via item-level ID, then again via canonical track ID -> idempotent!
        val archiveSave1 = mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("internet_archive", "gd77-05-08"))),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.provider").value("internet_archive"))
            .andExpect(jsonPath("$.externalId").value("gd77-05-08::d1t01.mp3"))
            .andReturn()
        val archiveTrackIdA = objectMapper.readTree(archiveSave1.response.contentAsString).get("id").asText()

        mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("internet_archive", "gd77-05-08::d1t01.mp3"))),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(archiveTrackIdA))

        // 7. Local-file streaming endpoint MUST safely reject external tracks (never read null file_path)
        mockMvc.perform(
            get("/api/stream/$audiusTrackIdA").header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA"),
        ).andExpect(status().isBadRequest)

        // 8. Existing local music upload & Range streaming STILL work alongside saved external tracks
        val wavBytes = generateWav()
        val localUpload = mockMvc.perform(
            multipart("/api/tracks/upload")
                .file(MockMultipartFile("file", "local_phase3.wav", "audio/wav", wavBytes))
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA"),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.sourceType").value("LOCAL"))
            .andReturn()
        val localTrackIdA = objectMapper.readTree(localUpload.response.contentAsString).get("id").asText()

        val localStreamAsync = mockMvc.perform(
            get("/api/stream/$localTrackIdA")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA")
                .header(HttpHeaders.RANGE, "bytes=0-511"),
        )
            .andExpect(request().asyncStarted())
            .andReturn()
        mockMvc.perform(asyncDispatch(localStreamAsync))
            .andExpect(status().isPartialContent)
            .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 512L))

        // 9. GET /api/tracks returns all 4 tracks for User A (3 external + 1 local) and supports search
        mockMvc.perform(get("/api/tracks").header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(4))

        mockMvc.perform(get("/api/tracks").param("q", "jamendo").header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(jamendoTrackIdA))

        // 10. Playlists, Liked Tracks, History, PlaybackState, and Cross-Device Sync with mixed local + external tracks
        val mixedTrackIds = listOf(localTrackIdA, audiusTrackIdA, jamendoTrackIdA, archiveTrackIdA)
        mockMvc.perform(
            post("/api/playlists")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(PlaylistUpsertPayload("Hybrid Mix", "Local + Online", mixedTrackIds))),
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.trackIds.length()").value(4))

        val now = System.currentTimeMillis()
        val syncPush = SyncRequest(
            deviceId = "samsung-galaxy",
            playlists = listOf(
                PlaylistDto(
                    id = UUID.randomUUID().toString(),
                    name = "Synced Online Favorites",
                    trackIds = listOf(audiusTrackIdA, jamendoTrackIdA),
                    createdAt = now,
                    updatedAt = now,
                ),
            ),
            likes = listOf(
                LikeDto(trackId = audiusTrackIdA, likedAt = now, updatedAt = now),
                LikeDto(trackId = localTrackIdA, likedAt = now, updatedAt = now),
            ),
            history = listOf(HistoryDto(id = UUID.randomUUID().toString(), trackId = archiveTrackIdA, playedAt = now)),
            playbackState = PlaybackStateDto(
                currentTrackId = audiusTrackIdA,
                queueTrackIds = mixedTrackIds,
                positionMs = 15_400L,
                updatedAt = now,
                deviceId = "samsung-galaxy",
            ),
        )
        mockMvc.perform(
            post("/api/sync")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(syncPush)),
        ).andExpect(status().isOk)

        // Second device pulls synced external + local tracks, likes, playlists, history, and playback state
        val secondDeviceSync = mockMvc.perform(
            post("/api/sync")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $tokenA")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SyncRequest(deviceId = "windows-desktop"))),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.tracks.length()").value(4))
            .andExpect(jsonPath("$.likes.length()").value(2))
            .andExpect(jsonPath("$.playbackState.currentTrackId").value(audiusTrackIdA))
            .andExpect(jsonPath("$.playbackState.positionMs").value(15_400))
            .andReturn()

        val syncedJson = objectMapper.readTree(secondDeviceSync.response.contentAsString)
        val syncedExternal = syncedJson.get("tracks").first { it.get("id").asText() == jamendoTrackIdA }
        assertEquals("EXTERNAL", syncedExternal.get("sourceType").asText())
        assertEquals("jamendo", syncedExternal.get("provider").asText())
        assertEquals("1348700", syncedExternal.get("externalId").asText())
    }

    @Test
    fun saveExternalTrackHandlesInvalidProviderUnknownTrackNonStreamableAndProviderFailures() {
        val (_, token) = registerUser("phase3_err_${UUID.randomUUID().toString().take(6)}")

        // Invalid provider -> 400
        mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("spotify", "abc"))),
        ).andExpect(status().isBadRequest)

        // Blank externalId -> 400
        mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("audius", "   "))),
        ).andExpect(status().isBadRequest)

        // Unknown external track -> 404
        `when`(audiusProviderClient.getTrackDetails("does-not-exist")).thenReturn(null)
        mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("audius", "does-not-exist"))),
        ).andExpect(status().isNotFound)

        // Non-streamable track -> 502
        `when`(audiusProviderClient.getTrackDetails("gated-1")).thenReturn(
            ExternalTrackDto(provider = "audius", externalId = "gated-1", title = "Gated", artist = "X", isStreamable = false),
        )
        mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("audius", "gated-1"))),
        ).andExpect(status().isBadGateway)

        // Provider unavailable -> 502
        `when`(jamendoProviderClient.getTrackDetails("down-1"))
            .thenThrow(ProviderUnavailableException(MusicProvider.JAMENDO, "Upstream timeout"))
        mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("jamendo", "down-1"))),
        ).andExpect(status().isBadGateway)

        // Provider rate limit -> 429 + Retry-After
        `when`(jamendoProviderClient.getTrackDetails("rate-1"))
            .thenThrow(ProviderRateLimitException(MusicProvider.JAMENDO, retryAfterSeconds = 45))
        mockMvc.perform(
            post("/api/catalog/tracks/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(SaveExternalTrackPayload("jamendo", "rate-1"))),
        )
            .andExpect(status().isTooManyRequests)
            .andExpect(header().string(HttpHeaders.RETRY_AFTER, "45"))
    }

    private fun registerUser(username: String): Pair<String, String> {
        val body = objectMapper.writeValueAsString(RegisterPayload(username, "$username@sonora.local", "Password123!"))
        val res = mockMvc.perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body),
        )
            .andExpect(status().isCreated)
            .andReturn()
        val tree = objectMapper.readTree(res.response.contentAsString)
        return tree.get("user").get("id").asText() to tree.get("accessToken").asText()
    }

    private fun generateWav(): ByteArray {
        val sampleRate = 44100
        val channels = 2
        val bitsPerSample = 16
        val numSamples = sampleRate / 4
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
