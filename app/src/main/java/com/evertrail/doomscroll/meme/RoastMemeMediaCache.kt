package com.evertrail.doomscroll.meme

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import com.evertrail.doomscroll.ui.components.MascotMood
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

interface MediaDownloadTransport {
    fun download(url: String, maxBytes: Int): ByteArray?
}

class HttpsMediaDownloadTransport : MediaDownloadTransport {
    override fun download(url: String, maxBytes: Int): ByteArray? {
        if (!url.startsWith("https://", ignoreCase = true)) return null
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                val out = ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > maxBytes) return null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TIMEOUT_MS = 10_000
    }
}

/**
 * Disk-cached animated GIF / WebP loader using Android's native ImageDecoder (API 29+).
 * Supports both remote HTTPS URLs (with 15 MB LRU cache in cacheDir/roast_media) and
 * bundled offline asset:// clips so roast animations play smoothly with zero latency.
 */
@Singleton
class RoastMemeMediaCache(
    private val context: Context,
    private val transport: MediaDownloadTransport
) {
    @Inject
    constructor(
        @ApplicationContext context: Context
    ) : this(context, HttpsMediaDownloadTransport())

    private val cacheDir: File = File(context.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }

    suspend fun resolveCachedFile(meme: RoastMeme): File? = withContext(Dispatchers.IO) {
        val url = meme.url?.trim().orEmpty()
        if (!url.startsWith("https://", ignoreCase = true)) return@withContext null

        val target = cacheFileFor(meme.id, url)
        if (target.exists() && target.length() > 0L) {
            target.setLastModified(System.currentTimeMillis())
            return@withContext target
        }

        val bytes = runCatching { transport.download(url, MAX_CLIP_BYTES) }.getOrNull()
            ?: return@withContext null
        if (bytes.isEmpty()) return@withContext null

        val tmp = File(cacheDir, "${target.name}.tmp")
        val saved = runCatching {
            cacheDir.mkdirs()
            tmp.writeBytes(bytes)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }.getOrDefault(false)

        if (!saved) {
            runCatching { tmp.delete() }
            return@withContext null
        }

        trimCacheLru()
        target
    }

    suspend fun loadDrawable(
        meme: RoastMeme?,
        fallbackMood: MascotMood = MascotMood.JUDGING
    ): Drawable? = withContext(Dispatchers.IO) {
        val url = meme?.url?.trim().orEmpty()

        // 1. Remote HTTPS GIF / WebP via local LRU cache
        if (meme != null && url.startsWith("https://", ignoreCase = true)) {
            val file = resolveCachedFile(meme)
            if (file != null) {
                val decoded = runCatching {
                    ImageDecoder.decodeDrawable(ImageDecoder.createSource(file))
                }.getOrNull()
                if (decoded != null) return@withContext decoded
            }
        }

        // 2. Bundled asset:// animated WebP clip
        if (url.startsWith(ASSET_PREFIX, ignoreCase = true)) {
            val assetPath = url.removePrefix(ASSET_PREFIX)
            val decoded = decodeAssetDrawable(assetPath)
            if (decoded != null) return@withContext decoded
        }

        // 3. Guaranteed offline animated mascot WebP fallback
        decodeAssetDrawable(fallbackAssetFor(fallbackMood))
    }

    suspend fun prewarm(memes: List<RoastMeme>, maxCount: Int = 3) = withContext(Dispatchers.IO) {
        memes.asSequence()
            .filter { it.url?.startsWith("https://", ignoreCase = true) == true }
            .take(maxCount)
            .forEach { meme -> runCatching { resolveCachedFile(meme) } }
    }

    fun clearCache() {
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    private fun decodeAssetDrawable(assetPath: String): Drawable? = runCatching {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.assets, assetPath))
    }.getOrNull()

    private fun cacheFileFor(id: String, url: String): File {
        val safeId = id.replace(SAFE_ID_REGEX, "_").take(48)
        val hash = url.hashCode().toUInt().toString(16)
        return File(cacheDir, "${safeId}_${hash}.media")
    }

    private fun trimCacheLru() {
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_CACHE_BYTES) return
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= MAX_CACHE_BYTES) break
            val len = file.length()
            if (file.delete()) {
                total -= len
            }
        }
    }

    private fun fallbackAssetFor(mood: MascotMood): String = when (mood) {
        MascotMood.FRESH -> "roast_media/roast_wake.webp"
        MascotMood.JUDGING -> "roast_media/roast_judge.webp"
        MascotMood.MELTING -> "roast_media/roast_melt.webp"
    }

    companion object {
        private const val CACHE_DIR_NAME = "roast_media"
        private const val ASSET_PREFIX = "asset://"
        private val SAFE_ID_REGEX = Regex("[^a-zA-Z0-9_-]")
        const val MAX_CLIP_BYTES = 4 * 1024 * 1024
        const val MAX_CACHE_BYTES = 15L * 1024L * 1024L
    }
}
