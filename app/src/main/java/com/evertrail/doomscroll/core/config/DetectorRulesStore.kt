package com.evertrail.doomscroll.core.config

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
 * Resolves live DetectorRules with fallback order:
 * 1. Valid cached remote JSON (if version >= bundled)
 * 2. Bundled assets/detector_rules.json
 * 3. Built-in DetectorRules.DEFAULT
 */
@Singleton
class DetectorRulesStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferences: AppPreferences
) {
    private val cacheFile: File = File(context.filesDir, CACHE_FILE_NAME)

    private val _rules = MutableStateFlow(loadInitialRules())
    val rules: StateFlow<DetectorRules> = _rules.asStateFlow()

    val current: DetectorRules
        get() = _rules.value

    fun applyRemoteJson(
        rawJson: String,
        etag: String?,
        fetchedAtMs: Long = System.currentTimeMillis()
    ): Boolean {
        val parsed = DetectorRulesParser.parse(rawJson) ?: return false
        if (parsed.version < _rules.value.version) return false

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

        appPreferences.remoteRulesEtag = etag
        appPreferences.remoteRulesLastSyncMs = fetchedAtMs
        _rules.value = parsed
        return true
    }

    fun markCheckedNoChange(nowMs: Long = System.currentTimeMillis()) {
        appPreferences.remoteRulesLastSyncMs = nowMs
    }

    fun resetToBundled(): DetectorRules {
        runCatching { if (cacheFile.exists()) cacheFile.delete() }
        appPreferences.remoteRulesEtag = null
        appPreferences.remoteRulesLastSyncMs = 0L
        val bundled = loadBundledRules()
        _rules.value = bundled
        return bundled
    }

    private fun loadInitialRules(): DetectorRules {
        val bundled = loadBundledRules()
        val cached = runCatching {
            if (cacheFile.exists()) DetectorRulesParser.parse(cacheFile.readText()) else null
        }.getOrNull()

        return if (cached != null && cached.version >= bundled.version) cached else bundled
    }

    private fun loadBundledRules(): DetectorRules = runCatching {
        context.assets.open(BUNDLED_ASSET_NAME).bufferedReader().use { reader ->
            DetectorRulesParser.parse(reader.readText())
        }
    }.getOrNull() ?: DetectorRules.DEFAULT

    companion object {
        private const val BUNDLED_ASSET_NAME = "detector_rules.json"
        private const val CACHE_FILE_NAME = "remote_detector_rules.json"
    }
}
