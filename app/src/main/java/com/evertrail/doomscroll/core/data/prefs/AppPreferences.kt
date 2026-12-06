package com.evertrail.doomscroll.core.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.evertrail.doomscroll.core.config.BlockingDefaults
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppPreferences @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var counterHiddenUntilMs: Long
        get() = prefs.getLong(KEY_COUNTER_HIDDEN_UNTIL, 0L)
        set(value) = prefs.edit().putLong(KEY_COUNTER_HIDDEN_UNTIL, value).apply()

    var dailyLimitGoal: Int
        get() = prefs.getInt(KEY_DAILY_LIMIT_GOAL, BlockingDefaults.DEFAULT_DAILY_GOAL)
        set(value) = prefs.edit().putInt(
            KEY_DAILY_LIMIT_GOAL,
            value.coerceIn(BlockingDefaults.MIN_DAILY_GOAL, BlockingDefaults.MAX_DAILY_GOAL)
        ).apply()

    var floatingBubbleEnabled: Boolean
        get() = prefs.getBoolean(KEY_FLOATING_BUBBLE_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_FLOATING_BUBBLE_ENABLED, value).apply()

    var fallbackCounterEnabled: Boolean
        get() = prefs.getBoolean(KEY_FALLBACK_COUNTER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_FALLBACK_COUNTER_ENABLED, value).apply()

    var remoteRulesUrl: String
        get() = prefs.getString(KEY_REMOTE_RULES_URL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_REMOTE_RULES_URL, value.trim()).apply()

    var remoteRulesEtag: String?
        get() = prefs.getString(KEY_REMOTE_RULES_ETAG, null)
        set(value) = prefs.edit().putString(KEY_REMOTE_RULES_ETAG, value).apply()

    var remoteRulesLastSyncMs: Long
        get() = prefs.getLong(KEY_REMOTE_RULES_LAST_SYNC_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_REMOTE_RULES_LAST_SYNC_MS, value).apply()

    var memeLanguageLock: String?
        get() = prefs.getString(KEY_MEME_LANG_LOCK, null)
        set(value) = prefs.edit().putString(KEY_MEME_LANG_LOCK, value).apply()

    var memeLanguageIsManual: Boolean
        get() = prefs.getBoolean(KEY_MEME_LANG_MANUAL, false)
        set(value) = prefs.edit().putBoolean(KEY_MEME_LANG_MANUAL, value).apply()

    var memeLanguageVotesJson: String
        get() = prefs.getString(KEY_MEME_LANG_VOTES, "{}").orEmpty()
        set(value) = prefs.edit().putString(KEY_MEME_LANG_VOTES, value).apply()

    var roastShownCount: Long
        get() = prefs.getLong(KEY_ROAST_SHOWN_COUNT, 0L)
        set(value) = prefs.edit().putLong(KEY_ROAST_SHOWN_COUNT, value).apply()

    var remoteRoastCatalogUrl: String
        get() = prefs.getString(KEY_REMOTE_ROAST_URL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_REMOTE_ROAST_URL, value.trim()).apply()

    var remoteRoastCatalogEtag: String?
        get() = prefs.getString(KEY_REMOTE_ROAST_ETAG, null)
        set(value) = prefs.edit().putString(KEY_REMOTE_ROAST_ETAG, value).apply()

    var hasCompletedOnboarding: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, value).apply()

    var lastCelebratedMilestoneDay: String
        get() = prefs.getString(KEY_LAST_CELEBRATED_MILESTONE_DAY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LAST_CELEBRATED_MILESTONE_DAY, value).apply()

    var lastCelebratedMilestone: Int
        get() = prefs.getInt(KEY_LAST_CELEBRATED_MILESTONE, 0)
        set(value) = prefs.edit().putInt(KEY_LAST_CELEBRATED_MILESTONE, value).apply()

    var lastReceiptShownDay: String
        get() = prefs.getString(KEY_REEL_RECEIPT_SHOWN_DAY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_REEL_RECEIPT_SHOWN_DAY, value).apply()

    var lastUnlockChallengeKey: String
        get() = prefs.getString(KEY_LAST_UNLOCK_CHALLENGE, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_LAST_UNLOCK_CHALLENGE, value).apply()

    var nfcTagPreferred: Boolean
        get() = prefs.getBoolean(KEY_NFC_TAG_PREFERRED, false)
        set(value) = prefs.edit().putBoolean(KEY_NFC_TAG_PREFERRED, value).apply()

    companion object {
        private const val PREFS_NAME = "doomscroll_prefs"
        private const val KEY_COUNTER_HIDDEN_UNTIL = "counter_hidden_until"
        private const val KEY_DAILY_LIMIT_GOAL = "daily_limit_goal"
        private const val KEY_FLOATING_BUBBLE_ENABLED = "floating_bubble_enabled"
        private const val KEY_FALLBACK_COUNTER_ENABLED = "fallback_counter_enabled"
        private const val KEY_REMOTE_RULES_URL = "remote_rules_url"
        private const val KEY_REMOTE_RULES_ETAG = "remote_rules_etag"
        private const val KEY_REMOTE_RULES_LAST_SYNC_MS = "remote_rules_last_sync_ms"
        private const val KEY_MEME_LANG_LOCK = "br_meme_lang_lock_v1"
        private const val KEY_MEME_LANG_MANUAL = "br_meme_lang_manual_v1"
        private const val KEY_MEME_LANG_VOTES = "br_meme_lang_votes_v1"
        private const val KEY_ROAST_SHOWN_COUNT = "br_gif_milestone_shown_count_v1"
        private const val KEY_REMOTE_ROAST_URL = "remote_roast_catalog_url"
        private const val KEY_REMOTE_ROAST_ETAG = "remote_roast_catalog_etag"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed_v1"
        private const val KEY_LAST_CELEBRATED_MILESTONE_DAY = "last_celebrated_milestone_day_v1"
        private const val KEY_LAST_CELEBRATED_MILESTONE = "last_celebrated_milestone_v1"
        private const val KEY_REEL_RECEIPT_SHOWN_DAY = "reel_receipt_shown_day_v1"
        private const val KEY_LAST_UNLOCK_CHALLENGE = "last_unlock_challenge_key_v1"
        private const val KEY_NFC_TAG_PREFERRED = "nfc_tag_preferred_v1"
    }
}
