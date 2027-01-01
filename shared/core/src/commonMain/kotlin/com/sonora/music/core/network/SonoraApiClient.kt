package com.sonora.music.core.network

import com.sonora.music.core.model.ApiErrorDto
import com.sonora.music.core.model.AuthResponse
import com.sonora.music.core.model.LoginRequest
import com.sonora.music.core.model.RegisterRequest
import com.sonora.music.core.model.RemoteTrackDto
import com.sonora.music.core.model.ScanResponseDto
import com.sonora.music.core.model.SyncRequestDto
import com.sonora.music.core.model.SyncResponseDto
import com.sonora.music.core.model.UserProfileDto
import com.sonora.music.core.platform.createPlatformHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json

class SonoraApiClient(
    internal val httpClient: HttpClient = createPlatformHttpClient(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private fun normalizeBaseUrl(url: String): String = url.trim().trimEnd('/')

    suspend fun healthCheck(serverUrl: String): Result<Boolean> = runCatching {
        val response = httpClient.get("${normalizeBaseUrl(serverUrl)}/api/health")
        response.status.isSuccess()
    }

    suspend fun register(
        serverUrl: String,
        username: String,
        email: String,
        password: String,
    ): Result<AuthResponse> = runCatching {
        val response = httpClient.post("${normalizeBaseUrl(serverUrl)}/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(username = username.trim(), email = email.trim(), password = password))
        }
        parseOrThrow(response)
    }

    suspend fun login(
        serverUrl: String,
        usernameOrEmail: String,
        password: String,
    ): Result<AuthResponse> = runCatching {
        val response = httpClient.post("${normalizeBaseUrl(serverUrl)}/api/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(usernameOrEmail = usernameOrEmail.trim(), password = password))
        }
        parseOrThrow(response)
    }

    suspend fun me(serverUrl: String, token: String): Result<UserProfileDto> = runCatching {
        val response = httpClient.get("${normalizeBaseUrl(serverUrl)}/api/auth/me") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        parseOrThrow(response)
    }

    suspend fun listTracks(serverUrl: String, token: String): Result<List<RemoteTrackDto>> = runCatching {
        val response = httpClient.get("${normalizeBaseUrl(serverUrl)}/api/tracks") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        parseOrThrow(response)
    }

    suspend fun scanServerLibrary(serverUrl: String, token: String): Result<ScanResponseDto> = runCatching {
        val response = httpClient.post("${normalizeBaseUrl(serverUrl)}/api/library/scan") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        parseOrThrow(response)
    }

    suspend fun sync(
        serverUrl: String,
        token: String,
        request: SyncRequestDto,
    ): Result<SyncResponseDto> = runCatching {
        val response = httpClient.post("${normalizeBaseUrl(serverUrl)}/api/sync") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        parseOrThrow(response)
    }

    suspend fun uploadTrack(
        serverUrl: String,
        token: String,
        fileName: String,
        fileBytes: ByteArray,
    ): Result<RemoteTrackDto> = runCatching {
        val response = httpClient.submitFormWithBinaryData(
            url = "${normalizeBaseUrl(serverUrl)}/api/tracks/upload",
            formData = formData {
                append(
                    key = "file",
                    value = fileBytes,
                    headers = Headers.build {
                        append(HttpHeaders.ContentDisposition, "filename=\"$fileName\"")
                        append(HttpHeaders.ContentType, ContentType.Application.OctetStream.toString())
                    },
                )
            },
        ) {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        parseOrThrow(response)
    }

    suspend fun fetchCoverArt(
        coverUrl: String,
        token: String?,
    ): ByteArray? = runCatching {
        val response = httpClient.get(coverUrl) {
            if (!token.isNullOrBlank()) {
                header(HttpHeaders.Authorization, "Bearer $token")
            }
        }
        if (response.status.isSuccess()) response.body<ByteArray>() else null
    }.getOrNull()

    fun buildStreamUrl(serverUrl: String, remoteTrackId: String): String =
        "${normalizeBaseUrl(serverUrl)}/api/stream/$remoteTrackId"

    fun buildCoverUrl(serverUrl: String, remoteTrackId: String): String =
        "${normalizeBaseUrl(serverUrl)}/api/tracks/$remoteTrackId/cover"

    private suspend inline fun <reified T> parseOrThrow(response: HttpResponse): T {
        if (response.status.isSuccess()) {
            return response.body()
        }
        val raw = runCatching { response.bodyAsText() }.getOrDefault("")
        val parsedMsg = runCatching { json.decodeFromString<ApiErrorDto>(raw) }
            .getOrNull()
            ?.let { it.message.ifBlank { it.error } }
            ?: raw.ifBlank { "HTTP ${response.status.value} ${response.status.description}" }
        throw IllegalStateException(parsedMsg)
    }
}
