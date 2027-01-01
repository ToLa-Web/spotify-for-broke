package com.sonora.music.backend.config

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import jakarta.servlet.DispatcherType
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import org.springframework.web.filter.OncePerRequestFilter
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Date
import javax.crypto.SecretKey

@ConfigurationProperties(prefix = "sonora")
data class SonoraProperties(
    val storage: StorageProperties = StorageProperties(),
    val security: SecurityProperties = SecurityProperties(),
    val providers: ProvidersProperties = ProvidersProperties(),
) {
    data class StorageProperties(
        val mediaDir: String = "./sonora-data/media",
        val coverDir: String = "./sonora-data/covers",
    )

    data class SecurityProperties(
        val jwtSecret: String = "sonora-personal-music-streaming-jwt-secret-key-change-in-production-2026!",
        val jwtExpirationMs: Long = 2_592_000_000L,
    ) {
        override fun toString(): String =
            "SecurityProperties(jwtSecret=[REDACTED], jwtExpirationMs=$jwtExpirationMs)"
    }

    data class ProvidersProperties(
        val audius: AudiusProperties = AudiusProperties(),
        val jamendo: JamendoProperties = JamendoProperties(),
        val internetArchive: InternetArchiveProperties = InternetArchiveProperties(),
    )

    data class AudiusProperties(
        val appName: String = "Sonora",
        val apiKey: String = "",
        val bearerToken: String = "",
        val baseUrl: String = "https://api.audius.co",
    ) {
        val isConfigured: Boolean get() = apiKey.isNotBlank() || bearerToken.isNotBlank()

        override fun toString(): String =
            "AudiusProperties(appName=$appName, apiKey=[REDACTED], bearerToken=[REDACTED], baseUrl=$baseUrl)"
    }

    data class JamendoProperties(
        val clientId: String = "",
        val clientSecret: String = "",
        val baseUrl: String = "https://api.jamendo.com/v3.0",
    ) {
        val isConfigured: Boolean get() = clientId.isNotBlank()

        override fun toString(): String =
            "JamendoProperties(clientId=[REDACTED], clientSecret=[REDACTED], baseUrl=$baseUrl)"
    }

    data class InternetArchiveProperties(
        val baseUrl: String = "https://archive.org",
        val userAgent: String = "Sonora/1.0 (personal music player)",
    )
}

data class SonoraPrincipal(
    val userId: String,
    val username: String,
    val role: String,
)

@Service
class JwtService(
    private val properties: SonoraProperties,
) {
    private val signingKey: SecretKey by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(properties.security.jwtSecret.toByteArray(StandardCharsets.UTF_8))
        Keys.hmacShaKeyFor(digest)
    }

    fun generateToken(userId: String, username: String, role: String): String {
        val now = System.currentTimeMillis()
        return Jwts.builder()
            .subject(userId)
            .claim("username", username)
            .claim("role", role)
            .issuedAt(Date(now))
            .expiration(Date(now + properties.security.jwtExpirationMs))
            .signWith(signingKey)
            .compact()
    }

    fun parsePrincipal(token: String): SonoraPrincipal? = runCatching {
        val claims = Jwts.parser()
            .verifyWith(signingKey)
            .build()
            .parseSignedClaims(token)
            .payload
        SonoraPrincipal(
            userId = claims.subject,
            username = claims["username"]?.toString() ?: "",
            role = claims["role"]?.toString() ?: "USER",
        )
    }.getOrNull()
}

@Component
class JwtAuthenticationFilter(
    private val jwtService: JwtService,
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val authHeader = request.getHeader("Authorization")
        val rawToken = when {
            !authHeader.isNullOrBlank() && authHeader.startsWith("Bearer ", ignoreCase = true) ->
                authHeader.substring(7).trim()
            else -> request.getParameter("token")?.trim()
        }

        if (!rawToken.isNullOrBlank() && SecurityContextHolder.getContext().authentication == null) {
            val principal = jwtService.parsePrincipal(rawToken)
            if (principal != null) {
                val auth = UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    listOf(SimpleGrantedAuthority("ROLE_${principal.role}")),
                )
                SecurityContextHolder.getContext().authentication = auth
            }
        }
        filterChain.doFilter(request, response)
    }
}

@Configuration
@EnableWebSecurity
class SecurityConfig(
    private val jwtAuthenticationFilter: JwtAuthenticationFilter,
) {
    @Bean
    fun passwordEncoder(): PasswordEncoder = BCryptPasswordEncoder()

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val config = CorsConfiguration().apply {
            allowedOriginPatterns = listOf("*")
            allowedMethods = listOf("GET", "POST", "PUT", "DELETE", "OPTIONS", "HEAD")
            allowedHeaders = listOf("*")
            exposedHeaders = listOf("Accept-Ranges", "Content-Range", "Content-Length", "ETag")
        }
        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/**", config)
        }
    }

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain {
        return http
            .csrf { it.disable() }
            .cors { it.configurationSource(corsConfigurationSource()) }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .exceptionHandling { it.authenticationEntryPoint(HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)) }
            .authorizeHttpRequests { auth ->
                auth.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.ERROR).permitAll()
                auth.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                auth.requestMatchers("/api/health", "/api/auth/register", "/api/auth/login").permitAll()
                auth.anyRequest().authenticated()
            }
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter::class.java)
            .build()
    }
}
