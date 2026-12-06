package com.evertrail.doomscroll.meme

import android.content.Context
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves the active roast meme catalog mirroring lj.a in the decompiled APK:
 * 1. Valid cached remote catalog (filesDir/roast_memes_server.json) if version >= bundled
 * 2. Bundled assets/roast_memes.json
 * 3. Built-in RoastMemeCatalog.FALLBACK
 */
@Singleton
class RoastMemeCatalogStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferences: AppPreferences
) {
    private val cacheFile: File = File(context.filesDir, CACHE_FILE_NAME)

    private val _catalog = MutableStateFlow(loadInitialCatalog())
    val catalog: StateFlow<RoastMemeCatalog> = _catalog.asStateFlow()

    val current: RoastMemeCatalog
        get() = _catalog.value

    fun applyRemoteJson(rawJson: String, etag: String?): Boolean {
        val parsed = RoastMemeCatalogParser.parse(rawJson) ?: return false
        if (parsed.version < _catalog.value.version) return false

        val tmpFile = File(context.filesDir, "$CACHE_FILE_NAME.tmp")
        val saved = runCatching {
            tmpFile.writeText(rawJson)
            if (cacheFile.exists()) cacheFile.delete()
            tmpFile.renameTo(cacheFile)
        }.getOrDefault(false)

        if (!saved) {
            runCatching { tmpFile.delete() }
            return false
        }

        appPreferences.remoteRoastCatalogEtag = etag
        _catalog.value = parsed
        return true
    }

    fun resetToBundled(): RoastMemeCatalog {
        runCatching { if (cacheFile.exists()) cacheFile.delete() }
        appPreferences.remoteRoastCatalogEtag = null
        val bundled = loadBundledCatalog()
        _catalog.value = bundled
        return bundled
    }

    private fun loadInitialCatalog(): RoastMemeCatalog {
        val bundled = loadBundledCatalog()
        val cached = runCatching {
            if (cacheFile.exists()) RoastMemeCatalogParser.parse(cacheFile.readText()) else null
        }.getOrNull()

        return if (cached != null && cached.version >= bundled.version) cached else bundled
    }

    private fun loadBundledCatalog(): RoastMemeCatalog = runCatching {
        context.assets.open(BUNDLED_ASSET_NAME).bufferedReader().use { reader ->
            RoastMemeCatalogParser.parse(reader.readText())
        }
    }.getOrNull() ?: RoastMemeCatalog.FALLBACK

    companion object {
        private const val BUNDLED_ASSET_NAME = "roast_memes.json"
        private const val CACHE_FILE_NAME = "roast_memes_server.json"
    }
}
