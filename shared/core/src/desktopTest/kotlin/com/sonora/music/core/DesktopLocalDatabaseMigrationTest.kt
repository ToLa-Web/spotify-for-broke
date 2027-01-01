package com.sonora.music.core

import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.Track
import com.sonora.music.core.storage.DesktopLocalDatabase
import java.io.File
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopLocalDatabaseMigrationTest {

    @Test
    fun v1PopulatedDatabaseMigratesSafelyToV2PreservingAllUserData() {
        val dbFile = File.createTempFile("sonora_v1_migration_", ".db")
        dbFile.delete()
        try {
            // 1. Create an exact Phase 1-3 V1 SQLite database (user_version = 0) populated with existing user data
            DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}").use { conn ->
                conn.createStatement().use { st ->
                    st.execute(
                        """
                        CREATE TABLE tracks (
                            id TEXT PRIMARY KEY,
                            remote_id TEXT,
                            title TEXT NOT NULL,
                            artist TEXT NOT NULL,
                            album TEXT NOT NULL,
                            album_artist TEXT NOT NULL,
                            genre TEXT NOT NULL,
                            track_number INTEGER NOT NULL,
                            release_year INTEGER NOT NULL,
                            duration_ms INTEGER NOT NULL,
                            format TEXT NOT NULL,
                            bitrate_kbps INTEGER NOT NULL,
                            sample_rate_hz INTEGER NOT NULL,
                            source_type TEXT NOT NULL,
                            local_uri TEXT,
                            stream_url TEXT,
                            cover_art_path TEXT,
                            content_hash TEXT,
                            file_size_bytes INTEGER NOT NULL,
                            added_at INTEGER NOT NULL
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        CREATE TABLE playlists (
                            id TEXT PRIMARY KEY,
                            name TEXT NOT NULL,
                            description TEXT NOT NULL,
                            track_ids_json TEXT NOT NULL,
                            created_at INTEGER NOT NULL,
                            updated_at INTEGER NOT NULL,
                            deleted_at INTEGER
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        CREATE TABLE liked_tracks (
                            track_id TEXT PRIMARY KEY,
                            liked_at INTEGER NOT NULL,
                            updated_at INTEGER NOT NULL,
                            deleted_at INTEGER
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        CREATE TABLE playback_history (
                            id TEXT PRIMARY KEY,
                            track_id TEXT NOT NULL,
                            played_at INTEGER NOT NULL
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        CREATE TABLE playback_state (
                            singleton_id INTEGER PRIMARY KEY CHECK (singleton_id = 1),
                            current_track_id TEXT,
                            queue_track_ids_json TEXT NOT NULL,
                            position_ms INTEGER NOT NULL,
                            shuffle_enabled INTEGER NOT NULL,
                            repeat_mode TEXT NOT NULL,
                            volume REAL NOT NULL,
                            updated_at INTEGER NOT NULL,
                            device_id TEXT NOT NULL
                        )
                        """.trimIndent(),
                    )

                    st.execute(
                        """
                        INSERT INTO tracks VALUES (
                            'local-flac-1', NULL, 'Midnight Echo', 'Aurelia', 'Nocturne', 'Aurelia',
                            'Ambient', 1, 2024, 210000, 'FLAC', 980, 44100, 'LOCAL',
                            'C:\Music\midnight.flac', NULL, NULL, 'hash-local-1', 28000000, 1700000000000
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO tracks VALUES (
                            'server-mp3-1', 'server-mp3-1', 'NAS Song', 'Home Artist', 'Home Album', 'Home Artist',
                            'Indie', 2, 2023, 195000, 'MP3', 320, 44100, 'REMOTE',
                            NULL, 'http://192.168.1.50:8080/api/stream/server-mp3-1',
                            'http://192.168.1.50:8080/api/tracks/server-mp3-1/cover', 'hash-srv-1', 7500000, 1700000001000
                        )
                        """.trimIndent(),
                    )
                    st.execute(
                        """
                        INSERT INTO playlists VALUES (
                            'pl-1', 'Road Trip', 'Favorites', '["local-flac-1","server-mp3-1"]',
                            1700000002000, 1700000002000, NULL
                        )
                        """.trimIndent(),
                    )
                    st.execute("INSERT INTO liked_tracks VALUES ('local-flac-1', 1700000003000, 1700000003000, NULL)")
                    st.execute("INSERT INTO playback_history VALUES ('h-1', 'local-flac-1', 1700000004000)")
                    st.execute(
                        """
                        INSERT INTO playback_state VALUES (
                            1, 'local-flac-1', '["local-flac-1","server-mp3-1"]', 48200, 1, 'ALL', 0.75, 1700000005000, 'win-pc-1'
                        )
                        """.trimIndent(),
                    )
                }
            }

            // 2. Open DesktopLocalDatabase -> triggers safe V1 -> V2 migration
            val db = DesktopLocalDatabase(dbFile)
            try {
                assertEquals(DesktopLocalDatabase.DB_VERSION, db.getSchemaVersion())

                // Existing local & legacy REMOTE tracks preserved
                val localTrack = db.getTrackById("local-flac-1")
                assertNotNull(localTrack)
                assertEquals(AudioSourceType.LOCAL, localTrack.sourceType)
                assertEquals("C:\\Music\\midnight.flac", localTrack.localUri)
                assertNull(localTrack.provider)
                assertNull(localTrack.externalId)

                val serverTrack = db.getTrackById("server-mp3-1")
                assertNotNull(serverTrack)
                assertEquals(AudioSourceType.PERSONAL_SERVER, serverTrack.sourceType)
                assertEquals("http://192.168.1.50:8080/api/stream/server-mp3-1", serverTrack.streamUrl)

                // Playlists, likes, history, playback state intact
                assertEquals(listOf("local-flac-1", "server-mp3-1"), db.getActivePlaylists().single().trackIds)
                assertEquals(setOf("local-flac-1"), db.getLikedTrackIds())
                assertEquals("local-flac-1", db.getRecentHistory().single().trackId)
                val state = db.getPlaybackState()
                assertNotNull(state)
                assertEquals(48_200L, state.positionMs)

                // 3. Persist external tracks from all three providers (and verify expiring streamUrl is NEVER stored)
                val audius = Track(
                    id = "uuid-audius-1",
                    remoteId = "uuid-audius-1",
                    title = "Starlight Pulse",
                    artist = "PulseDJ",
                    album = "Audius",
                    durationMs = 205_000L,
                    format = AudioFormat.MP3,
                    sourceType = AudioSourceType.AUDIUS,
                    streamUrl = "https://expiring.cdn.audius.co/should-not-persist.mp3",
                    coverArtPath = "https://cdn.audius.co/art/1.jpg",
                    provider = "audius",
                    externalId = "D7KyD",
                    externalArtworkUrl = "https://cdn.audius.co/art/1.jpg",
                    externalPageUrl = "https://audius.co/pulsedj/starlight-pulse",
                    licenseInfo = "All Rights Reserved | PulseDJ",
                    addedAt = 1710000000000L,
                )
                val jamendo = Track(
                    id = "uuid-jamendo-1",
                    remoteId = "uuid-jamendo-1",
                    title = "Acoustic Breeze",
                    artist = "CC Artist",
                    album = "Open Commons",
                    durationMs = 188_000L,
                    format = AudioFormat.MP3,
                    sourceType = AudioSourceType.JAMENDO,
                    provider = "jamendo",
                    externalId = "1214935",
                    externalArtworkUrl = "https://usercontent.jamendo.com/cover.jpg",
                    externalPageUrl = "https://www.jamendo.com/track/1214935",
                    licenseInfo = "CC BY-SA 3.0 | CC Artist | https://creativecommons.org/licenses/by-sa/3.0/",
                    addedAt = 1710000001000L,
                )
                val archive = Track(
                    id = "uuid-archive-1",
                    remoteId = "uuid-archive-1",
                    title = "Scarlet Begonias (Live)",
                    artist = "Grateful Dead",
                    album = "Barton Hall 1977",
                    durationMs = 540_000L,
                    format = AudioFormat.FLAC,
                    sourceType = AudioSourceType.INTERNET_ARCHIVE,
                    provider = "internet_archive",
                    externalId = "gd77-05-08::c2NhcmxldC5tcDM",
                    externalArtworkUrl = "https://archive.org/services/img/gd77-05-08",
                    externalPageUrl = "https://archive.org/details/gd77-05-08",
                    licenseInfo = "Public / Etree Live Music Archive",
                    addedAt = 1710000002000L,
                )
                db.upsertTracks(listOf(audius, jamendo, archive))
            } finally {
                db.close()
            }

            // 4. Reopen migrated DB (simulating app restart) and verify persistence & idempotent startup
            val reopened = DesktopLocalDatabase(dbFile)
            try {
                assertEquals(DesktopLocalDatabase.DB_VERSION, reopened.getSchemaVersion())
                assertEquals(5, reopened.getAllTracks().size)

                val audiusFound = reopened.getTrackByProviderAndExternalId("audius", "D7KyD")
                assertNotNull(audiusFound)
                assertEquals("uuid-audius-1", audiusFound.id)
                assertEquals(AudioSourceType.AUDIUS, audiusFound.sourceType)
                assertNull(audiusFound.streamUrl, "Expiring CDN streamUrl must never be persisted in SQLite")
                assertNull(audiusFound.localUri)
                assertEquals("https://cdn.audius.co/art/1.jpg", audiusFound.externalArtworkUrl)
                assertEquals("https://cdn.audius.co/art/1.jpg", audiusFound.coverArtPath)
                assertEquals("All Rights Reserved | PulseDJ", audiusFound.licenseInfo)

                val jamendoFound = reopened.getTrackByProviderAndExternalId("JAMENDO", "1214935")
                assertNotNull(jamendoFound)
                assertEquals(AudioSourceType.JAMENDO, jamendoFound.sourceType)
                assertTrue(jamendoFound.licenseInfo?.contains("CC BY-SA 3.0") == true)

                val archiveFound = reopened.getTrackByProviderAndExternalId("internet_archive", "gd77-05-08::c2NhcmxldC5tcDM")
                assertNotNull(archiveFound)
                assertEquals(AudioSourceType.INTERNET_ARCHIVE, archiveFound.sourceType)
                assertEquals(AudioFormat.FLAC, archiveFound.format)
            } finally {
                reopened.close()
            }
        } finally {
            dbFile.delete()
            File(dbFile.absolutePath + "-wal").delete()
            File(dbFile.absolutePath + "-shm").delete()
        }
    }
}
