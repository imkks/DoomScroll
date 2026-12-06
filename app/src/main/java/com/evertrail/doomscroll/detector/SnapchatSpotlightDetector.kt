package com.evertrail.doomscroll.detector

import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/**
 * Snapchat Spotlight detector mirroring bm.h + ReelsAccessibilityService.smali.
 */
class SnapchatSpotlightDetector(
    private val parserFactory: (Int) -> AccessibilityTreeParser = { AccessibilityTreeParser(it) }
) : PlatformDetector {

    override fun detect(
        root: AccessibilityNodeInfo?,
        packageName: String,
        screenWidthPx: Int
    ): DetectionData {
        if (root == null) return DetectionData.NOT_DETECTED

        val spotlightVisible = root.findAccessibilityNodeInfosByViewId(VIEW_SPOTLIGHT_CONTAINER)
            .orEmpty()
            .any { it.isVisibleToUser }

        val parser = parserFactory(screenWidthPx)
        val tree = parser.parse(root)
        val hasActionRail = parser.hasVerticalActionRail(tree)

        if (!spotlightVisible && !hasActionRail) return DetectionData.NOT_DETECTED

        var isAd = false
        val meaningfulLabels = ArrayList<String>()

        for (node in tree.allNodes) {
            if (!node.isVisibleToUser) continue
            val label = node.primaryLabel
            if (label.isEmpty()) continue
            val lower = label.lowercase(Locale.ROOT)
            if (DetectionKeywords.containsAdLabel(label) || DetectionKeywords.isAdCta(label)) {
                isAd = true
                continue
            }
            if (lower in SNAPCHAT_CHROME_LABELS) continue
            if (label.length >= 3) {
                meaningfulLabels.add(label)
            }
        }

        val signature = meaningfulLabels
            .distinct()
            .take(2)
            .joinToString("_")
            .take(40)

        val videoId = signature.takeIf { it.isNotEmpty() }?.let {
            val prefix = if (isAd) "sc_ad" else "sc"
            "${prefix}_$it"
        }

        return DetectionData(
            isDetected = true,
            videoIdentifier = videoId,
            isPanelOpen = false,
            isAd = isAd,
            caption = meaningfulLabels.firstOrNull()
        )
    }

    companion object {
        private const val VIEW_SPOTLIGHT_CONTAINER = "com.snapchat.android:id/spotlight_container"

        private val SNAPCHAT_CHROME_LABELS = setOf(
            "spotlight", "camera", "chat", "map", "stories", "search",
            "add friends", "story sent", "more", "play", "share", "comment",
            "like", "subscribe", "follow", "for you", "explore", "send", "reply"
        )
    }
}
