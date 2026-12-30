package com.sonora.music.desktop.scanner

import com.sonora.music.core.library.LocalAudioImporter
import com.sonora.music.core.model.AudioFormat
import com.sonora.music.core.model.AudioSourceType
import com.sonora.music.core.model.Track
import com.sonora.music.core.platform.currentTimeMillis
import com.sonora.music.core.platform.randomUuid
import com.sonora.music.core.platform.sha256Hex
import com.sonora.music.core.storage.DesktopLocalDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.io.FileInputStream
import java.util.logging.Level
import java.util.logging.Logger
import javax.sound.sampled.AudioSystem
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.UIManager
import javax.swing.filechooser.FileNameExtensionFilter

class DesktopLocalAudioImporter(
    private val coverCacheDir: File = File(DesktopLocalDatabase.defaultAppDataDir(), "cover_cache").apply { mkdirs() },
) : LocalAudioImporter {

    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    override suspend fun scanDefaultMusicFolders(): List<Track> = withContext(Dispatchers.IO) {
        val userHome = File(System.getProperty("user.home"))
        val candidates = listOf(
            File(userHome, "Music"),
            File(userHome, "Downloads"),
        ).filter { it.exists() && it.isDirectory }
        candidates.flatMap { scanPath(it) }
    }

    override suspend fun importFromPathOrUri(uriOrPath: String): List<Track> = withContext(Dispatchers.IO) {
        val file = File(uriOrPath)
        if (!file.exists()) return@withContext emptyList()
        scanPath(file)
    }

    suspend fun importSelectedFiles(files: List<File>): List<Track> = withContext(Dispatchers.IO) {
        files.flatMap { scanPath(it) }
    }

    fun pickFilesOrFoldersInteractive(): List<File> {
        var chosen: List<File> = emptyList()
        val runnable = Runnable {
            runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
            val chooser = JFileChooser(File(System.getProperty("user.home"), "Music")).apply {
                dialogTitle = "Import Audio Files or Music Folders into Sonora"
                fileSelectionMode = JFileChooser.FILES_AND_DIRECTORIES
                isMultiSelectionEnabled = true
                fileFilter = FileNameExtensionFilter(
                    "Audio Files (MP3, FLAC, WAV, OGG, M4A, OPUS)",
                    "mp3", "flac", "wav", "ogg", "m4a", "opus",
                )
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                chosen = chooser.selectedFiles?.toList().orEmpty()
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            runnable.run()
        } else {
            SwingUtilities.invokeAndWait(runnable)
        }
        return chosen
    }

    private fun scanPath(root: File): List<Track> {
        val files = if (root.isDirectory) {
            root.walkTopDown()
                .maxDepth(8)
                .filter { it.isFile && it.extension.lowercase() in SUPPORTED_EXTENSIONS }
                .toList()
        } else if (root.isFile && root.extension.lowercase() in SUPPORTED_EXTENSIONS) {
            listOf(root)
        } else {
            emptyList()
        }
        return files.mapNotNull { readTrackMetadata(it) }
    }

    fun readTrackMetadata(file: File): Track? = runCatching {
        val format = AudioFormat.fromExtension(file.extension)
        var title = file.nameWithoutExtension
        var artist = "Unknown Artist"
        var album = file.parentFile?.name ?: "Unknown Album"
        var albumArtist = artist
        var genre = ""
        var trackNumber = 0
        var year = 0
        var durationMs = 0L
        var bitrateKbps = 0
        var sampleRateHz = 44100
        var coverArtPath: String? = null

        runCatching {
            val audioFile = AudioFileIO.read(file)
            val header = audioFile.audioHeader
            if (header != null) {
                durationMs = (header.preciseTrackLength * 1000.0).toLong().coerceAtLeast(header.trackLength * 1000L)
                bitrateKbps = header.bitRateAsNumber.toInt()
                sampleRateHz = header.sampleRateAsNumber.takeIf { it > 0 } ?: 44100
            }
            val tag = audioFile.tag
            if (tag != null) {
                tag.getFirst(FieldKey.TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
                tag.getFirst(FieldKey.ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
                tag.getFirst(FieldKey.ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
                albumArtist = tag.getFirst(FieldKey.ALBUM_ARTIST)?.takeIf { it.isNotBlank() } ?: artist
                genre = tag.getFirst(FieldKey.GENRE).orEmpty()
                trackNumber = tag.getFirst(FieldKey.TRACK)?.substringBefore('/')?.toIntOrNull() ?: 0
                year = tag.getFirst(FieldKey.YEAR)?.take(4)?.toIntOrNull() ?: 0

                val artwork = tag.firstArtwork
                val artBytes = artwork?.binaryData
                if (artBytes != null && artBytes.isNotEmpty()) {
                    val key = sha256Hex(artBytes).take(24)
                    val target = File(coverCacheDir, "$key.img")
                    if (!target.exists()) target.writeBytes(artBytes)
                    coverArtPath = target.absolutePath
                }
            }
        }

        // Fallback duration calculation for uncompressed WAV files
        if (durationMs == 0L && format == AudioFormat.WAV) {
            runCatching {
                AudioSystem.getAudioInputStream(file).use { ais ->
                    val rate = ais.format.frameRate
                    if (ais.frameLength > 0 && rate > 0f) {
                        durationMs = ((ais.frameLength.toDouble() / rate) * 1000.0).toLong()
                    }
                    sampleRateHz = ais.format.sampleRate.toInt().takeIf { it > 0 } ?: 44100
                }
            }
        }

        // Fallback folder cover art (cover.jpg, folder.jpg, front.png)
        if (coverArtPath == null) {
            coverArtPath = findSiblingCoverArt(file.parentFile)
        }

        Track(
            id = randomUuid(),
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            genre = genre,
            trackNumber = trackNumber,
            year = year,
            durationMs = durationMs,
            format = format,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            sourceType = AudioSourceType.LOCAL,
            localUri = file.absolutePath,
            coverArtPath = coverArtPath,
            contentHash = computeFastHash(file),
            fileSizeBytes = file.length(),
            addedAt = currentTimeMillis(),
        )
    }.getOrNull()

    private fun findSiblingCoverArt(dir: File?): String? {
        if (dir == null || !dir.isDirectory) return null
        val names = listOf("cover.jpg", "cover.png", "folder.jpg", "folder.png", "front.jpg", "album.jpg")
        return names.map { File(dir, it) }.firstOrNull { it.exists() && it.isFile }?.absolutePath
    }

    private fun computeFastHash(file: File): String = runCatching {
        FileInputStream(file).use { fis ->
            val buf = ByteArray(65_536)
            val read = fis.read(buf)
            val payload = if (read > 0) buf.copyOf(read) else file.name.toByteArray()
            sha256Hex(payload + file.length().toString().toByteArray())
        }
    }.getOrElse { sha256Hex("${file.absolutePath}:${file.length()}".toByteArray()) }

    companion object {
        val SUPPORTED_EXTENSIONS = setOf("mp3", "flac", "wav", "ogg", "m4a", "opus")
    }
}
