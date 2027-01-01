package com.sonora.music.backend.web

import com.sonora.music.backend.config.SonoraPrincipal
import com.sonora.music.backend.domain.TrackSourceType
import com.sonora.music.backend.service.AuthResult
import com.sonora.music.backend.service.AuthService
import com.sonora.music.backend.service.MediaLibraryService
import com.sonora.music.backend.service.PlaylistDto
import com.sonora.music.backend.service.ScanResultDto
import com.sonora.music.backend.service.SyncRequest
import com.sonora.music.backend.service.SyncResponse
import com.sonora.music.backend.service.SyncService
import com.sonora.music.backend.service.TrackDto
import com.sonora.music.backend.service.UserProfileResponse
import org.springframework.core.io.FileSystemResource
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit

data class RegisterPayload(val username: String, val email: String, val password: String)
data class LoginPayload(val usernameOrEmail: String, val password: String)
data class PlaylistUpsertPayload(val name: String, val description: String = "", val trackIds: List<String> = emptyList())
data class ApiErrorResponse(val error: String, val message: String)

@RestController
@RequestMapping("/api")
class HealthController {
    @GetMapping("/health")
    fun health(): Map<String, Any> = mapOf(
        "status" to "UP",
        "service" to "sonora-backend",
        "timestamp" to System.currentTimeMillis(),
    )
}

@RestController
@RequestMapping("/api/auth")
class AuthController(
    private val authService: AuthService,
) {
    @PostMapping("/register")
    fun register(@RequestBody body: RegisterPayload): ResponseEntity<AuthResult> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(authService.register(body.username, body.email, body.password))

    @PostMapping("/login")
    fun login(@RequestBody body: LoginPayload): AuthResult =
        authService.login(body.usernameOrEmail, body.password)

    @GetMapping("/me")
    fun me(@AuthenticationPrincipal principal: SonoraPrincipal): UserProfileResponse =
        authService.getProfile(principal.userId)
}

@RestController
@RequestMapping("/api")
class LibraryController(
    private val mediaLibraryService: MediaLibraryService,
) {
    @GetMapping("/tracks")
    fun listTracks(
        @AuthenticationPrincipal principal: SonoraPrincipal,
        @RequestParam(required = false) q: String?,
    ): List<TrackDto> = mediaLibraryService.listTracks(principal.userId, q)

    @PostMapping("/tracks/upload", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun uploadTrack(
        @AuthenticationPrincipal principal: SonoraPrincipal,
        @RequestParam("file") file: MultipartFile,
    ): ResponseEntity<TrackDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(mediaLibraryService.storeUploadedTrack(principal.userId, file))

    @PostMapping("/library/scan")
    fun scanLibrary(@AuthenticationPrincipal principal: SonoraPrincipal): ScanResultDto =
        mediaLibraryService.scanMediaDirectory(principal.userId)

    @GetMapping("/tracks/{trackId}/cover")
    fun getCoverArt(
        @AuthenticationPrincipal principal: SonoraPrincipal,
        @PathVariable trackId: String,
    ): ResponseEntity<FileSystemResource> {
        val path = mediaLibraryService.resolveCoverArtPath(principal.userId, trackId)
            ?: return ResponseEntity.notFound().build()
        val ext = path.fileName.toString().substringAfterLast('.', "jpg").lowercase()
        val mediaType = if (ext == "png") MediaType.IMAGE_PNG else MediaType.IMAGE_JPEG
        return ResponseEntity.ok()
            .contentType(mediaType)
            .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePrivate())
            .body(FileSystemResource(path))
    }
}

/**
 * RFC 7233 HTTP Byte-Range audio streaming endpoint supporting ExoPlayer and Windows Desktop clients.
 */
