package com.evertrail.doomscroll.detector

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.evertrail.doomscroll.core.config.DetectorRules
import java.util.ArrayDeque
import java.util.Locale

/**
 * YouTube Shorts detector mirroring bm.i + ReelsAccessibilityService view-id checks.
 */
class YouTubeShortsDetector(
    private val rulesProvider: () -> DetectorRules = { DetectorRules.DEFAULT }
) : PlatformDetector {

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
        val rules = rulesProvider()
        val yt = rules.youtube

        val panelOpen = yt.panelOpenIds.any { viewId ->
            !root.findAccessibilityNodeInfosByViewId(viewId).isNullOrEmpty()
        }
        if (panelOpen) return DetectionData.PANEL_OPEN

        val reelRoot = yt.reelContainerIds.firstNotNullOfOrNull { viewId ->
            root.findAccessibilityNodeInfosByViewId(viewId)
                .orEmpty()
                .firstOrNull { it.isVisibleToUser }
        } ?: return DetectionData.NOT_DETECTED

        val candidates = ArrayList<TextCandidate>(64)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(reelRoot)
        val rect = Rect()
        var isAd = false
        var visited = 0

        while (queue.isNotEmpty() && visited < MAX_SCAN_NODES) {
            val node = queue.poll() ?: continue
            visited++
            if (!node.isVisibleToUser) continue

            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val rawValue = text.ifEmpty { desc }
            val value = DetectorTextSanitizer.normalizeCaption(rawValue)

            if (value.isNotEmpty()) {
                if (DetectionKeywords.isAdCta(value, rules.keywords) ||
                    DetectionKeywords.containsAdLabel(value, rules.keywords)
                ) {
                    isAd = true
                }
                node.getBoundsInScreen(rect)
                val viewId = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
                val isPlayerOverlay = node.rangeInfo != null ||
                    DetectorTextSanitizer.isControlClass(node.className) ||
                    viewId.contains("subtitle") ||
                    viewId.contains("seekbar") ||
                    viewId.contains("scrubber") ||
                    viewId.contains("progress") ||
                    DetectorTextSanitizer.isVolatileMetricOrTimer(value)
                candidates.add(TextCandidate(value, isPlayerOverlay, rect.width()))
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }

        val filtered = candidates.filterNot { it.isSeekBar }
        val handle = filtered
            .sortedBy { candidate -> if (candidate.text.startsWith("@") && candidate.text.length <= 45) 0 else 1 }
            .firstNotNullOfOrNull { candidate ->
                if (candidate.text.length > 20 && !candidate.text.startsWith("@") && !isChromeText(candidate.text, rules)) {
                    null
                } else {
                    HANDLE_REGEX.find(candidate.text)?.groupValues?.getOrNull(1)
                }
            }
            ?.trimEnd('.')
            ?: filtered.firstNotNullOfOrNull { HANDLE_REGEX.find(it.text)?.groupValues?.getOrNull(1) }
                ?.trimEnd('.')
                .orEmpty()

        val caption = filtered.firstOrNull { candidate ->
            candidate.text.length > 20 &&
                !isChromeText(candidate.text, rules) &&
                (screenWidthPx <= 0 || candidate.widthPx * 3 > screenWidthPx)
        }?.text.orEmpty()

        val signature = when {
            handle.isNotEmpty() && caption.isNotEmpty() -> "ch_${handle}_${caption.take(30)}"
            handle.isNotEmpty() -> "ch_$handle"
            else -> caption
        }

        val videoId = signature.takeIf { it.isNotEmpty() }?.let { "yt_${it.take(40)}" }

        return DetectionData(
            isDetected = true,
            videoIdentifier = videoId,
            isPanelOpen = false,
            isAd = isAd,
            author = handle.ifEmpty { null },
            caption = caption.ifEmpty { null }
        )
    }

    private fun isChromeText(raw: String, rules: DetectorRules): Boolean {
        val yt = rules.youtube
        val lower = raw.lowercase(Locale.ROOT)
        if (lower in yt.chromeExact || lower in rules.keywords.actionKeywords) return true
        if (DetectionKeywords.containsAdLabel(raw, rules.keywords) || DetectionKeywords.isAdCta(raw, rules.keywords)) {
            return true
        }
        if (yt.chromeContains.any { lower.contains(it) }) return true
        if (yt.chromePrefixes.any { lower.startsWith(it) }) return true
        return false
    }

    companion object {
        private const val MAX_SCAN_NODES = 600
        private val HANDLE_REGEX = Regex("@([A-Za-z0-9_.\\-]{3,30})")
    }
}
