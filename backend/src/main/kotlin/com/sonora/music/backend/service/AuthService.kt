package com.sonora.music.backend.service

import com.sonora.music.backend.config.JwtService
import com.sonora.music.backend.domain.UserEntity
import com.sonora.music.backend.repository.UserRepository
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

data class AuthResult(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val user: UserProfileResponse,
)

data class UserProfileResponse(
    val id: String,
    val username: String,
    val email: String,
)

@Service
class AuthService(
    private val userRepository: UserRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtService: JwtService,
) {
    fun register(username: String, email: String, password: String): AuthResult {
        val cleanUser = username.trim()
        val cleanEmail = email.trim().lowercase()
        if (cleanUser.length < 3) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Username must be at least 3 characters")
        }
        if (!cleanEmail.contains("@")) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid email address is required")
        }
        if (password.length < 6) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at least 6 characters")
        }
        if (userRepository.existsByUsernameIgnoreCase(cleanUser)) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Username already exists")
        }
        if (userRepository.existsByEmailIgnoreCase(cleanEmail)) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Email already registered")
        }

        val now = System.currentTimeMillis()
        val entity = userRepository.save(
            UserEntity(
                id = UUID.randomUUID().toString(),
                username = cleanUser,
                email = cleanEmail,
                passwordHash = passwordEncoder.encode(password),
                role = "USER",
                createdAt = now,
                updatedAt = now,
            ),
        )
        val token = jwtService.generateToken(entity.id, entity.username, entity.role)
        return AuthResult(
            accessToken = token,
            user = UserProfileResponse(entity.id, entity.username, entity.email),
        )
    }

    fun login(usernameOrEmail: String, password: String): AuthResult {
        val key = usernameOrEmail.trim()
        val user = userRepository.findByUsernameIgnoreCase(key)
            ?: userRepository.findByEmailIgnoreCase(key)
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials")

        if (!passwordEncoder.matches(password, user.passwordHash)) {
            throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials")
        }
        val token = jwtService.generateToken(user.id, user.username, user.role)
        return AuthResult(
            accessToken = token,
            user = UserProfileResponse(user.id, user.username, user.email),
        )
    }

    fun getProfile(userId: String): UserProfileResponse {
        val user = userRepository.findById(userId)
            .orElseThrow { ResponseStatusException(HttpStatus.NOT_FOUND, "User not found") }
        return UserProfileResponse(user.id, user.username, user.email)
    }
}
