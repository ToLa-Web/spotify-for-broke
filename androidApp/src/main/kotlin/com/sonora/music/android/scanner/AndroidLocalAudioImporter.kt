package com.sonora.music.android.scanner

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.sonora.music.core.library.LocalAudioImporter
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.Track
import com.sonora.music.core.platform.currentTimeMillis
import com.sonora.music.core.platform.randomUuid
import com.sonora.music.core.platform.sha256Hex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class AndroidLocalAudioImporter(
    private val context: Context,
) : LocalAudioImporter {

    private val coverCacheDir: File by lazy {
        File(context.filesDir, "cover_cache").apply { mkdirs() }
    }

    override suspend fun scanDefaultMusicFolders(): List<Track> = withContext(Dispatchers.IO) {
        val result = mutableListOf<Track>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val selection = "${MediaStore.Audio.Media.DURATION} >= 1000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val displayCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
                    val displayName = cursor.getString(displayCol) ?: "Unknown Track"
                    val ext = displayName.substringAfterLast('.', "")
                    val mime = cursor.getString(mimeCol)
                    val format = AudioFormat.fromExtension(ext).takeIf { it != AudioFormat.UNKNOWN }
                        ?: AudioFormat.fromMimeType(mime)

                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.')
                    val artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: "Unknown Artist"
                    val album = cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: "Unknown Album"
                    val durationMs = cursor.getLong(durCol).coerceAtLeast(0L)
                    val sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L)
                    val addedSec = cursor.getLong(addedCol)

                    val coverPath = extractAndCacheCoverArt(contentUri, "ms_$mediaId")
                    val hash = computeFastHash(contentUri, displayName, sizeBytes)

                    result.add(
                        Track(
                            id = randomUuid(),
                            title = title,
                            artist = artist,
                            album = album,
                            albumArtist = artist,
                            trackNumber = cursor.getInt(trackCol) % 1000,
                            year = cursor.getInt(yearCol),
                            durationMs = durationMs,
                            format = format,
                            sourceType = AudioSourceType.LOCAL,
                            localUri = contentUri.toString(),
                            coverArtPath = coverPath,
                            contentHash = hash,
                            fileSizeBytes = sizeBytes,
                            addedAt = if (addedSec > 0) addedSec * 1000L else currentTimeMillis(),
                        ),
                    )
                }
            }
        }
        result
    }

    override suspend fun importFromPathOrUri(uriOrPath: String): List<Track> = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriOrPath)
        val track = extractTrackFromUri(uri) ?: return@withContext emptyList()
        listOf(track)
    }

    suspend fun importMultipleUris(uris: List<Uri>): List<Track> = withContext(Dispatchers.IO) {
        uris.mapNotNull { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            extractTrackFromUri(uri)
        }
    }

    fun readBytesForUpload(uriString: String): Pair<String, ByteArray>? {
        val uri = Uri.parse(uriString)
        val name = queryDisplayName(uri) ?: "track.mp3"
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        return name to bytes
    }

    private fun extractTrackFromUri(uri: Uri): Track? = runCatching {
        val displayName = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Audio Track"
        val sizeBytes = queryFileSize(uri)
        val ext = displayName.substringAfterLast('.', "")
        val mime = context.contentResolver.getType(uri)
        val format = AudioFormat.fromExtension(ext).takeIf { it != AudioFormat.UNKNOWN }
            ?: AudioFormat.fromMimeType(mime)

        val retriever = MediaMetadataRetriever()
        var title = displayName.substringBeforeLast('.')
        var artist = "Unknown Artist"
        var album = "Unknown Album"
        var albumArtist = artist
        var genre = ""
        var trackNum = 0
        var year = 0
        var durationMs = 0L
        var bitrateKbps = 0
        var coverPath: String? = null

        try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
            albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.takeIf { it.isNotBlank() } ?: artist
            genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).orEmpty()
            trackNum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                ?.substringBefore('/')?.toIntOrNull() ?: 0
            year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull() ?: 0
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            bitrateKbps = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000

            val embedded = retriever.embeddedPicture
            if (embedded != null && embedded.isNotEmpty()) {
                val hashKey = sha256Hex(embedded).take(24)
                val target = File(coverCacheDir, "$hashKey.img")
                if (!target.exists()) target.writeBytes(embedded)
                coverPath = target.absolutePath
            }
        } finally {
            runCatching { retriever.release() }
        }

        Track(
            id = randomUuid(),
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            genre = genre,
            trackNumber = trackNum,
            year = year,
            durationMs = durationMs,
            format = format,
            bitrateKbps = bitrateKbps,
            sourceType = AudioSourceType.LOCAL,
            localUri = uri.toString(),
            coverArtPath = coverPath,
            contentHash = computeFastHash(uri, displayName, sizeBytes),
            fileSizeBytes = sizeBytes,
            addedAt = currentTimeMillis(),
        )
    }.getOrNull()

    private fun extractAndCacheCoverArt(uri: Uri, key: String): String? {
        val outFile = File(coverCacheDir, "$key.img")
        if (outFile.exists() && outFile.length() > 0L) return outFile.absolutePath
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val art = retriever.embeddedPicture ?: return null
            outFile.writeBytes(art)
            outFile.absolutePath
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun computeFastHash(uri: Uri, name: String, sizeBytes: Long): String {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val sample = ByteArray(65536)
                val read = input.read(sample)
                val payload = if (read > 0) sample.copyOf(read) else "$name:$sizeBytes".toByteArray()
                sha256Hex(payload + sizeBytes.toString().toByteArray())
            }
        }.getOrNull() ?: sha256Hex("$name:$sizeBytes".toByteArray())
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun queryFileSize(uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        }
    }.getOrNull() ?: 0L
}
