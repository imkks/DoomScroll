package com.evertrail.doomscroll.detector

import android.view.accessibility.AccessibilityNodeInfo
import com.evertrail.doomscroll.core.config.DetectorRules

/**
 * TikTok detector mirroring sa.e + ReelsAccessibilityService.smali view IDs.
 */
class TikTokDetector(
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
        val tt = rules.tiktok

        val hasRootView = root.findAccessibilityNodeInfosByViewId("$packageName${tt.rootViewSuffix}")
            .orEmpty()
            .any { it.isVisibleToUser }

        val rawAuthor = visibleText(root, "$packageName${tt.titleSuffix}")
            ?: visibleContentDescription(root, "$packageName${tt.titleSuffix}")
        val rawCaption = visibleText(root, "$packageName${tt.descSuffix}")
            ?: visibleContentDescription(root, "$packageName${tt.descSuffix}")

        if (!hasRootView && rawAuthor == null && rawCaption == null) {
            val parser = parserFactory(screenWidthPx)
            val tree = parser.parse(root)
            if (!parser.hasVerticalActionRail(tree, keywords = rules.keywords.actionKeywords)) {
                return DetectionData.NOT_DETECTED
            }
        }

        val isAd = DetectionKeywords.containsAdLabel(rawCaption, rules.keywords) ||
            DetectionKeywords.containsAdLabel(rawAuthor, rules.keywords)
        val author = rawAuthor?.let(DetectorTextSanitizer::normalizeCaption)
            ?.takeIf { it.isNotEmpty() && !DetectorTextSanitizer.isVolatileMetricOrTimer(it) }
        val caption = rawCaption?.let(DetectorTextSanitizer::normalizeCaption)
            ?.takeIf { it.isNotEmpty() && !DetectorTextSanitizer.isVolatileMetricOrTimer(it) }
        val rawSig = listOfNotNull(author, caption?.take(30)).joinToString("_").trim()
        val videoId = rawSig.takeIf { it.isNotEmpty() }?.let { "tt_${it.take(40)}" }

        return DetectionData(
            isDetected = true,
            videoIdentifier = videoId,
            isPanelOpen = false,
            isAd = isAd,
            author = author,
            caption = caption
        )
    }

    private fun visibleText(root: AccessibilityNodeInfo, viewId: String): String? =
        root.findAccessibilityNodeInfosByViewId(viewId)
            .orEmpty()
            .firstOrNull { it.isVisibleToUser }
            ?.text
            ?.toString()
            ?.let(::normalizeWhitespace)
            ?.takeIf { it.isNotEmpty() }

    private fun visibleContentDescription(root: AccessibilityNodeInfo, viewId: String): String? =
        root.findAccessibilityNodeInfosByViewId(viewId)
            .orEmpty()
            .firstOrNull { it.isVisibleToUser }
            ?.contentDescription
            ?.toString()
            ?.let(::normalizeWhitespace)
            ?.takeIf { it.isNotEmpty() }

    private fun normalizeWhitespace(value: String): String =
        value.replace(WHITESPACE_REGEX, " ").trim()

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
