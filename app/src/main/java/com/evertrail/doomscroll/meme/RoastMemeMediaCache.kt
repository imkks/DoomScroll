package com.evertrail.doomscroll.meme

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import com.evertrail.doomscroll.ui.components.MascotMood
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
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
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 DoomScroll/1.0"
            )
            setRequestProperty("Accept", "image/webp,image/gif,image/*;q=0.9,*/*;q=0.8")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "Media download HTTP $code for $url")
                return null
            }
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                val out = ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > maxBytes) {
                        Log.w(TAG, "Media clip exceeded $maxBytes bytes: $url")
                        return null
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Media download failed for $url: ${t.message}")
            null
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TAG = "RoastMediaHttp"
        private const val TIMEOUT_MS = 12_000
    }
}

/**
 * Disk-cached animated GIF / WebP loader using Android's native ImageDecoder (API 29+).
 * Forces ALLOCATOR_SOFTWARE so animated WebP/GIF drawables render reliably inside BOTH
 * Compose Activities and WindowManager floating overlays (TYPE_ACCESSIBILITY_OVERLAY /
 * TYPE_APPLICATION_OVERLAY) without blank hardware-bitmap frames.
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

        val bytes = runCatching { transport.download(url, MAX_CLIP_BYTES) }
            .onFailure { Log.w(TAG, "Download error for ${meme.id}: ${it.message}") }
            .getOrNull()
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

    /**
     * Attempts to load & decode ONLY the target meme's remote/asset WebP without falling back.
     * Used by the 4000ms preload gate so callers know whether the real meme loaded before committing.
     */
    suspend fun loadMemeDrawableStrict(meme: RoastMeme?): Drawable? = withContext(Dispatchers.IO) {
        val url = meme?.url?.trim().orEmpty()
        if (meme != null && url.startsWith("https://", ignoreCase = true)) {
            val file = resolveCachedFile(meme)
            if (file != null) {
                val decoded = decodeFileDrawable(file)
                if (decoded != null) return@withContext decoded
                runCatching { file.delete() }
            }
        }
        if (url.startsWith(ASSET_PREFIX, ignoreCase = true)) {
            val assetPath = url.removePrefix(ASSET_PREFIX)
            val decoded = decodeAssetDrawable(assetPath)
            if (decoded != null) return@withContext decoded
        }
        null
    }

    suspend fun loadFallbackDrawable(fallbackMood: MascotMood = MascotMood.JUDGING): Drawable? =
        withContext(Dispatchers.IO) {
            decodeAssetDrawable(fallbackAssetFor(fallbackMood))
        }

    suspend fun loadDrawable(
        meme: RoastMeme?,
        fallbackMood: MascotMood = MascotMood.JUDGING
    ): Drawable? = loadMemeDrawableStrict(meme) ?: loadFallbackDrawable(fallbackMood)

    suspend fun prewarm(memes: List<RoastMeme>, maxCount: Int = 4) = withContext(Dispatchers.IO) {
        memes.asSequence()
            .filter { it.url?.startsWith("https://", ignoreCase = true) == true }
            .take(maxCount)
            .forEach { meme -> runCatching { resolveCachedFile(meme) } }
    }

    fun clearCache() {
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    private fun decodeFileDrawable(file: File): Drawable? = runCatching {
        val source = ImageDecoder.createSource(file)
        ImageDecoder.decodeDrawable(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }.also { configureIfAnimated(it) }
    }.onFailure { err ->
        Log.w(TAG, "Failed to decode cached roast media ${file.name}: ${err.message}")
    }.getOrNull()

    private fun decodeAssetDrawable(assetPath: String): Drawable? = runCatching {
        val source = ImageDecoder.createSource(context.assets, assetPath)
        ImageDecoder.decodeDrawable(source) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }.also { configureIfAnimated(it) }
    }.onFailure { err ->
        Log.w(TAG, "Failed to decode asset roast media $assetPath: ${err.message}")
    }.getOrNull()

    private fun configureIfAnimated(drawable: Drawable) {
        if (drawable is AnimatedImageDrawable) {
            drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        }
    }

    private fun cacheFileFor(id: String, url: String): File {
        val safeId = id.replace(SAFE_ID_REGEX, "_").take(48)
        val hash = url.hashCode().toUInt().toString(16)
        val lower = url.substringBefore('?').lowercase(Locale.ROOT)
        val ext = when {
            lower.endsWith(".webp") -> "webp"
            lower.endsWith(".gif") -> "gif"
            else -> "webp"
        }
        return File(cacheDir, "${safeId}_${hash}.$ext")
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
        private const val TAG = "RoastMemeMediaCache"
        private const val CACHE_DIR_NAME = "roast_media"
        private const val ASSET_PREFIX = "asset://"
        private val SAFE_ID_REGEX = Regex("[^a-zA-Z0-9_-]")
        const val MAX_CLIP_BYTES = 4 * 1024 * 1024
        const val MAX_CACHE_BYTES = 25L * 1024L * 1024L
    }
}
