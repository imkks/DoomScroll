package com.evertrail.doomscroll.detector

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque
import java.util.Locale

/**
 * YouTube Shorts detector mirroring bm.i + ReelsAccessibilityService view-id checks.
 */
class YouTubeShortsDetector : PlatformDetector {

    private data class TextCandidate(
        val text: String,
        val isSeekBar: Boolean,
        val widthPx: Int
    )

    override fun detect(
        root: AccessibilityNodeInfo?,
        packageName: String,
        screenWidthPx: Int
    ): DetectionData {
        if (root == null) return DetectionData.NOT_DETECTED

        val engagementPanelOpen =
            !root.findAccessibilityNodeInfosByViewId(VIEW_ENGAGEMENT_PANEL).isNullOrEmpty() ||
                !root.findAccessibilityNodeInfosByViewId(VIEW_BOTTOM_SHEET).isNullOrEmpty()
        if (engagementPanelOpen) return DetectionData.PANEL_OPEN

        val reelRoot = root.findAccessibilityNodeInfosByViewId(VIEW_PLAYER_PAGE_CONTENT)
            .orEmpty()
            .firstOrNull { it.isVisibleToUser }
            ?: root.findAccessibilityNodeInfosByViewId(VIEW_REEL_RECYCLER)
                .orEmpty()
                .firstOrNull { it.isVisibleToUser }
            ?: return DetectionData.NOT_DETECTED

        val candidates = ArrayList<TextCandidate>(64)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(reelRoot)
        val rect = Rect()
        var isAd = false

        while (queue.isNotEmpty()) {
            val node = queue.poll() ?: continue
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val value = text.ifEmpty { desc }

            if (value.isNotEmpty()) {
                if (DetectionKeywords.isAdCta(value) || DetectionKeywords.containsAdLabel(value)) {
                    isAd = true
                }
                node.getBoundsInScreen(rect)
                val className = node.className?.toString().orEmpty()
                val isSeekBar = node.rangeInfo != null || className.contains("SeekBar")
                candidates.add(TextCandidate(value, isSeekBar, rect.width()))
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }

        val filtered = candidates.filterNot { it.isSeekBar }
        val handle = filtered
            .firstNotNullOfOrNull { HANDLE_REGEX.find(it.text)?.groupValues?.getOrNull(1) }
            ?.trimEnd('.')
            .orEmpty()

        val caption = filtered.firstOrNull { candidate ->
            candidate.text.length > 20 &&
                !isChromeText(candidate.text) &&
                (screenWidthPx <= 0 || candidate.widthPx * 3 > screenWidthPx)
        }?.text.orEmpty()

        val signature = when {
            handle.isNotEmpty() && caption.isNotEmpty() -> "ch_${handle}_${caption.take(30)}"
            handle.isNotEmpty() -> "ch_$handle"
            else -> caption
        }

        val prefix = if (isAd) "yt_ad" else "yt"
        val videoId = signature.takeIf { it.isNotEmpty() }?.let { "${prefix}_${it.take(40)}" }

        return DetectionData(
            isDetected = true,
            videoIdentifier = videoId,
            isPanelOpen = false,
            isAd = isAd,
            author = handle.ifEmpty { null },
            caption = caption.ifEmpty { null }
        )
    }

    private fun isChromeText(raw: String): Boolean {
        val lower = raw.lowercase(Locale.ROOT)
        if (lower in EXACT_CHROME_STRINGS) return true
        if (CHROME_CONTAINS.any { lower.contains(it) }) return true
        if (CHROME_PREFIXES.any { lower.startsWith(it) }) return true
        return false
    }

    companion object {
        private val HANDLE_REGEX = Regex("@([A-Za-z0-9_.\\-]{3,30})")
        private const val VIEW_REEL_RECYCLER = "com.google.android.youtube:id/reel_recycler"
        private const val VIEW_PLAYER_PAGE_CONTENT =
            "com.google.android.youtube:id/reel_player_page_content"
        private const val VIEW_ENGAGEMENT_PANEL =
            "com.google.android.youtube:id/app_engagement_panel"
        private const val VIEW_BOTTOM_SHEET = "com.google.android.youtube:id/design_bottom_sheet"

        private val EXACT_CHROME_STRINGS = setOf(
            "video progress", "home", "shorts", "library", "you",
            "create", "search", "more options", "trends", "live"
        )

        private val CHROME_CONTAINS = listOf(
            " seconds of ", " second of ", " minutes of ", " minute of ",
            "content available", "new content is available"
        )

        private val CHROME_PREFIXES = listOf(
            "subscriptions", "subscribe", "unsubscribe", "like this video",
            "dislike", "share this", "view", "remix this", "see more",
            "go to", "donate", "navigate"
        )
    }
}
