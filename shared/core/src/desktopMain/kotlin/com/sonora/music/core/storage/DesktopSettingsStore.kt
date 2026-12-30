package com.sonora.music.core.storage

import com.sonora.music.core.model.UserSession
import com.sonora.music.core.platform.randomUuid
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class DesktopSettingsStore(
    private val settingsFile: File = File(DesktopLocalDatabase.defaultAppDataDir(), "settings.json"),
) : SettingsStore {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    @Synchronized
    override fun loadSession(): UserSession {
        val parsed = if (settingsFile.exists()) {
            runCatching { json.decodeFromString<UserSession>(settingsFile.readText()) }.getOrNull()
        } else {
            null
        }
        if (parsed != null && parsed.deviceId.isNotBlank()) return parsed
        val created = (parsed ?: UserSession(serverUrl = "http://localhost:8080"))
            .copy(deviceId = "windows-${randomUuid().take(8)}")
        saveSession(created)
        return created
    }

    @Synchronized
    override fun saveSession(session: UserSession) {
        settingsFile.parentFile?.mkdirs()
        settingsFile.writeText(json.encodeToString(session))
    }

    @Synchronized
    override fun clearAuthTokens() {
        val current = loadSession()
        saveSession(
            current.copy(
                accessToken = null,
                userId = null,
                username = null,
                email = null,
                lastSyncedAt = 0L,
            ),
        )
    }
}
