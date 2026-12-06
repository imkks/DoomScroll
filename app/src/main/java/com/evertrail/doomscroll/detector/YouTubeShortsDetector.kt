package com.evertrail.doomscroll.detector

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.evertrail.doomscroll.core.config.DetectorRules
import com.evertrail.doomscroll.core.config.YouTubeRules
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

        while (queue.isNotEmpty()) {
            val node = queue.poll() ?: continue
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val value = text.ifEmpty { desc }

            if (value.isNotEmpty()) {
                if (DetectionKeywords.isAdCta(value, rules.keywords) ||
                    DetectionKeywords.containsAdLabel(value, rules.keywords)
                ) {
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
                !isChromeText(candidate.text, yt) &&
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

    private fun isChromeText(raw: String, yt: YouTubeRules): Boolean {
        val lower = raw.lowercase(Locale.ROOT)
        if (lower in yt.chromeExact) return true
        if (yt.chromeContains.any { lower.contains(it) }) return true
        if (yt.chromePrefixes.any { lower.startsWith(it) }) return true
        return false
    }

    companion object {
        private val HANDLE_REGEX = Regex("@([A-Za-z0-9_.\\-]{3,30})")
    }
}
