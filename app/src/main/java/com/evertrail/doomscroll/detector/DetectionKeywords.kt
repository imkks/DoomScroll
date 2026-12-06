package com.evertrail.doomscroll.detector

import java.util.Locale

/**
 * Shared keyword sets verified from dm.c, bm.b, bm.h, and bm.i in the decompiled APK.
 */
object DetectionKeywords {
    val ACTION_KEYWORDS: Set<String> = setOf(
        "like", "dislike", "comment", "share", "remix", "try remix",
        "like button", "view comments", "send", "subscribe", "not interested",
        "reactions", "save", "more", "comments", "shares", "whatsapp",
        "navigate to your reels"
    )

    val FACEBOOK_ACTION_KEYWORDS: Set<String> = setOf(
        "reactions", "comment", "share", "comments", "shares", "likes"
    )

    val AD_LABELS: Set<String> = setOf(
        "sponsored", "ad", "paid partnership"
    )

    val AD_CTA_LABELS: Set<String> = setOf(
        "shop now", "learn more", "sign up", "install", "install now",
        "book now", "order now", "get offer", "download", "download now",
        "send message", "send whatsapp message", "contact us", "get quote",
        "apply now", "see menu", "use app", "play game", "play now",
        "get directions", "watch more", "watch now", "visit site",
        "get app", "buy now"
    )

    private val AD_SPLIT_DELIMITERS = charArrayOf('\n', '·', '•', '|', ',')

    fun containsAdLabel(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return raw.split(*AD_SPLIT_DELIMITERS).any { token ->
            val trimmed = token.trim().lowercase(Locale.ROOT)
            trimmed in AD_LABELS
        }
    }

    fun isAdCta(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return raw.trim().lowercase(Locale.ROOT) in AD_CTA_LABELS
    }
}
