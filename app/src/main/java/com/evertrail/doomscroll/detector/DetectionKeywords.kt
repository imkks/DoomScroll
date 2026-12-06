package com.evertrail.doomscroll.detector

import com.evertrail.doomscroll.core.config.DetectorRules
import com.evertrail.doomscroll.core.config.KeywordRules
import java.util.Locale

/**
 * Keyword matchers driven by live DetectorRules (bundled defaults or hot-updated remote JSON).
 */
object DetectionKeywords {
    val ACTION_KEYWORDS: Set<String>
        get() = DetectorRules.DEFAULT.keywords.actionKeywords

    val FACEBOOK_ACTION_KEYWORDS: Set<String>
        get() = DetectorRules.DEFAULT.facebook.actionKeywords

    private val AD_SPLIT_DELIMITERS = charArrayOf('\n', '·', '•', '|', ',')

    fun containsAdLabel(
        raw: String?,
        keywords: KeywordRules = DetectorRules.DEFAULT.keywords
    ): Boolean {
        if (raw.isNullOrBlank()) return false
        return raw.split(*AD_SPLIT_DELIMITERS).any { token ->
            val trimmed = token.trim().lowercase(Locale.ROOT)
            trimmed in keywords.adLabels
        }
    }

    fun isAdCta(
        raw: String?,
        keywords: KeywordRules = DetectorRules.DEFAULT.keywords
    ): Boolean {
        if (raw.isNullOrBlank()) return false
        return raw.trim().lowercase(Locale.ROOT) in keywords.adCtaLabels
    }
}
