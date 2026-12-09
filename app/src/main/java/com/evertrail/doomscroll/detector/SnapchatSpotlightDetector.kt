package com.evertrail.doomscroll.detector

import android.view.accessibility.AccessibilityNodeInfo
import com.evertrail.doomscroll.core.config.DetectorRules
import java.util.Locale

/**
 * Snapchat Spotlight detector mirroring bm.h + ReelsAccessibilityService.smali.
 */
class SnapchatSpotlightDetector(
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
        val sc = rules.snapchat

        val spotlightVisible = sc.spotlightContainerIds.any { viewId ->
            root.findAccessibilityNodeInfosByViewId(viewId).orEmpty().any { it.isVisibleToUser }
        }

        val parser = parserFactory(screenWidthPx)
        val tree = parser.parse(root)
        val hasActionRail = parser.hasVerticalActionRail(tree, keywords = rules.keywords.actionKeywords)

        if (!spotlightVisible && !hasActionRail) return DetectionData.NOT_DETECTED

        var isAd = false
        val meaningfulLabels = ArrayList<String>()

        for (node in tree.allNodes) {
            if (!node.isVisibleToUser) continue
            if (DetectorTextSanitizer.isControlClass(node.className)) continue
            val label = DetectorTextSanitizer.normalizeCaption(node.primaryLabel)
            if (label.isEmpty()) continue
            val lower = label.lowercase(Locale.ROOT)
            if (DetectionKeywords.containsAdLabel(label, rules.keywords) ||
                DetectionKeywords.isAdCta(label, rules.keywords)
            ) {
                isAd = true
                continue
            }
            if (lower in sc.chromeLabels ||
                lower in rules.keywords.actionKeywords ||
                DetectorTextSanitizer.isVolatileMetricOrTimer(label)
            ) {
                continue
            }
            if (label.length >= 3) {
                meaningfulLabels.add(label)
            }
        }

        val signature = meaningfulLabels
            .distinct()
            .take(2)
            .joinToString("_")
            .take(40)

        val videoId = signature.takeIf { it.isNotEmpty() }?.let { "sc_$it" }

        return DetectionData(
            isDetected = true,
            videoIdentifier = videoId,
            isPanelOpen = false,
            isAd = isAd,
            caption = meaningfulLabels.firstOrNull()
        )
    }
}
