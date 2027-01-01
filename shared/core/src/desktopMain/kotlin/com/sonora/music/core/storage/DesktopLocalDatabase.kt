package com.sonora.music.core.storage

import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.LikedTrackRecord
import com.sonora.music.core.model.PersistedPlaybackState
import com.sonora.music.core.model.PlaybackHistoryItem
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.RepeatMode
import com.sonora.music.core.model.Track
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.Types

class DesktopLocalDatabase(
    dbFile: File = defaultDatabaseFile(),
) : LocalDatabase {
    private val json = Json { ignoreUnknownKeys = true }
    private val connection: Connection

    init {
        dbFile.parentFile?.mkdirs()
        connection = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        createSchema()
    }

    private fun createSchema() {
        connection.createStatement().use { st ->
            st.execute("PRAGMA journal_mode = WAL")
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS tracks (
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
                    added_at INTEGER NOT NULL,
                    provider TEXT,
                    external_id TEXT,
                    external_artwork_url TEXT,
                    external_page_url TEXT,
                    license_info TEXT
                )
                """.trimIndent(),
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_tracks_remote_id ON tracks(remote_id)")
            st.execute("CREATE INDEX IF NOT EXISTS idx_tracks_content_hash ON tracks(content_hash)")
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS playlists (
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
                CREATE TABLE IF NOT EXISTS liked_tracks (
                    track_id TEXT PRIMARY KEY,
                    liked_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    deleted_at INTEGER
                )
                """.trimIndent(),
            )
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS playback_history (
                    id TEXT PRIMARY KEY,
                    track_id TEXT NOT NULL,
                    played_at INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            st.execute("CREATE INDEX IF NOT EXISTS idx_history_played_at ON playback_history(played_at DESC)")
            st.execute(
                """
                CREATE TABLE IF NOT EXISTS playback_state (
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
        }
        runMigrations()
    }

    private fun runMigrations() {
        val currentVersion = getSchemaVersion()
        if (currentVersion >= DB_VERSION) return

        val prevAutoCommit = connection.autoCommit
        connection.autoCommit = false
        try {
            if (currentVersion < 2) {
                migrateToV2()
            }
            connection.createStatement().use { st ->
                st.execute("PRAGMA user_version = $DB_VERSION")
            }
            connection.commit()
        } catch (e: Exception) {
            runCatching { connection.rollback() }
            throw e
        } finally {
            connection.autoCommit = prevAutoCommit
        }
    }

    private fun migrateToV2() {
        val existingColumns = HashSet<String>()
        connection.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(tracks)").use { rs ->
                while (rs.next()) {
                    existingColumns.add(rs.getString("name").lowercase())
                }
            }
            val v2Columns = listOf(
                "provider" to "TEXT",
                "external_id" to "TEXT",
                "external_artwork_url" to "TEXT",
                "external_page_url" to "TEXT",
                "license_info" to "TEXT",
            )
            for ((column, definition) in v2Columns) {
                if (column !in existingColumns) {
                    st.execute("ALTER TABLE tracks ADD COLUMN $column $definition")
                }
            }
            st.execute("UPDATE tracks SET source_type = 'PERSONAL_SERVER' WHERE source_type = 'REMOTE'")
            st.execute(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS idx_tracks_provider_external
                    ON tracks(provider, external_id)
                    WHERE provider IS NOT NULL AND external_id IS NOT NULL
                """.trimIndent(),
            )
        }
    }

    @Synchronized
    fun getSchemaVersion(): Int {
        connection.createStatement().use { st ->
            st.executeQuery("PRAGMA user_version").use { rs ->
                return if (rs.next()) rs.getInt(1) else 0
            }
        }
    }

    @Synchronized
    override fun getAllTracks(): List<Track> {
        val result = mutableListOf<Track>()
        connection.prepareStatement("SELECT * FROM tracks ORDER BY added_at DESC, title COLLATE NOCASE ASC").use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) result.add(rs.toTrack())
            }
        }
        return result
    }

    @Synchronized
    override fun getTrackById(id: String): Track? {
        connection.prepareStatement("SELECT * FROM tracks WHERE id = ? LIMIT 1").use { ps ->
            ps.setString(1, id)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.toTrack() else null }
        }
    }

    @Synchronized
    override fun getTrackByRemoteId(remoteId: String): Track? {
        connection.prepareStatement("SELECT * FROM tracks WHERE remote_id = ? LIMIT 1").use { ps ->
            ps.setString(1, remoteId)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.toTrack() else null }
        }
    }

    @Synchronized
    override fun getTrackByContentHash(hash: String): Track? {
        connection.prepareStatement("SELECT * FROM tracks WHERE content_hash = ? LIMIT 1").use { ps ->
            ps.setString(1, hash)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.toTrack() else null }
        }
    }

    @Synchronized
    override fun getTrackByProviderAndExternalId(provider: String, externalId: String): Track? {
        val normalizedProvider = provider.trim().lowercase()
        val normalizedExternalId = externalId.trim()
        if (normalizedProvider.isEmpty() || normalizedExternalId.isEmpty()) return null
        connection.prepareStatement("SELECT * FROM tracks WHERE lower(provider) = ? AND external_id = ? LIMIT 1").use { ps ->
            ps.setString(1, normalizedProvider)
            ps.setString(2, normalizedExternalId)
            ps.executeQuery().use { rs -> return if (rs.next()) rs.toTrack() else null }
        }
    }

    @Synchronized
    override fun upsertTrack(track: Track) {
        upsertTracks(listOf(track))
    }

    @Synchronized
    override fun upsertTracks(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val sql = """
            INSERT OR REPLACE INTO tracks (
                id, remote_id, title, artist, album, album_artist, genre, track_number,
                release_year, duration_ms, format, bitrate_kbps, sample_rate_hz,
                source_type, local_uri, stream_url, cover_art_path, content_hash,
                file_size_bytes, added_at, provider, external_id,
                external_artwork_url, external_page_url, license_info
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """.trimIndent()
        val prevAutoCommit = connection.autoCommit
        connection.autoCommit = false
        try {
            connection.prepareStatement(sql).use { ps ->
                for (t in tracks) {
                    val normalizedSource = t.sourceType.normalized()
                    val effectiveStreamUrl = if (t.isExternal) null else t.streamUrl
                    ps.setString(1, t.id)
                    ps.setStringOrNull(2, t.remoteId)
                    ps.setString(3, t.title)
                    ps.setString(4, t.artist)
                    ps.setString(5, t.album)
                    ps.setString(6, t.albumArtist)
                    ps.setString(7, t.genre)
                    ps.setInt(8, t.trackNumber)
                    ps.setInt(9, t.year)
                    ps.setLong(10, t.durationMs)
                    ps.setString(11, t.format.name)
                    ps.setInt(12, t.bitrateKbps)
                    ps.setInt(13, t.sampleRateHz)
                    ps.setString(14, normalizedSource.name)
                    ps.setStringOrNull(15, if (t.isExternal) null else t.localUri)
                    ps.setStringOrNull(16, effectiveStreamUrl)
                    ps.setStringOrNull(17, t.coverArtPath)
                    ps.setStringOrNull(18, t.contentHash)
                    ps.setLong(19, t.fileSizeBytes)
                    ps.setLong(20, t.addedAt)
                    ps.setStringOrNull(21, t.effectiveProviderId)
                    ps.setStringOrNull(22, t.externalId)
                    ps.setStringOrNull(23, t.externalArtworkUrl)
                    ps.setStringOrNull(24, t.externalPageUrl)
                    ps.setStringOrNull(25, t.licenseInfo)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
            connection.commit()
        } catch (e: Exception) {
            connection.rollback()
            throw e
        } finally {
            connection.autoCommit = prevAutoCommit
        }
    }

    @Synchronized
    override fun deleteTrack(id: String) {
        connection.prepareStatement("DELETE FROM tracks WHERE id = ?").use { ps ->
            ps.setString(1, id)
            ps.executeUpdate()
        }
    }

    @Synchronized
    override fun getActivePlaylists(): List<Playlist> {
        val result = mutableListOf<Playlist>()
        connection.prepareStatement("SELECT * FROM playlists WHERE deleted_at IS NULL ORDER BY updated_at DESC").use { ps ->
            ps.executeQuery().use { rs -> while (rs.next()) result.add(rs.toPlaylist()) }
        }
        return result
    }

    @Synchronized
    override fun getAllPlaylistsIncludingDeleted(): List<Playlist> {
        val result = mutableListOf<Playlist>()
        connection.prepareStatement("SELECT * FROM playlists ORDER BY updated_at DESC").use { ps ->
            ps.executeQuery().use { rs -> while (rs.next()) result.add(rs.toPlaylist()) }
        }
        return result
    }

    @Synchronized
    override fun upsertPlaylist(playlist: Playlist) {
        connection.prepareStatement(
            """
            INSERT OR REPLACE INTO playlists (id, name, description, track_ids_json, created_at, updated_at, deleted_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, playlist.id)
            ps.setString(2, playlist.name)
            ps.setString(3, playlist.description)
            ps.setString(4, json.encodeToString(playlist.trackIds))
            ps.setLong(5, playlist.createdAt)
            ps.setLong(6, playlist.updatedAt)
            if (playlist.deletedAt != null) ps.setLong(7, playlist.deletedAt) else ps.setNull(7, Types.BIGINT)
            ps.executeUpdate()
        }
    }

    @Synchronized
    override fun softDeletePlaylist(id: String, deletedAt: Long) {
        connection.prepareStatement("UPDATE playlists SET deleted_at = ?, updated_at = ? WHERE id = ?").use { ps ->
            ps.setLong(1, deletedAt)
            ps.setLong(2, deletedAt)
            ps.setString(3, id)
            ps.executeUpdate()
        }
    }

    @Synchronized
    override fun getLikedTrackIds(): Set<String> {
        val result = LinkedHashSet<String>()
        connection.prepareStatement("SELECT track_id FROM liked_tracks WHERE deleted_at IS NULL ORDER BY liked_at DESC").use { ps ->
            ps.executeQuery().use { rs -> while (rs.next()) result.add(rs.getString(1)) }
        }
        return result
    }

    @Synchronized
    override fun getAllLikedRecordsIncludingDeleted(): List<LikedTrackRecord> {
        val result = mutableListOf<LikedTrackRecord>()
        connection.prepareStatement("SELECT track_id, liked_at, updated_at, deleted_at FROM liked_tracks").use { ps ->
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val deletedRaw = rs.getLong(4)
                    val deletedAt = if (rs.wasNull()) null else deletedRaw
                    result.add(LikedTrackRecord(rs.getString(1), rs.getLong(2), rs.getLong(3), deletedAt))
                }
            }
        }
        return result
    }

    @Synchronized
    override fun upsertLikedRecord(record: LikedTrackRecord) {
        connection.prepareStatement(
            "INSERT OR REPLACE INTO liked_tracks (track_id, liked_at, updated_at, deleted_at) VALUES (?, ?, ?, ?)",
        ).use { ps ->
            ps.setString(1, record.trackId)
            ps.setLong(2, record.likedAt)
            ps.setLong(3, record.updatedAt)
            if (record.deletedAt != null) ps.setLong(4, record.deletedAt) else ps.setNull(4, Types.BIGINT)
            ps.executeUpdate()
        }
    }

    @Synchronized
    override fun addHistoryEntry(entry: PlaybackHistoryItem) {
        connection.prepareStatement(
            "INSERT OR IGNORE INTO playback_history (id, track_id, played_at) VALUES (?, ?, ?)",
        ).use { ps ->
            ps.setString(1, entry.id)
            ps.setString(2, entry.trackId)
            ps.setLong(3, entry.playedAt)
            ps.executeUpdate()
        }
    }

    @Synchronized
    override fun getRecentHistory(limit: Int): List<PlaybackHistoryItem> {
        val result = mutableListOf<PlaybackHistoryItem>()
        connection.prepareStatement("SELECT id, track_id, played_at FROM playback_history ORDER BY played_at DESC LIMIT ?").use { ps ->
            ps.setInt(1, limit)
            ps.executeQuery().use { rs ->
                while (rs.next()) result.add(PlaybackHistoryItem(rs.getString(1), rs.getString(2), rs.getLong(3)))
            }
        }
        return result
    }

    @Synchronized
    override fun getHistorySince(sinceEpochMs: Long): List<PlaybackHistoryItem> {
        val result = mutableListOf<PlaybackHistoryItem>()
        connection.prepareStatement(
            "SELECT id, track_id, played_at FROM playback_history WHERE played_at > ? ORDER BY played_at DESC LIMIT 200",
        ).use { ps ->
            ps.setLong(1, sinceEpochMs)
            ps.executeQuery().use { rs ->
                while (rs.next()) result.add(PlaybackHistoryItem(rs.getString(1), rs.getString(2), rs.getLong(3)))
            }
        }
        return result
    }

    @Synchronized
    override fun getPlaybackState(): PersistedPlaybackState? {
        connection.prepareStatement("SELECT * FROM playback_state WHERE singleton_id = 1 LIMIT 1").use { ps ->
            ps.executeQuery().use { rs ->
                if (!rs.next()) return null
                val queueIds = runCatching {
                    json.decodeFromString<List<String>>(rs.getString("queue_track_ids_json"))
                }.getOrDefault(emptyList())
                val repeatRaw = rs.getString("repeat_mode")
                return PersistedPlaybackState(
                    currentTrackId = rs.getString("current_track_id"),
                    queueTrackIds = queueIds,
                    positionMs = rs.getLong("position_ms"),
                    shuffleEnabled = rs.getInt("shuffle_enabled") != 0,
                    repeatMode = runCatching { RepeatMode.valueOf(repeatRaw) }.getOrDefault(RepeatMode.OFF),
                    volume = rs.getFloat("volume"),
                    updatedAt = rs.getLong("updated_at"),
                    deviceId = rs.getString("device_id"),
                )
            }
        }
    }

    @Synchronized
    override fun savePlaybackState(state: PersistedPlaybackState) {
        connection.prepareStatement(
            """
            INSERT OR REPLACE INTO playback_state (
                singleton_id, current_track_id, queue_track_ids_json, position_ms,
                shuffle_enabled, repeat_mode, volume, updated_at, device_id
            ) VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { ps ->
            ps.setStringOrNull(1, state.currentTrackId)
            ps.setString(2, json.encodeToString(state.queueTrackIds))
            ps.setLong(3, state.positionMs)
            ps.setInt(4, if (state.shuffleEnabled) 1 else 0)
            ps.setString(5, state.repeatMode.name)
            ps.setFloat(6, state.volume)
            ps.setLong(7, state.updatedAt)
            ps.setString(8, state.deviceId)
            ps.executeUpdate()
        }
    }

    fun close() {
        runCatching { connection.close() }
    }

    private fun java.sql.PreparedStatement.setStringOrNull(idx: Int, value: String?) {
        if (value != null) setString(idx, value) else setNull(idx, Types.VARCHAR)
    }

    private fun ResultSet.toTrack(): Track {
        val providerValue = getString("provider")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val externalIdValue = getString("external_id")?.trim()?.takeIf { it.isNotEmpty() }
        val externalArtworkValue = getString("external_artwork_url")?.trim()?.takeIf { it.isNotEmpty() }
        val sourceTypeValue = AudioSourceType.fromStoredValue(
            raw = getString("source_type"),
            provider = providerValue,
        )
        val storedCover = getString("cover_art_path")
        return Track(
            id = getString("id"),
            remoteId = getString("remote_id"),
            title = getString("title"),
            artist = getString("artist"),
            album = getString("album"),
            albumArtist = getString("album_artist"),
            genre = getString("genre"),
            trackNumber = getInt("track_number"),
            year = getInt("release_year"),
            durationMs = getLong("duration_ms"),
            format = runCatching { AudioFormat.valueOf(getString("format")) }.getOrDefault(AudioFormat.MP3),
            bitrateKbps = getInt("bitrate_kbps"),
            sampleRateHz = getInt("sample_rate_hz"),
            sourceType = sourceTypeValue,
            localUri = if (sourceTypeValue.isExternal) null else getString("local_uri"),
            streamUrl = if (sourceTypeValue.isExternal) null else getString("stream_url"),
            coverArtPath = storedCover ?: externalArtworkValue,
            contentHash = getString("content_hash"),
            fileSizeBytes = getLong("file_size_bytes"),
            addedAt = getLong("added_at"),
            provider = providerValue,
            externalId = externalIdValue,
            externalArtworkUrl = externalArtworkValue,
            externalPageUrl = getString("external_page_url"),
            licenseInfo = getString("license_info"),
        )
    }

    private fun ResultSet.toPlaylist(): Playlist {
        val trackIds = runCatching {
            json.decodeFromString<List<String>>(getString("track_ids_json"))
        }.getOrDefault(emptyList())
        val deletedRaw = getLong("deleted_at")
        val deletedAt = if (wasNull()) null else deletedRaw
        return Playlist(
            id = getString("id"),
            name = getString("name"),
            description = getString("description"),
            trackIds = trackIds,
            createdAt = getLong("created_at"),
            updatedAt = getLong("updated_at"),
            deletedAt = deletedAt,
        )
    }

    companion object {
        const val DB_VERSION = 2

        fun defaultAppDataDir(): File {
            val localAppData = System.getenv("LOCALAPPDATA")
            val base = if (!localAppData.isNullOrBlank()) {
                File(localAppData, "Sonora")
            } else {
                File(System.getProperty("user.home"), ".sonora")
            }
            base.mkdirs()
            return base
        }

        fun defaultDatabaseFile(): File = File(defaultAppDataDir(), "sonora_library.db")
    }
}
