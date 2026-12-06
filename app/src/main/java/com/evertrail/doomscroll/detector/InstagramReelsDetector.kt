package com.evertrail.doomscroll.detector

import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque

/**
 * Instagram Reels detector mirroring io.i (case 13) in the decompiled APK.
 */
class InstagramReelsDetector(
    private val stabilizer: InstagramTwoFieldStabilizer = InstagramTwoFieldStabilizer()
) : PlatformDetector {

    override fun detect(
        root: AccessibilityNodeInfo?,
        packageName: String,
        screenWidthPx: Int
    ): DetectionData {
        if (root == null) return DetectionData.NOT_DETECTED

        val pagerVisible = root
            .findAccessibilityNodeInfosByViewId(VIEW_CLIPS_PAGER)
            .orEmpty()
            .any { it.isVisibleToUser }
        if (!pagerVisible) return DetectionData.NOT_DETECTED

        val commentsOpen = !root.findAccessibilityNodeInfosByViewId(VIEW_COMMENT_INPUT).isNullOrEmpty()
        val snackbarOpen = !root.findAccessibilityNodeInfosByViewId(VIEW_SNACKBAR).isNullOrEmpty()
        if (commentsOpen || snackbarOpen) {
            return DetectionData.PANEL_OPEN
        }

        val mediaNode = root.findAccessibilityNodeInfosByViewId(VIEW_VIDEO_CONTAINER)
            .orEmpty()
            .firstOrNull { it.isVisibleToUser }
            ?: root.findAccessibilityNodeInfosByViewId(VIEW_MEDIA_COMPONENT)
                .orEmpty()
                .firstOrNull { it.isVisibleToUser }
            ?: return DetectionData(isDetected = true)

        val videoDesc = mediaNode.contentDescription?.toString()
            ?: return DetectionData(isDetected = true)

        val isAd = videoDesc.startsWith("Sponsored Reel by ") || scanForAdLabel(root)
        val descHash = videoDesc.hashCode().toString()

        val caption = extractCaption(root) ?: return DetectionData(isDetected = true, isAd = isAd)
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

    private fun extractCaption(root: AccessibilityNodeInfo): String? {
        val captionRoot = root.findAccessibilityNodeInfosByViewId(VIEW_CAPTION_COMPONENT)
            .orEmpty()
            .firstOrNull { it.isVisibleToUser }
            ?: return null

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

    private fun scanForAdLabel(root: AccessibilityNodeInfo): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_AD_SCAN_NODES) {
            val node = queue.poll() ?: continue
            visited++
            if (node.isVisibleToUser) {
                if (DetectionKeywords.containsAdLabel(node.text?.toString()) ||
                    DetectionKeywords.containsAdLabel(node.contentDescription?.toString())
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
        private const val VIEW_CLIPS_PAGER = "com.instagram.android:id/clips_viewer_view_pager"
        private const val VIEW_COMMENT_INPUT = "com.instagram.android:id/layout_comment_thread_edittext"
        private const val VIEW_SNACKBAR = "com.instagram.android:id/igds_snackbar"
        private const val VIEW_VIDEO_CONTAINER = "com.instagram.android:id/clips_video_container"
        private const val VIEW_MEDIA_COMPONENT = "com.instagram.android:id/clips_media_component"
        private const val VIEW_CAPTION_COMPONENT = "com.instagram.android:id/clips_caption_component"
    }
}
