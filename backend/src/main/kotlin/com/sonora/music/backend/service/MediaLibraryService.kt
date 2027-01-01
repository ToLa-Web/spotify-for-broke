package com.sonora.music.backend.service

import com.sonora.music.backend.config.SonoraProperties
import com.sonora.music.backend.domain.TrackEntity
import com.sonora.music.backend.domain.TrackSourceType
import com.sonora.music.backend.repository.TrackRepository
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.server.ResponseStatusException
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger
import javax.sound.sampled.AudioSystem

data class TrackDto(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val trackNumber: Int,
    val year: Int,
    val durationMs: Long,
    val format: String,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val fileSizeBytes: Long,
    val contentHash: String?,
    val hasCoverArt: Boolean,
    val addedAt: Long,
    val sourceType: String = TrackSourceType.LOCAL.name,
    val provider: String? = null,
    val externalId: String? = null,
    val externalArtworkUrl: String? = null,
    val externalPageUrl: String? = null,
    val licenseInfo: String? = null,
)

data class ScanResultDto(
    val scannedFiles: Int,
    val addedTracks: Int,
    val updatedTracks: Int,
    val mediaDirectory: String,
)

@Service
class MediaLibraryService(
    private val properties: SonoraProperties,
    private val trackRepository: TrackRepository,
) {
    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    private fun mediaRoot(): File = File(properties.storage.mediaDir).apply { mkdirs() }
    private fun coverRoot(): File = File(properties.storage.coverDir).apply { mkdirs() }

    fun listTracks(ownerId: String, query: String?): List<TrackDto> {
        val all = trackRepository.findAllByOwnerIdOrderByAddedAtDesc(ownerId)
        val filtered = if (query.isNullOrBlank()) {
            all
        } else {
            val q = query.trim().lowercase()
            all.filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q) ||
                    it.genre.lowercase().contains(q) ||
                    (it.provider?.lowercase()?.contains(q) == true)
            }
        }
        return filtered.map { it.toDto() }
    }

    fun getTrackEntity(ownerId: String, trackId: String): TrackEntity {
        return trackRepository.findByIdAndOwnerId(trackId, ownerId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Track not found")
    }

    fun storeUploadedTrack(ownerId: String, multipart: MultipartFile): TrackDto {
        val originalName = multipart.originalFilename?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
            ?.takeIf { it.isNotBlank() }
            ?: "upload_${System.currentTimeMillis()}.mp3"

        val ext = originalName.substringAfterLast('.', "").lowercase()
        if (ext !in SUPPORTED_EXTENSIONS) {
            throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Unsupported audio format '.$ext'. Supported: ${SUPPORTED_EXTENSIONS.joinToString()}",
            )
        }

        val userDir = File(File(mediaRoot(), "uploads"), ownerId).apply { mkdirs() }
        val targetFile = File(userDir, "${UUID.randomUUID().toString().take(8)}_$originalName")
        multipart.transferTo(targetFile.toPath())

        val entity = indexAudioFile(ownerId, targetFile)
        return entity.toDto()
    }

    fun scanMediaDirectory(ownerId: String): ScanResultDto {
        val root = mediaRoot()
        val files = root.walkTopDown()
            .maxDepth(10)
            .filter { it.isFile && it.extension.lowercase() in SUPPORTED_EXTENSIONS }
            .toList()

        var added = 0
        var updated = 0
        for (file in files) {
            val existed = trackRepository.findByOwnerIdAndFilePath(ownerId, file.absolutePath) != null
            indexAudioFile(ownerId, file)
            if (existed) updated++ else added++
        }

        return ScanResultDto(
            scannedFiles = files.size,
            addedTracks = added,
            updatedTracks = updated,
            mediaDirectory = root.absolutePath,
        )
    }

    fun resolveCoverArtPath(ownerId: String, trackId: String): Path? {
        val entity = getTrackEntity(ownerId, trackId)
        val p = entity.coverArtPath ?: return null
        val path = Path.of(p)
        return if (Files.exists(path) && Files.isRegularFile(path)) path else null
    }

    private fun indexAudioFile(ownerId: String, file: File): TrackEntity {
        val now = System.currentTimeMillis()
        val hash = computeFastHash(file)
        val existing = trackRepository.findByOwnerIdAndFilePath(ownerId, file.absolutePath)
            ?: trackRepository.findByOwnerIdAndContentHash(ownerId, hash)

        val ext = file.extension.uppercase()
        var title = file.nameWithoutExtension
        var artist = "Unknown Artist"
        var album = file.parentFile?.name?.takeIf { it != ownerId && it != "media" && it != "uploads" } ?: "Unknown Album"
        var albumArtist = artist
        var genre = ""
        var trackNumber = 0
        var releaseYear = 0
        var durationMs = 0L
        var bitrateKbps = 0
        var sampleRateHz = 44100
        var coverArtPath: String? = existing?.coverArtPath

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
                releaseYear = tag.getFirst(FieldKey.YEAR)?.take(4)?.toIntOrNull() ?: 0

                val artBytes = tag.firstArtwork?.binaryData
                if (artBytes != null && artBytes.isNotEmpty()) {
                    val artKey = sha256Hex(artBytes).take(24)
                    val artFile = File(coverRoot(), "$artKey.jpg")
                    if (!artFile.exists()) artFile.writeBytes(artBytes)
                    coverArtPath = artFile.absolutePath
                }
            }
        }

        if (durationMs == 0L && ext == "WAV") {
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

        if (coverArtPath == null) {
            coverArtPath = listOf("cover.jpg", "cover.png", "folder.jpg", "folder.png", "front.jpg")
                .map { File(file.parentFile, it) }
                .firstOrNull { it.exists() && it.isFile }
                ?.absolutePath
        }

        val entity = existing?.apply {
            this.title = title
            this.artist = artist
            this.album = album
            this.albumArtist = albumArtist
            this.genre = genre
            this.trackNumber = trackNumber
            this.releaseYear = releaseYear
            this.durationMs = durationMs
            this.format = ext
            this.bitrateKbps = bitrateKbps
            this.sampleRateHz = sampleRateHz
            this.filePath = file.absolutePath
            this.fileSizeBytes = file.length()
            this.contentHash = hash
            this.coverArtPath = coverArtPath
            this.updatedAt = now
        } ?: TrackEntity(
            id = UUID.randomUUID().toString(),
            ownerId = ownerId,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            genre = genre,
            trackNumber = trackNumber,
            releaseYear = releaseYear,
            durationMs = durationMs,
            format = ext,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            filePath = file.absolutePath,
            fileSizeBytes = file.length(),
            contentHash = hash,
            coverArtPath = coverArtPath,
            addedAt = now,
            updatedAt = now,
        )

        return trackRepository.save(entity)
    }

    private fun computeFastHash(file: File): String = runCatching {
        FileInputStream(file).use { fis ->
            val buf = ByteArray(65_536)
            val read = fis.read(buf)
            val payload = if (read > 0) buf.copyOf(read) else file.name.toByteArray()
            sha256Hex(payload + file.length().toString().toByteArray())
        }
    }.getOrElse { sha256Hex("${file.absolutePath}:${file.length()}".toByteArray()) }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun toTrackDto(entity: TrackEntity): TrackDto = entity.toDto()

    fun TrackEntity.toDto(): TrackDto = TrackDto(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        genre = genre,
        trackNumber = trackNumber,
        year = releaseYear,
        durationMs = durationMs,
        format = format,
        bitrateKbps = bitrateKbps,
        sampleRateHz = sampleRateHz,
        fileSizeBytes = fileSizeBytes,
        contentHash = contentHash,
        hasCoverArt = sourceType == TrackSourceType.LOCAL && !coverArtPath.isNullOrBlank() && File(coverArtPath!!).exists(),
        addedAt = addedAt,
        sourceType = sourceType.name,
        provider = provider,
        externalId = externalId,
        externalArtworkUrl = externalArtworkUrl,
        externalPageUrl = externalPageUrl,
        licenseInfo = licenseInfo,
    )

    companion object {
        val SUPPORTED_EXTENSIONS = setOf("mp3", "flac", "wav", "ogg", "m4a", "opus")

        fun contentTypeForFormat(format: String): String = when (format.lowercase()) {
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "opus" -> "audio/opus"
            else -> "application/octet-stream"
        }
    }
}
