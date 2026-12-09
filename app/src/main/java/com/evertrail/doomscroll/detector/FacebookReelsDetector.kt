package com.evertrail.doomscroll.detector

import android.view.accessibility.AccessibilityNodeInfo
import com.evertrail.doomscroll.core.config.DetectorRules
import java.util.Locale

/**
 * Facebook Reels detector mirroring bm.b (spatial action-rail detection + ad CTA filter).
 */
class FacebookReelsDetector(
    private val parserFactory: (Int) -> AccessibilityTreeParser = { AccessibilityTreeParser(it) },
    private val rulesProvider: () -> DetectorRules = { DetectorRules.DEFAULT }
) : PlatformDetector {

    override fun detect(
        root: AccessibilityNodeInfo?,
        packageName: String,
        screenWidthPx: Int
    ): DetectionData {
        if (root == null) return DetectionData.NOT_DETECTED
        val rules = rulesProvider()

        val parser = parserFactory(screenWidthPx)
        val tree = parser.parse(root)
        val hasActionRail = parser.hasVerticalActionRail(
            tree = tree,
            keywords = rules.facebook.actionKeywords,
            minDistinctMatches = 2
        )
        if (!hasActionRail) return DetectionData.NOT_DETECTED

        var isAd = false
        val candidates = ArrayList<String>()

        for (node in tree.allNodes) {
            if (!node.isVisibleToUser) continue
            if (DetectorTextSanitizer.isControlClass(node.className)) continue
            val label = DetectorTextSanitizer.normalizeCaption(node.primaryLabel)
            if (label.isEmpty()) continue
            if (DetectionKeywords.containsAdLabel(label, rules.keywords) ||
                DetectionKeywords.isAdCta(label, rules.keywords)
            ) {
                isAd = true
                continue
            }
            val lower = label.lowercase(Locale.ROOT)
            if (lower in rules.keywords.actionKeywords ||
                lower in rules.facebook.actionKeywords ||
                lower in FB_CHROME_EXACT ||
                DetectorTextSanitizer.isVolatileMetricOrTimer(label)
            ) {
                continue
            }
            val cleaned = label.replace(NON_ALPHANUM_REGEX, " ").trim()
            if (cleaned.length >= 6) {
                candidates.add(cleaned)
            }
        }

        val signature = candidates
            .distinct()
            .take(2)
            .joinToString("_")
            .take(40)

        val videoId = signature.takeIf { it.isNotEmpty() }?.let { "fb_$it" }

        return DetectionData(
            isDetected = true,
            videoIdentifier = videoId,
            isPanelOpen = false,
            isAd = isAd,
            caption = candidates.firstOrNull()
        )
    }

    companion object {
        private val NON_ALPHANUM_REGEX = Regex("[^\\p{L}\\p{N}]+")
        private val FB_CHROME_EXACT = setOf("reels", "watch", "follow", "following")
    }
}
