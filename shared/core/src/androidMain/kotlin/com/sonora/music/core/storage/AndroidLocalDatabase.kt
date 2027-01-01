package com.sonora.music.core.storage

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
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

class AndroidLocalDatabase(
    context: Context,
    dbName: String = "sonora_library.db",
) : SQLiteOpenHelper(context.applicationContext, dbName, null, DB_VERSION), LocalDatabase {

    private val json = Json { ignoreUnknownKeys = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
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
                added_at INTEGER NOT NULL,
                provider TEXT,
                external_id TEXT,
                external_artwork_url TEXT,
                external_page_url TEXT,
                license_info TEXT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_tracks_remote_id ON tracks(remote_id)")
        db.execSQL("CREATE INDEX idx_tracks_content_hash ON tracks(content_hash)")
        db.execSQL(
            """
            CREATE UNIQUE INDEX idx_tracks_provider_external
                ON tracks(provider, external_id)
                WHERE provider IS NOT NULL AND external_id IS NOT NULL
            """.trimIndent(),
        )

        db.execSQL(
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

        db.execSQL(
            """
            CREATE TABLE liked_tracks (
                track_id TEXT PRIMARY KEY,
                liked_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                deleted_at INTEGER
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE playback_history (
                id TEXT PRIMARY KEY,
                track_id TEXT NOT NULL,
                played_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_history_played_at ON playback_history(played_at DESC)")

        db.execSQL(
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            migrateV1ToV2(db)
        }
    }

    private fun migrateV1ToV2(db: SQLiteDatabase) {
        val existingColumns = HashSet<String>()
        db.rawQuery("PRAGMA table_info(tracks)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIndex >= 0) {
                    existingColumns.add(cursor.getString(nameIndex).lowercase())
                }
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
                db.execSQL("ALTER TABLE tracks ADD COLUMN $column $definition")
            }
        }

        db.execSQL("UPDATE tracks SET source_type = 'PERSONAL_SERVER' WHERE source_type = 'REMOTE'")
        db.execSQL(
            """
            CREATE UNIQUE INDEX IF NOT EXISTS idx_tracks_provider_external
                ON tracks(provider, external_id)
                WHERE provider IS NOT NULL AND external_id IS NOT NULL
            """.trimIndent(),
        )
    }

    @Synchronized
    override fun getAllTracks(): List<Track> {
        val result = mutableListOf<Track>()
        readableDatabase.rawQuery("SELECT * FROM tracks ORDER BY added_at DESC, title COLLATE NOCASE ASC", null).use { c ->
            while (c.moveToNext()) result.add(c.toTrack())
        }
        return result
    }

    @Synchronized
    override fun getTrackById(id: String): Track? {
        readableDatabase.rawQuery("SELECT * FROM tracks WHERE id = ? LIMIT 1", arrayOf(id)).use { c ->
            return if (c.moveToFirst()) c.toTrack() else null
        }
    }

    @Synchronized
    override fun getTrackByRemoteId(remoteId: String): Track? {
        readableDatabase.rawQuery("SELECT * FROM tracks WHERE remote_id = ? LIMIT 1", arrayOf(remoteId)).use { c ->
            return if (c.moveToFirst()) c.toTrack() else null
        }
    }

    @Synchronized
    override fun getTrackByContentHash(hash: String): Track? {
        readableDatabase.rawQuery("SELECT * FROM tracks WHERE content_hash = ? LIMIT 1", arrayOf(hash)).use { c ->
            return if (c.moveToFirst()) c.toTrack() else null
        }
    }

    @Synchronized
    override fun getTrackByProviderAndExternalId(provider: String, externalId: String): Track? {
        val normalizedProvider = provider.trim().lowercase()
        val normalizedExternalId = externalId.trim()
        if (normalizedProvider.isEmpty() || normalizedExternalId.isEmpty()) return null
        readableDatabase.rawQuery(
            "SELECT * FROM tracks WHERE lower(provider) = ? AND external_id = ? LIMIT 1",
            arrayOf(normalizedProvider, normalizedExternalId),
        ).use { c ->
            return if (c.moveToFirst()) c.toTrack() else null
        }
    }

    @Synchronized
    override fun upsertTrack(track: Track) {
        writableDatabase.insertWithOnConflict("tracks", null, track.toContentValues(), SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    override fun upsertTracks(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (track in tracks) {
                db.insertWithOnConflict("tracks", null, track.toContentValues(), SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun deleteTrack(id: String) {
        writableDatabase.delete("tracks", "id = ?", arrayOf(id))
    }

    @Synchronized
    override fun getActivePlaylists(): List<Playlist> {
        val result = mutableListOf<Playlist>()
        readableDatabase.rawQuery("SELECT * FROM playlists WHERE deleted_at IS NULL ORDER BY updated_at DESC", null).use { c ->
            while (c.moveToNext()) result.add(c.toPlaylist())
        }
        return result
    }

    @Synchronized
    override fun getAllPlaylistsIncludingDeleted(): List<Playlist> {
        val result = mutableListOf<Playlist>()
        readableDatabase.rawQuery("SELECT * FROM playlists ORDER BY updated_at DESC", null).use { c ->
            while (c.moveToNext()) result.add(c.toPlaylist())
        }
        return result
    }

    @Synchronized
    override fun upsertPlaylist(playlist: Playlist) {
        val values = ContentValues().apply {
            put("id", playlist.id)
            put("name", playlist.name)
            put("description", playlist.description)
            put("track_ids_json", json.encodeToString(playlist.trackIds))
            put("created_at", playlist.createdAt)
            put("updated_at", playlist.updatedAt)
            if (playlist.deletedAt != null) put("deleted_at", playlist.deletedAt) else putNull("deleted_at")
        }
        writableDatabase.insertWithOnConflict("playlists", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    override fun softDeletePlaylist(id: String, deletedAt: Long) {
        val values = ContentValues().apply {
            put("deleted_at", deletedAt)
            put("updated_at", deletedAt)
        }
        writableDatabase.update("playlists", values, "id = ?", arrayOf(id))
    }

    @Synchronized
    override fun getLikedTrackIds(): Set<String> {
        val result = LinkedHashSet<String>()
        readableDatabase.rawQuery("SELECT track_id FROM liked_tracks WHERE deleted_at IS NULL ORDER BY liked_at DESC", null).use { c ->
            while (c.moveToNext()) result.add(c.getString(0))
        }
        return result
    }

    @Synchronized
    override fun getAllLikedRecordsIncludingDeleted(): List<LikedTrackRecord> {
        val result = mutableListOf<LikedTrackRecord>()
        readableDatabase.rawQuery("SELECT track_id, liked_at, updated_at, deleted_at FROM liked_tracks", null).use { c ->
            while (c.moveToNext()) {
                result.add(
                    LikedTrackRecord(
                        trackId = c.getString(0),
                        likedAt = c.getLong(1),
                        updatedAt = c.getLong(2),
                        deletedAt = if (c.isNull(3)) null else c.getLong(3),
                    ),
                )
            }
        }
        return result
    }

    @Synchronized
    override fun upsertLikedRecord(record: LikedTrackRecord) {
        val values = ContentValues().apply {
            put("track_id", record.trackId)
            put("liked_at", record.likedAt)
            put("updated_at", record.updatedAt)
            if (record.deletedAt != null) put("deleted_at", record.deletedAt) else putNull("deleted_at")
        }
        writableDatabase.insertWithOnConflict("liked_tracks", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    override fun addHistoryEntry(entry: PlaybackHistoryItem) {
        val values = ContentValues().apply {
            put("id", entry.id)
            put("track_id", entry.trackId)
            put("played_at", entry.playedAt)
        }
        writableDatabase.insertWithOnConflict("playback_history", null, values, SQLiteDatabase.CONFLICT_IGNORE)
    }

    @Synchronized
    override fun getRecentHistory(limit: Int): List<PlaybackHistoryItem> {
        val result = mutableListOf<PlaybackHistoryItem>()
        readableDatabase.rawQuery(
            "SELECT id, track_id, played_at FROM playback_history ORDER BY played_at DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                result.add(PlaybackHistoryItem(c.getString(0), c.getString(1), c.getLong(2)))
            }
        }
        return result
    }

    @Synchronized
    override fun getHistorySince(sinceEpochMs: Long): List<PlaybackHistoryItem> {
        val result = mutableListOf<PlaybackHistoryItem>()
        readableDatabase.rawQuery(
            "SELECT id, track_id, played_at FROM playback_history WHERE played_at > ? ORDER BY played_at DESC LIMIT 200",
            arrayOf(sinceEpochMs.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                result.add(PlaybackHistoryItem(c.getString(0), c.getString(1), c.getLong(2)))
            }
        }
        return result
    }

    @Synchronized
    override fun getPlaybackState(): PersistedPlaybackState? {
        readableDatabase.rawQuery("SELECT * FROM playback_state WHERE singleton_id = 1 LIMIT 1", null).use { c ->
            if (!c.moveToFirst()) return null
            val queueJson = c.getString(c.getColumnIndexOrThrow("queue_track_ids_json"))
            val queueIds = runCatching { json.decodeFromString<List<String>>(queueJson) }.getOrDefault(emptyList())
            val repeatRaw = c.getString(c.getColumnIndexOrThrow("repeat_mode"))
            return PersistedPlaybackState(
                currentTrackId = c.getStringOrNull("current_track_id"),
                queueTrackIds = queueIds,
                positionMs = c.getLong(c.getColumnIndexOrThrow("position_ms")),
                shuffleEnabled = c.getInt(c.getColumnIndexOrThrow("shuffle_enabled")) != 0,
                repeatMode = runCatching { RepeatMode.valueOf(repeatRaw) }.getOrDefault(RepeatMode.OFF),
                volume = c.getFloat(c.getColumnIndexOrThrow("volume")),
                updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at")),
                deviceId = c.getString(c.getColumnIndexOrThrow("device_id")),
            )
        }
    }

    @Synchronized
    override fun savePlaybackState(state: PersistedPlaybackState) {
        val values = ContentValues().apply {
            put("singleton_id", 1)
            if (state.currentTrackId != null) put("current_track_id", state.currentTrackId) else putNull("current_track_id")
            put("queue_track_ids_json", json.encodeToString(state.queueTrackIds))
            put("position_ms", state.positionMs)
            put("shuffle_enabled", if (state.shuffleEnabled) 1 else 0)
            put("repeat_mode", state.repeatMode.name)
            put("volume", state.volume)
            put("updated_at", state.updatedAt)
            put("device_id", state.deviceId)
        }
        writableDatabase.insertWithOnConflict("playback_state", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun Track.toContentValues(): ContentValues = ContentValues().apply {
        val normalizedSource = sourceType.normalized()
        val effectiveStreamUrl = if (isExternal) null else streamUrl
        val normalizedProvider = effectiveProviderId
        put("id", id)
        if (remoteId != null) put("remote_id", remoteId) else putNull("remote_id")
        put("title", title)
        put("artist", artist)
        put("album", album)
        put("album_artist", albumArtist)
        put("genre", genre)
        put("track_number", trackNumber)
        put("release_year", year)
        put("duration_ms", durationMs)
        put("format", format.name)
        put("bitrate_kbps", bitrateKbps)
        put("sample_rate_hz", sampleRateHz)
        put("source_type", normalizedSource.name)
        if (localUri != null && !isExternal) put("local_uri", localUri) else putNull("local_uri")
        if (effectiveStreamUrl != null) put("stream_url", effectiveStreamUrl) else putNull("stream_url")
        if (coverArtPath != null) put("cover_art_path", coverArtPath) else putNull("cover_art_path")
        if (contentHash != null) put("content_hash", contentHash) else putNull("content_hash")
        put("file_size_bytes", fileSizeBytes)
        put("added_at", addedAt)
        if (normalizedProvider != null) put("provider", normalizedProvider) else putNull("provider")
        if (externalId != null) put("external_id", externalId) else putNull("external_id")
        if (externalArtworkUrl != null) put("external_artwork_url", externalArtworkUrl) else putNull("external_artwork_url")
        if (externalPageUrl != null) put("external_page_url", externalPageUrl) else putNull("external_page_url")
        if (licenseInfo != null) put("license_info", licenseInfo) else putNull("license_info")
    }

    private fun Cursor.toTrack(): Track {
        val providerValue = getStringOrNullIfPresent("provider")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val externalIdValue = getStringOrNullIfPresent("external_id")?.trim()?.takeIf { it.isNotEmpty() }
        val externalArtworkValue = getStringOrNullIfPresent("external_artwork_url")?.trim()?.takeIf { it.isNotEmpty() }
        val sourceTypeValue = AudioSourceType.fromStoredValue(
            raw = getString(getColumnIndexOrThrow("source_type")),
            provider = providerValue,
        )
        val storedCover = getStringOrNull("cover_art_path")
        return Track(
            id = getString(getColumnIndexOrThrow("id")),
            remoteId = getStringOrNull("remote_id"),
            title = getString(getColumnIndexOrThrow("title")),
            artist = getString(getColumnIndexOrThrow("artist")),
            album = getString(getColumnIndexOrThrow("album")),
            albumArtist = getString(getColumnIndexOrThrow("album_artist")),
            genre = getString(getColumnIndexOrThrow("genre")),
            trackNumber = getInt(getColumnIndexOrThrow("track_number")),
            year = getInt(getColumnIndexOrThrow("release_year")),
            durationMs = getLong(getColumnIndexOrThrow("duration_ms")),
            format = runCatching { AudioFormat.valueOf(getString(getColumnIndexOrThrow("format"))) }.getOrDefault(AudioFormat.MP3),
            bitrateKbps = getInt(getColumnIndexOrThrow("bitrate_kbps")),
            sampleRateHz = getInt(getColumnIndexOrThrow("sample_rate_hz")),
            sourceType = sourceTypeValue,
            localUri = if (sourceTypeValue.isExternal) null else getStringOrNull("local_uri"),
            streamUrl = if (sourceTypeValue.isExternal) null else getStringOrNull("stream_url"),
            coverArtPath = storedCover ?: externalArtworkValue,
            contentHash = getStringOrNull("content_hash"),
            fileSizeBytes = getLong(getColumnIndexOrThrow("file_size_bytes")),
            addedAt = getLong(getColumnIndexOrThrow("added_at")),
            provider = providerValue,
            externalId = externalIdValue,
            externalArtworkUrl = externalArtworkValue,
            externalPageUrl = getStringOrNullIfPresent("external_page_url"),
            licenseInfo = getStringOrNullIfPresent("license_info"),
        )
    }

    private fun Cursor.toPlaylist(): Playlist {
        val idsJson = getString(getColumnIndexOrThrow("track_ids_json"))
        val trackIds = runCatching { json.decodeFromString<List<String>>(idsJson) }.getOrDefault(emptyList())
        val deletedIdx = getColumnIndexOrThrow("deleted_at")
        return Playlist(
            id = getString(getColumnIndexOrThrow("id")),
            name = getString(getColumnIndexOrThrow("name")),
            description = getString(getColumnIndexOrThrow("description")),
            trackIds = trackIds,
            createdAt = getLong(getColumnIndexOrThrow("created_at")),
            updatedAt = getLong(getColumnIndexOrThrow("updated_at")),
            deletedAt = if (isNull(deletedIdx)) null else getLong(deletedIdx),
        )
    }

    private fun Cursor.getStringOrNull(column: String): String? {
        val idx = getColumnIndexOrThrow(column)
        return if (isNull(idx)) null else getString(idx)
    }

    private fun Cursor.getStringOrNullIfPresent(column: String): String? {
        val idx = getColumnIndex(column)
        return if (idx < 0 || isNull(idx)) null else getString(idx)
    }

    companion object {
        internal const val DB_VERSION = 2
    }
}
