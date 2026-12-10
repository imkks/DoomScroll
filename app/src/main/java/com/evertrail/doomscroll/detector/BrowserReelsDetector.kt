package com.evertrail.doomscroll.detector

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.evertrail.doomscroll.core.config.DetectorRules
import java.util.ArrayDeque
import java.util.Locale

data class BrowserUrlConfig(
    val packageName: String,
    val urlBarViewIds: List<String>,
    val editGuardViewId: String? = null
)

data class WebReelMatch(
    val logicalAppId: String,
    val prefix: String,
    val normalizedPath: String
)

/**
 * Detects short-form video scrolling inside 14 Android browsers (Chrome, Brave, Edge,
 * Samsung Internet, Firefox [Compose ADDRESSBAR_URL_BOX + legacy], Opera, Vivaldi,
 * DuckDuckGo, Kiwi, Zoho Ulaa).
 *
 * Incorporates Focus/Regain's per-browser edit-guard (skips detection while user is typing
 * in the URL bar) and supports covered website exit (clearing the URL bar on block).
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

        if (isUserEditingUrlBar(root, packageName)) {
            return DetectionData.NOT_DETECTED
        }

        val rawUrl = extractBrowserUrl(root, packageName, rules.browser.urlBarIds)
            ?: return DetectionData.NOT_DETECTED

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

    fun findUrlBarNode(
        root: AccessibilityNodeInfo?,
        packageName: String,
        extraUrlBarIds: List<String> = rulesProvider().browser.urlBarIds
    ): AccessibilityNodeInfo? {
        if (root == null) return null
        val candidateIds = buildList {
            BROWSER_CONFIGS[packageName]?.urlBarViewIds?.let { addAll(it) }
            addAll(extraUrlBarIds)
        }.distinct()

        for (viewId in candidateIds) {
            val found = root.findAccessibilityNodeInfosByViewId(viewId)
                .orEmpty()
                .firstOrNull { it.isVisibleToUser }
            if (found != null) return found
        }
        return null
    }

    private fun isUserEditingUrlBar(root: AccessibilityNodeInfo, packageName: String): Boolean {
        val guardId = BROWSER_CONFIGS[packageName]?.editGuardViewId ?: return false
        return root.findAccessibilityNodeInfosByViewId(guardId)
            .orEmpty()
            .any { it.isVisibleToUser }
    }

    private fun extractBrowserUrl(
        root: AccessibilityNodeInfo,
        packageName: String,
        extraUrlBarIds: List<String>
    ): String? {
        val urlNode = findUrlBarNode(root, packageName, extraUrlBarIds)
        if (urlNode != null) {
            val fromNode = urlNode.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: urlNode.contentDescription?.toString()
                    ?.trim()
                    ?.split(" ")
                    ?.firstOrNull()
                    ?.trimEnd('.')
                    ?.takeIf { it.contains('.') }
            if (fromNode != null) return fromNode
        }

        // Fallback: scan top-bar nodes (y <= 320px) for Compose Firefox testTag or domain text
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val bounds = Rect()
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_URL_SCAN_NODES) {
            val node = queue.poll() ?: continue
            visited++
            val resName = node.viewIdResourceName
            if (resName == FIREFOX_COMPOSE_URL_TAG) {
                val text = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: node.contentDescription?.toString()?.trim()?.split(" ")?.firstOrNull()
                if (!text.isNullOrEmpty()) return text
            }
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
                val isControl = node.rangeInfo != null ||
                    DetectorTextSanitizer.isControlClass(node.className)
                if (!isControl) {
                    node.getBoundsInScreen(bounds)
                    if (bounds.top > 240) {
                        val rawText = (node.text?.toString() ?: node.contentDescription?.toString())?.trim()
                        val text = rawText?.let(DetectorTextSanitizer::normalizeCaption)
                        if (text != null &&
                            text.length in 10..220 &&
                            text != rawUrl &&
                            !text.startsWith("http", ignoreCase = true) &&
                            !DetectorTextSanitizer.isVolatileMetricOrTimer(text) &&
                            !isGenericWebChrome(text)
                        ) {
                            if (best == null || text.length > best.length) {
                                best = text
                            }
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
        private const val MAX_URL_SCAN_NODES = 140
        private const val MAX_CAPTION_SCAN_NODES = 350
        private const val FIREFOX_COMPOSE_URL_TAG = "ADDRESSBAR_URL_BOX"

        val BROWSER_CONFIGS: Map<String, BrowserUrlConfig> = listOf(
            BrowserUrlConfig(
                packageName = TargetApps.CHROME,
                urlBarViewIds = listOf("com.android.chrome:id/url_bar"),
                editGuardViewId = "com.android.chrome:id/url_action_container"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.CHROME_BETA,
                urlBarViewIds = listOf("com.chrome.beta:id/url_bar"),
                editGuardViewId = "com.chrome.beta:id/url_action_container"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.CHROME_DEV,
                urlBarViewIds = listOf("com.chrome.dev:id/url_bar"),
                editGuardViewId = "com.chrome.dev:id/url_action_container"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.BRAVE,
                urlBarViewIds = listOf("com.brave.browser:id/url_bar"),
                editGuardViewId = "com.brave.browser:id/url_action_container"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.EDGE,
                urlBarViewIds = listOf("com.microsoft.emmx:id/url_bar"),
                editGuardViewId = "com.microsoft.emmx:id/url_action_container"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.OPERA,
                urlBarViewIds = listOf("com.opera.browser:id/url_field"),
                editGuardViewId = "com.opera.browser:id/right_state_button"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.OPERA_MINI,
                urlBarViewIds = listOf("com.opera.mini.native:id/url_field"),
                editGuardViewId = "com.opera.mini.native:id/right_state_button"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.DUCKDUCKGO,
                urlBarViewIds = listOf("com.duckduckgo.mobile.android:id/omniboxTextInput"),
                editGuardViewId = "com.duckduckgo.mobile.android:id/clearTextButton"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.FIREFOX,
                urlBarViewIds = listOf(
                    FIREFOX_COMPOSE_URL_TAG,
                    "org.mozilla.firefox:id/mozac_browser_toolbar_url_view"
                ),
                editGuardViewId = null
            ),
            BrowserUrlConfig(
                packageName = TargetApps.FIREFOX_FENIX,
                urlBarViewIds = listOf(
                    FIREFOX_COMPOSE_URL_TAG,
                    "org.mozilla.fenix:id/mozac_browser_toolbar_url_view"
                ),
                editGuardViewId = null
            ),
            BrowserUrlConfig(
                packageName = TargetApps.SAMSUNG_BROWSER,
                urlBarViewIds = listOf("com.sec.android.app.sbrowser:id/location_bar_edit_text"),
                editGuardViewId = null
            ),
            BrowserUrlConfig(
                packageName = TargetApps.VIVALDI,
                urlBarViewIds = listOf("com.vivaldi.browser:id/url_bar"),
                editGuardViewId = "com.vivaldi.browser:id/url_action_container"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.KIWI,
                urlBarViewIds = listOf("com.kiwibrowser.browser:id/url_bar"),
                editGuardViewId = "com.kiwibrowser.browser:id/url_action_container"
            ),
            BrowserUrlConfig(
                packageName = TargetApps.ZOHO_ULAA,
                urlBarViewIds = listOf("com.zoho.primeum.stable:id/url_bar"),
                editGuardViewId = null
            )
        ).associateBy { it.packageName }

        private val GENERIC_WEB_CHROME = setOf(
            "instagram", "youtube", "tiktok", "facebook", "snapchat",
            "open app", "use app", "download app", "sign up", "log in",
            "tap to unmute", "tap for sound", "click to unmute", "unmute", "mute",
            "captions", "subtitles", "accept all", "allow cookies",
            "view comments", "add a comment", "original audio", "original sound"
        )

        private fun isTikTokVideoFeedPath(path: String): Boolean {
            if (path == "/" || path == "/foryou" || path.startsWith("/foryou/")) return true
            if (path.startsWith("/t/")) return true
            // Match direct video URLs (/@handle/video/123) while excluding profile grids (/@handle)
            return path.startsWith("/@") && path.contains("/video/")
        }

        fun looksLikeShortFormDomain(raw: String): Boolean {
            val lower = raw.lowercase(Locale.ROOT)
            return lower.contains("instagram.com") ||
                lower.contains("youtube.com") ||
                lower.contains("tiktok.com") ||
                lower.contains("facebook.com") ||
                lower.contains("snapchat.com")
        }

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

                host == "tiktok.com" && isTikTokVideoFeedPath(path) ->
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
