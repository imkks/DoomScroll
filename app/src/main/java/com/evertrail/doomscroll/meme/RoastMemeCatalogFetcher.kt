package com.evertrail.doomscroll.meme

import com.evertrail.doomscroll.core.config.HttpGetTransport
import com.evertrail.doomscroll.core.config.HttpsUrlConnectionTransport
import com.evertrail.doomscroll.core.config.RemoteDetectorConfigFetcher
import com.evertrail.doomscroll.core.config.RemoteSyncResult
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read-only HTTPS fetcher for remote roast meme/GIF catalog JSON.
 * Reuses HttpGetTransport from core.config; uploads zero user data.
 */
@Singleton
class RoastMemeCatalogFetcher(
    private val appPreferences: AppPreferences,
    private val catalogStore: RoastMemeCatalogStore,
    private val transport: HttpGetTransport
) {
    @Inject
    constructor(
        appPreferences: AppPreferences,
        catalogStore: RoastMemeCatalogStore
    ) : this(appPreferences, catalogStore, HttpsUrlConnectionTransport())

    suspend fun sync(urlOverride: String? = null): RemoteSyncResult = withContext(Dispatchers.IO) {
        val url = (urlOverride ?: appPreferences.remoteRoastCatalogUrl).trim()
        if (url.isEmpty()) return@withContext RemoteSyncResult.SkippedNoUrl
        if (!url.startsWith("https://", ignoreCase = true)) {
            return@withContext RemoteSyncResult.Rejected("Only HTTPS URLs are permitted")
        }

        val response = runCatching {
            transport.get(
                url = url,
                ifNoneMatch = appPreferences.remoteRoastCatalogEtag,
                maxBytes = RemoteDetectorConfigFetcher.MAX_PAYLOAD_BYTES
            )
        }.getOrElse { err ->
            return@withContext RemoteSyncResult.NetworkError(err.message ?: "Request failed")
        }

        when {
            response.code == HttpURLConnection.HTTP_NOT_MODIFIED -> RemoteSyncResult.NotModified
            response.code in 200..299 -> {
                val body = response.body
                if (body.isNullOrBlank()) {
                    return@withContext RemoteSyncResult.Rejected("Empty response body")
                }
                val applied = catalogStore.applyRemoteJson(body, response.etag)
                if (applied) {
                    RemoteSyncResult.Updated(catalogStore.current.version)
                } else {
                    RemoteSyncResult.Rejected("Invalid catalog JSON or older version")
                }
            }
            else -> RemoteSyncResult.NetworkError("HTTP ${response.code}")
        }
    }
}
