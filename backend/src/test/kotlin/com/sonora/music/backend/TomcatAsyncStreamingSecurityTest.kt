package com.sonora.music.backend

import com.sonora.music.backend.service.AuthResult
import com.sonora.music.backend.service.TrackDto
import com.sonora.music.backend.web.RegisterPayload
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.client.TestRestTemplate
import org.springframework.core.io.ByteArrayResource
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.util.LinkedMultiValueMap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/**
 * Verifies StreamingResponseBody async servlet dispatch against a REAL embedded Tomcat server
 * (exercising CoyoteAdapter.asyncDispatch and Spring Security 6 AuthorizationFilter).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class TomcatAsyncStreamingSecurityTest {

    @Autowired
    private lateinit var restTemplate: TestRestTemplate

    @Test
    fun realTomcatAsyncStreamingSucceedsWithoutAccessDeniedAndProtectsUnauthenticatedRoutes() {
        // 1. Register user
        val regRes = restTemplate.postForEntity(
            "/api/auth/register",
            RegisterPayload("tomcat_stream_user", "tomcat@sonora.local", "Password123"),
            AuthResult::class.java,
        )
        assertEquals(HttpStatus.CREATED, regRes.statusCode)
        val token = regRes.body?.accessToken
        assertNotNull(token)

        // 2. Upload real WAV
        val wavBytes = generateWav()
        val fileResource = object : ByteArrayResource(wavBytes) {
            override fun getFilename(): String = "tomcat_async_test.wav"
        }
        val multipartBody = LinkedMultiValueMap<String, Any>().apply {
            add("file", fileResource)
        }
        val uploadHeaders = HttpHeaders().apply {
            contentType = MediaType.MULTIPART_FORM_DATA
            setBearerAuth(token!!)
        }
        val uploadRes = restTemplate.exchange(
            "/api/tracks/upload",
            HttpMethod.POST,
            HttpEntity(multipartBody, uploadHeaders),
            TrackDto::class.java,
        )
        assertEquals(HttpStatus.CREATED, uploadRes.statusCode)
        val trackId = uploadRes.body!!.id

        // 3. Unauthenticated stream request must be rejected with 401
        val unauthRes = restTemplate.getForEntity("/api/stream/$trackId", ByteArray::class.java)
        assertEquals(HttpStatus.UNAUTHORIZED, unauthRes.statusCode)

        // 4. Authenticated 206 Partial Content async stream on real Tomcat
        val rangeHeaders = HttpHeaders().apply {
            setBearerAuth(token!!)
            set(HttpHeaders.RANGE, "bytes=0-1023")
        }
        val rangeRes = restTemplate.exchange(
            "/api/stream/$trackId",
            HttpMethod.GET,
            HttpEntity<Void>(rangeHeaders),
            ByteArray::class.java,
        )
        assertEquals(HttpStatus.PARTIAL_CONTENT, rangeRes.statusCode)
        assertEquals("bytes", rangeRes.headers.getFirst(HttpHeaders.ACCEPT_RANGES))
        assertEquals("bytes 0-1023/${wavBytes.size}", rangeRes.headers.getFirst(HttpHeaders.CONTENT_RANGE))
        assertArrayEquals(wavBytes.copyOfRange(0, 1024), rangeRes.body)

        // 5. Authenticated full 200 OK async stream on real Tomcat
        val fullHeaders = HttpHeaders().apply { setBearerAuth(token!!) }
        val fullRes = restTemplate.exchange(
            "/api/stream/$trackId",
            HttpMethod.GET,
            HttpEntity<Void>(fullHeaders),
            ByteArray::class.java,
        )
        assertEquals(HttpStatus.OK, fullRes.statusCode)
        assertArrayEquals(wavBytes, fullRes.body)
    }

    private fun generateWav(): ByteArray {
        val sampleRate = 44100
        val channels = 2
        val bitsPerSample = 16
        val numSamples = sampleRate / 2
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
