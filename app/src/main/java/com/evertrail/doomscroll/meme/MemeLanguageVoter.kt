package com.evertrail.doomscroll.meme

import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class MemeLanguageState(
    val activeLanguage: MemeLanguage,
    val isLocked: Boolean,
    val isManualOverride: Boolean,
    val votes: Map<MemeLanguage, Int>
)

/**
 * Tracks reel caption language votes and auto-locks once a dominant language emerges,
 * mirroring sj.m0 (br_meme_lang_votes_v1 / br_meme_lang_lock_v1) in the decompiled APK.
 */
@Singleton
class MemeLanguageVoter @Inject constructor(
    private val appPreferences: AppPreferences
) {
    private val lock = Any()

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<MemeLanguageState> = _state.asStateFlow()

    fun activeLanguage(): MemeLanguage = _state.value.activeLanguage

    fun recordCaption(caption: String?): MemeLanguage? {
        if (caption.isNullOrBlank()) return null
        val detected = MemeLanguageDetector.detect(caption) ?: return null

        synchronized(lock) {
            if (appPreferences.memeLanguageIsManual) return detected
            if (appPreferences.memeLanguageLock != null) return detected

            val votes = readVotes().toMutableMap()
            votes[detected] = (votes[detected] ?: 0) + 1
            writeVotes(votes)

            val totalVotes = votes.values.sum()
            val top = votes.maxByOrNull { it.value }
            if (top != null &&
                top.value >= AUTO_LOCK_MIN_VOTES &&
                totalVotes > 0 &&
                (top.value.toFloat() / totalVotes) >= AUTO_LOCK_MIN_SHARE
            ) {
                appPreferences.memeLanguageLock = top.key.code
            }
            _state.value = loadState()
        }
        return detected
    }

    fun selectLanguageManually(language: MemeLanguage) {
        synchronized(lock) {
            appPreferences.memeLanguageLock = language.code
            appPreferences.memeLanguageIsManual = true
            _state.value = loadState()
        }
    }

    fun clearLockAndVotes() {
        synchronized(lock) {
            appPreferences.memeLanguageLock = null
            appPreferences.memeLanguageIsManual = false
            appPreferences.memeLanguageVotesJson = "{}"
            _state.value = loadState()
        }
    }

    private fun loadState(): MemeLanguageState {
        val locked = MemeLanguage.fromCode(appPreferences.memeLanguageLock)
        val isManual = appPreferences.memeLanguageIsManual
        val votes = readVotes()
        val active = locked
            ?: votes.maxByOrNull { it.value }?.key
            ?: MemeLanguage.defaultForLocale()

        return MemeLanguageState(
            activeLanguage = active,
            isLocked = locked != null,
            isManualOverride = isManual,
            votes = votes
        )
    }

    private fun readVotes(): Map<MemeLanguage, Int> {
        val raw = appPreferences.memeLanguageVotesJson
        return runCatching {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<MemeLanguage, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val lang = MemeLanguage.fromCode(key) ?: continue
                val count = obj.optInt(key, 0)
                if (count > 0) result[lang] = count
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun writeVotes(votes: Map<MemeLanguage, Int>) {
        val obj = JSONObject()
        for ((lang, count) in votes) {
            obj.put(lang.code, count)
        }
        appPreferences.memeLanguageVotesJson = obj.toString()
    }

    companion object {
        const val AUTO_LOCK_MIN_VOTES = 5
        const val AUTO_LOCK_MIN_SHARE = 0.6f
    }
}
