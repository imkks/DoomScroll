package com.evertrail.doomscroll.detector

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.evertrail.doomscroll.core.config.DetectorRules
import java.util.ArrayDeque
import java.util.Locale

data class WebReelMatch(
    val logicalAppId: String,
    val prefix: String,
    val normalizedPath: String
)

/**
 * Detects short-form video scrolling inside mobile web browsers (Chrome, Brave, Edge,
 * Samsung Internet, Firefox, Opera, Vivaldi, DuckDuckGo, Kiwi) by reading the browser
 * address bar URL and visible WebView captions.
 *
 * Strictly matches short-form video URLs (Instagram Reels, YouTube Shorts, TikTok,
 * Facebook Reels, Snapchat Spotlight) so regular web browsing and standard YouTube
 * long-form videos are never falsely counted or blocked.
 */
class BrowserReelsDetector(
    private val rulesProvider: () -> DetectorRules = { DetectorRules.DEFAULT }
) : PlatformDetector {

    override fun detect(
        root: AccessibilityNodeInfo?,
        packageName: String,
        screenWidthPx: Int
    ): DetectionData {
        if (root == null) return DetectionData.NOT_DETECTED
        val rules = rulesProvider()
        val rawUrl = extractBrowserUrl(root, rules.browser.urlBarIds) ?: return DetectionData.NOT_DETECTED

        val match = matchShortFormUrl(rawUrl, rules.browser.extraShortFormPatterns)
            ?: return DetectionData.NOT_DETECTED

        val caption = extractWebCaption(root, rawUrl)
        val captionFingerprint = caption?.lowercase(Locale.ROOT)?.take(28)?.hashCode()?.toUInt()?.toString(16)
            ?: "page"
        val pathSlug = match.normalizedPath.take(40)
        val videoId = "${match.prefix}_${pathSlug}_$captionFingerprint"

        return DetectionData(
            isDetected = true,
            videoIdentifier = videoId,
            isPanelOpen = false,
            isAd = false,
            author = null,
            caption = caption,
            logicalAppId = match.logicalAppId
        )
    }

    private fun extractBrowserUrl(root: AccessibilityNodeInfo, urlBarIds: List<String>): String? {
        for (viewId in urlBarIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(viewId).orEmpty()
            val text = nodes.firstNotNullOfOrNull { node ->
                node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: node.contentDescription?.toString()?.trim()?.takeIf { it.contains('.') }
            }
            if (text != null) return text
        }

        // Fallback: scan top-bar address nodes (y < 280px) that contain a known short-form domain
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val bounds = Rect()
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_URL_SCAN_NODES) {
            val node = queue.poll() ?: continue
            visited++
            node.getBoundsInScreen(bounds)
            if (bounds.top in 0..320) {
                val candidate = node.text?.toString()?.trim()
                if (!candidate.isNullOrEmpty() && looksLikeShortFormDomain(candidate)) {
                    return candidate
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun extractWebCaption(root: AccessibilityNodeInfo, rawUrl: String): String? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val bounds = Rect()
        var visited = 0
        var best: String? = null

        while (queue.isNotEmpty() && visited < MAX_CAPTION_SCAN_NODES) {
            val node = queue.poll() ?: continue
            visited++
            if (node.isVisibleToUser) {
                node.getBoundsInScreen(bounds)
                // Ignore browser toolbar area at top of screen
                if (bounds.top > 240) {
                    val text = (node.text?.toString() ?: node.contentDescription?.toString())?.trim()
                    if (text != null &&
                        text.length in 10..220 &&
                        text != rawUrl &&
                        !text.startsWith("http", ignoreCase = true) &&
                        !isGenericWebChrome(text)
                    ) {
                        if (best == null || text.length > best.length) {
                            best = text
                        }
                    }
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return best
    }

    private fun isGenericWebChrome(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return lower in GENERIC_WEB_CHROME ||
            lower.startsWith("search or type") ||
            lower.startsWith("open in app") ||
            lower.startsWith("sign in") ||
            lower.startsWith("log in")
    }

    companion object {
        private const val MAX_URL_SCAN_NODES = 120
        private const val MAX_CAPTION_SCAN_NODES = 350

        private val GENERIC_WEB_CHROME = setOf(
            "instagram", "youtube", "tiktok", "facebook", "snapchat",
            "open app", "use app", "download app", "sign up", "log in"
        )

        private val TIKTOK_NON_FEED_PREFIXES = listOf(
            "/login", "/signup", "/settings", "/privacy", "/legal", "/about", "/feedback"
        )

        fun looksLikeShortFormDomain(raw: String): Boolean {
            val lower = raw.lowercase(Locale.ROOT)
            return lower.contains("instagram.com") ||
                lower.contains("youtube.com") ||
                lower.contains("tiktok.com") ||
                lower.contains("facebook.com") ||
                lower.contains("snapchat.com")
        }

        /**
         * Pure URL classifier for mobile web short-form video feeds.
         */
        fun matchShortFormUrl(
            rawUrl: String,
            extraPatterns: List<String> = emptyList()
        ): WebReelMatch? {
            val cleaned = rawUrl.trim()
                .lowercase(Locale.ROOT)
                .removePrefix("https://")
                .removePrefix("http://")
                .removePrefix("www.")
                .removePrefix("m.")
                .substringBefore('?')
                .substringBefore('#')
                .trimEnd('/')

            if (cleaned.isEmpty()) return null

            val host = cleaned.substringBefore('/')
            val path = if (cleaned.contains('/')) "/" + cleaned.substringAfter('/') else "/"

            return when {
                host == "instagram.com" && (path == "/reels" || path.startsWith("/reels/") || path.startsWith("/reel/")) ->
                    WebReelMatch(TargetApps.INSTAGRAM, "web_ig", path)

                (host == "youtube.com" || host == "youtu.be") && (path == "/shorts" || path.startsWith("/shorts/")) ->
                    WebReelMatch(TargetApps.YOUTUBE, "web_yt", path)

                host == "tiktok.com" && TIKTOK_NON_FEED_PREFIXES.none { path.startsWith(it) } ->
                    WebReelMatch(TargetApps.TIKTOK_MUSICAL, "web_tt", path)

                host == "facebook.com" && (path == "/reel" || path.startsWith("/reel/") || path == "/reels" || path.startsWith("/reels/")) ->
                    WebReelMatch(TargetApps.FACEBOOK, "web_fb", path)

                host == "snapchat.com" && (path == "/spotlight" || path.startsWith("/spotlight/")) ->
                    WebReelMatch(TargetApps.SNAPCHAT, "web_sc", path)

                extraPatterns.any { pattern -> pattern.isNotBlank() && cleaned.contains(pattern) } ->
                    WebReelMatch(TargetApps.CHROME, "web_custom", cleaned.take(40))

                else -> null
            }
        }
    }
}