@RestController
@RequestMapping("/api/stream")
class StreamController(
    private val mediaLibraryService: MediaLibraryService,
) {
    @GetMapping("/{trackId}")
    fun streamAudio(
        @AuthenticationPrincipal principal: SonoraPrincipal,
        @PathVariable trackId: String,
        @RequestHeader(value = HttpHeaders.RANGE, required = false) rangeHeader: String?,
    ): ResponseEntity<StreamingResponseBody> {
        val track = mediaLibraryService.getTrackEntity(principal.userId, trackId)
        val localFilePath = track.filePath
        if (track.sourceType == TrackSourceType.EXTERNAL || localFilePath.isNullOrBlank()) {
            throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "External tracks cannot be streamed from local file storage; use /api/catalog/${track.provider}/tracks/${track.externalId}/stream-url",
            )
        }
        val file = File(localFilePath)
        if (!file.exists() || !file.isFile) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Audio file missing from storage")
        }

        val fileLength = file.length()
        val contentType = MediaType.parseMediaType(MediaLibraryService.contentTypeForFormat(track.format))
        val etag = "\"${track.id}-${file.lastModified()}-$fileLength\""

        if (rangeHeader.isNullOrBlank()) {
            val body = StreamingResponseBody { out ->
                file.inputStream().buffered(65_536).use { it.copyTo(out, 65_536) }
            }
            return ResponseEntity.ok()
                .contentType(contentType)
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.ETAG, etag)
                .contentLength(fileLength)
                .body(body)
        }

        val parsed = parseByteRange(rangeHeader, fileLength)
            ?: return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                .header(HttpHeaders.CONTENT_RANGE, "bytes */$fileLength")
                .build()

        val (start, end) = parsed
        val chunkLength = (end - start) + 1L

        val body = StreamingResponseBody { out ->
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buffer = ByteArray(65_536)
                var remaining = chunkLength
                while (remaining > 0L) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = raf.read(buffer, 0, toRead)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    remaining -= read
                }
            }
        }

        return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
            .contentType(contentType)
            .header(HttpHeaders.ACCEPT_RANGES, "bytes")
            .header(HttpHeaders.ETAG, etag)
            .header(HttpHeaders.CONTENT_RANGE, "bytes $start-$end/$fileLength")
            .contentLength(chunkLength)
            .body(body)
    }

    private fun parseByteRange(header: String, totalLength: Long): Pair<Long, Long>? {
        if (totalLength <= 0L || !header.startsWith("bytes=", ignoreCase = true)) return null
        val rangeSpec = header.substringAfter('=').substringBefore(',').trim()
        val parts = rangeSpec.split('-', limit = 2)
        if (parts.size != 2) return null

        val startPart = parts[0].trim()
        val endPart = parts[1].trim()

        val start: Long
        val end: Long
        if (startPart.isEmpty()) {
            val suffixLen = endPart.toLongOrNull() ?: return null
            if (suffixLen <= 0L) return null
            start = (totalLength - suffixLen).coerceAtLeast(0L)
            end = totalLength - 1L
        } else {
            start = startPart.toLongOrNull() ?: return null
            end = if (endPart.isEmpty()) totalLength - 1L else (endPart.toLongOrNull() ?: return null)
        }

        if (start < 0L || start >= totalLength || end < start) return null
        return start to end.coerceAtMost(totalLength - 1L)
    }
}

@RestController
@RequestMapping("/api/playlists")
class PlaylistController(
    private val syncService: SyncService,
) {
    @GetMapping
    fun list(@AuthenticationPrincipal principal: SonoraPrincipal): List<PlaylistDto> =
        syncService.listActivePlaylists(principal.userId)

    @PostMapping
    fun create(
        @AuthenticationPrincipal principal: SonoraPrincipal,
        @RequestBody body: PlaylistUpsertPayload,
    ): ResponseEntity<PlaylistDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(syncService.createPlaylist(principal.userId, body.name, body.description, body.trackIds))

    @PutMapping("/{id}")
    fun update(
        @AuthenticationPrincipal principal: SonoraPrincipal,
        @PathVariable id: String,
        @RequestBody body: PlaylistUpsertPayload,
    ): PlaylistDto = syncService.updatePlaylist(principal.userId, id, body.name, body.description, body.trackIds)

    @DeleteMapping("/{id}")
    fun delete(
        @AuthenticationPrincipal principal: SonoraPrincipal,
        @PathVariable id: String,
    ): ResponseEntity<Void> {
        syncService.softDeletePlaylist(principal.userId, id)
        return ResponseEntity.noContent().build()
    }
}

@RestController
@RequestMapping("/api/sync")
class SyncController(
    private val syncService: SyncService,
) {
    @PostMapping
    fun sync(
        @AuthenticationPrincipal principal: SonoraPrincipal,
        @RequestBody request: SyncRequest,
    ): SyncResponse = syncService.sync(principal.userId, request)
}

@RestControllerAdvice
class GlobalExceptionHandler {
    @ExceptionHandler(ResponseStatusException::class)
    fun handleStatus(ex: ResponseStatusException): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(ex.statusCode)
            .body(ApiErrorResponse(error = ex.statusCode.toString(), message = ex.reason ?: "Request failed"))

    @ExceptionHandler(Exception::class)
    fun handleUnexpected(ex: Exception): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(ApiErrorResponse(error = "INTERNAL_SERVER_ERROR", message = ex.message ?: "Unexpected server error"))
}
