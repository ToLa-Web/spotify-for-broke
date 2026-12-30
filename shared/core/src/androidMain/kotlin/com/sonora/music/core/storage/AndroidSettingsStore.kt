package com.sonora.music.core.storage

import android.content.Context
import com.sonora.music.core.model.UserSession
import com.sonora.music.core.platform.randomUuid
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AndroidSettingsStore(context: Context) : SettingsStore {
    private val prefs = context.applicationContext.getSharedPreferences("sonora_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    override fun loadSession(): UserSession {
        val raw = prefs.getString(KEY_SESSION, null)
        val parsed = raw?.let { runCatching { json.decodeFromString<UserSession>(it) }.getOrNull() }
        if (parsed != null && parsed.deviceId.isNotBlank()) return parsed
        val created = (parsed ?: UserSession()).copy(deviceId = "android-${randomUuid().take(8)}")
        saveSession(created)
        return created
    }

    @Synchronized
    override fun saveSession(session: UserSession) {
        prefs.edit().putString(KEY_SESSION, json.encodeToString(session)).apply()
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

    companion object {
        private const val KEY_SESSION = "user_session_json"
    }
}
