package com.sonora.music.backend.provider

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.net.http.HttpClient
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

@Configuration
class ProviderHttpConfig {

    @Bean
    @Qualifier("providerRestClient")
    fun providerRestClient(builder: RestClient.Builder): RestClient {
        val jdkClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
        val requestFactory = JdkClientHttpRequestFactory(jdkClient).apply {
            setReadTimeout(Duration.ofSeconds(15))
        }
        return builder
            .requestFactory(requestFactory)
            .build()
    }

    @Bean
    @Qualifier("providerNoRedirectRestClient")
    fun providerNoRedirectRestClient(builder: RestClient.Builder): RestClient {
        val jdkClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
        val requestFactory = JdkClientHttpRequestFactory(jdkClient).apply {
            setReadTimeout(Duration.ofSeconds(12))
        }
        return builder
            .requestFactory(requestFactory)
            .build()
    }
}

/**
 * Lightweight bounded in-memory TTL cache for provider metadata (zero extra dependencies).
 */
class TtlCache<K : Any, V : Any>(
    private val maxEntries: Int = 256,
) {
    private data class Entry<V>(
        val value: V,
        val expiresAtMs: Long,
    )

    private val entries = ConcurrentHashMap<K, Entry<V>>()

    fun get(key: K): V? {
        val entry = entries[key] ?: return null
        if (System.currentTimeMillis() > entry.expiresAtMs) {
            entries.remove(key, entry)
            return null
        }
        return entry.value
    }

    fun put(key: K, value: V, ttlMs: Long) {
        if (entries.size >= maxEntries) {
            val now = System.currentTimeMillis()
            entries.entries.removeIf { it.value.expiresAtMs <= now }
            if (entries.size >= maxEntries) {
                entries.keys.firstOrNull()?.let { entries.remove(it) }
            }
        }
        entries[key] = Entry(value, System.currentTimeMillis() + ttlMs)
    }

    fun clear() = entries.clear()
}

internal object ProviderHttpSupport {
    fun <T> execute(provider: MusicProvider, operation: String, block: () -> T): T {
        return try {
            block()
        } catch (ex: ProviderException) {
            throw ex
        } catch (ex: RestClientResponseException) {
            val code = ex.statusCode.value()
            when (code) {
                404 -> throw ProviderNotFoundException(provider, "${provider.displayName} item not found ($operation)")
                429 -> {
                    val retryAfter = ex.responseHeaders?.getFirst("Retry-After")?.toLongOrNull()
                    throw ProviderRateLimitException(provider, retryAfter)
                }
                401, 403 -> throw ProviderUnavailableException(
                    provider,
                    "${provider.displayName} rejected request ($code) during $operation",
                )
                else -> throw ProviderUnavailableException(
                    provider,
                    "${provider.displayName} returned HTTP $code during $operation",
                )
            }
        } catch (ex: ResourceAccessException) {
            throw ProviderUnavailableException(
                provider,
                "${provider.displayName} network timeout or unreachable during $operation",
                ex,
            )
        } catch (ex: Exception) {
            throw ProviderUnavailableException(
                provider,
                "${provider.displayName} failed during $operation: ${ex.javaClass.simpleName}",
                ex,
            )
        }
    }
}
