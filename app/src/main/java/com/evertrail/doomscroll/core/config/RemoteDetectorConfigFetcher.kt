package com.evertrail.doomscroll.core.config

import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

data class HttpGetResponse(
    val code: Int,
    val body: String? = null,
    val etag: String? = null
)

interface HttpGetTransport {
    fun get(url: String, ifNoneMatch: String?, maxBytes: Int): HttpGetResponse
}

class HttpsUrlConnectionTransport : HttpGetTransport {
    override fun get(url: String, ifNoneMatch: String?, maxBytes: Int): HttpGetResponse {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            if (!ifNoneMatch.isNullOrBlank()) {
                setRequestProperty("If-None-Match", ifNoneMatch)
            }
        }
        return try {
            val code = connection.responseCode
            val etag = connection.getHeaderField("ETag")
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                HttpGetResponse(code = code, body = null, etag = etag)
            } else if (code in 200..299) {
                val body = connection.inputStream.use { input ->
                    val buffer = ByteArray(4096)
                    val out = ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > maxBytes) {
                            throw IllegalStateException("Remote config payload exceeded $maxBytes bytes")
                        }
                        out.write(buffer, 0, read)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
                HttpGetResponse(code = code, body = body, etag = etag)
            } else {
                HttpGetResponse(code = code, body = null, etag = etag)
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TIMEOUT_MS = 10_000
    }
}

sealed interface RemoteSyncResult {
    data class Updated(val version: Int) : RemoteSyncResult
    data object NotModified : RemoteSyncResult
    data object SkippedNoUrl : RemoteSyncResult
    data class Rejected(val reason: String) : RemoteSyncResult
    data class NetworkError(val reason: String) : RemoteSyncResult
}

/**
 * Read-only HTTPS fetcher for remote detector rules JSON.
 * Uploads zero user data; supports ETag 304 caching and strict schema validation.
 */
@Singleton
class RemoteDetectorConfigFetcher(
    private val appPreferences: AppPreferences,
    private val rulesStore: DetectorRulesStore,
    private val transport: HttpGetTransport
) {
    @Inject
    constructor(
        appPreferences: AppPreferences,
        rulesStore: DetectorRulesStore
    ) : this(appPreferences, rulesStore, HttpsUrlConnectionTransport())

    suspend fun sync(
        urlOverride: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): RemoteSyncResult = withContext(Dispatchers.IO) {
        val url = (urlOverride ?: appPreferences.remoteRulesUrl).trim()
        if (url.isEmpty()) return@withContext RemoteSyncResult.SkippedNoUrl
        if (!url.startsWith("https://", ignoreCase = true)) {
            return@withContext RemoteSyncResult.Rejected("Only HTTPS URLs are permitted")
        }

        val response = runCatching {
            transport.get(
                url = url,
                ifNoneMatch = appPreferences.remoteRulesEtag,
                maxBytes = MAX_PAYLOAD_BYTES
            )
        }.getOrElse { err ->
            return@withContext RemoteSyncResult.NetworkError(err.message ?: "Request failed")
        }

        when {
            response.code == HttpURLConnection.HTTP_NOT_MODIFIED -> {
                rulesStore.markCheckedNoChange(nowMs)
                RemoteSyncResult.NotModified
            }
            response.code in 200..299 -> {
                val body = response.body
                if (body.isNullOrBlank()) {
                    return@withContext RemoteSyncResult.Rejected("Empty response body")
                }
                val applied = rulesStore.applyRemoteJson(body, response.etag, nowMs)
                if (applied) {
                    RemoteSyncResult.Updated(rulesStore.current.version)
                } else {
                    RemoteSyncResult.Rejected("Invalid JSON schema or older version")
                }
            }
            else -> RemoteSyncResult.NetworkError("HTTP ${response.code}")
        }
    }

    companion object {
        const val MAX_PAYLOAD_BYTES = 256 * 1024
    }
}
