package com.sonora.music.core.platform

import io.ktor.client.HttpClient

expect fun currentTimeMillis(): Long

expect fun randomUuid(): String

expect fun sha256Hex(bytes: ByteArray): String

expect fun createPlatformHttpClient(): HttpClient

expect fun readLocalFileBytes(path: String): ByteArray?
