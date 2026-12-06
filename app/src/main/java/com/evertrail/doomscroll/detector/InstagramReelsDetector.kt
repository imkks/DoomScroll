package com.evertrail.doomscroll.detector

import android.view.accessibility.AccessibilityNodeInfo
import com.evertrail.doomscroll.core.config.DetectorRules
import java.util.ArrayDeque

/**
 * Instagram Reels detector mirroring io.i (case 13) in the decompiled APK.
 * View IDs & ad keywords are dynamically read from DetectorRules so updates don't need an APK release.
 */
class InstagramReelsDetector(
    private val stabilizer: InstagramTwoFieldStabilizer = InstagramTwoFieldStabilizer(),
    private val rulesProvider: () -> DetectorRules = { DetectorRules.DEFAULT }
) : PlatformDetector {

    override fun detect(
        root: AccessibilityNodeInfo?,
        packageName: String,
        screenWidthPx: Int
    ): DetectionData {
        if (root == null) return DetectionData.NOT_DETECTED
        val rules = rulesProvider()
        val ig = rules.instagram

        val pagerVisible = ig.clipsPagerIds.any { viewId ->
            root.findAccessibilityNodeInfosByViewId(viewId).orEmpty().any { it.isVisibleToUser }
        }
        if (!pagerVisible) return DetectionData.NOT_DETECTED

        val panelOpen = ig.panelOpenIds.any { viewId ->
            !root.findAccessibilityNodeInfosByViewId(viewId).isNullOrEmpty()
        }
        if (panelOpen) {
            return DetectionData.PANEL_OPEN
        }

        val mediaNode = ig.videoContainerIds.firstNotNullOfOrNull { viewId ->
            root.findAccessibilityNodeInfosByViewId(viewId)
                .orEmpty()
                .firstOrNull { it.isVisibleToUser }
        } ?: return DetectionData(isDetected = true)

        val videoDesc = mediaNode.contentDescription?.toString()
            ?: return DetectionData(isDetected = true)

        val isAd = videoDesc.startsWith("Sponsored Reel by ") || scanForAdLabel(root, rules)
        val descHash = videoDesc.hashCode().toString()

        val caption = extractCaption(root, ig.captionComponentIds)
            ?: return DetectionData(isDetected = true, isAd = isAd)
        val stable = stabilizer.update(descHash, caption)
            ?: return DetectionData(isDetected = true, isAd = isAd)

        val prefix = if (isAd) "ig_ad" else "ig"
        val videoId = "${prefix}_${stable.descHash}_${stable.caption.take(20)}"
        val author = extractAuthor(videoDesc)

        return DetectionData(
            isDetected = true,
            videoIdentifier = videoId,
            isPanelOpen = false,
            isAd = isAd,
            author = author,
            caption = caption
        )
    }

    fun reset() = stabilizer.reset()

    private fun extractCaption(
        root: AccessibilityNodeInfo,
        captionIds: List<String>
    ): String? {
        val captionRoot = captionIds.firstNotNullOfOrNull { viewId ->
            root.findAccessibilityNodeInfosByViewId(viewId)
                .orEmpty()
                .firstOrNull { it.isVisibleToUser }
        } ?: return null

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(captionRoot)
        var longest: String? = null

        while (queue.isNotEmpty()) {
            val node = queue.poll() ?: continue
            val desc = node.contentDescription?.toString()?.trim()
            if (desc != null && desc.length > 5 && (longest == null || desc.length > longest.length)) {
                longest = desc
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return longest
    }

    private fun scanForAdLabel(root: AccessibilityNodeInfo, rules: DetectorRules): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_AD_SCAN_NODES) {
            val node = queue.poll() ?: continue
            visited++
            if (node.isVisibleToUser) {
                if (DetectionKeywords.containsAdLabel(node.text?.toString(), rules.keywords) ||
                    DetectionKeywords.containsAdLabel(node.contentDescription?.toString(), rules.keywords)
                ) {
                    return true
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun extractAuthor(videoDesc: String): String? {
        if (videoDesc.startsWith("Sponsored Reel by ") || !videoDesc.startsWith("Reel by ")) {
            return null
        }
        val raw = videoDesc.removePrefix("Reel by ").substringBefore(". ").trim().trimEnd('.')
        return raw.takeIf { it.isNotEmpty() && !it.contains(' ') }
    }

    companion object {
        private const val MAX_AD_SCAN_NODES = 800
    }
}
