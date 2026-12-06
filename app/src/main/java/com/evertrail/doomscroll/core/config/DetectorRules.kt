package com.evertrail.doomscroll.core.config

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class InstagramRules(
    val clipsPagerIds: List<String>,
    val videoContainerIds: List<String>,
    val captionComponentIds: List<String>,
    val panelOpenIds: List<String>
)

data class YouTubeRules(
    val reelContainerIds: List<String>,
    val panelOpenIds: List<String>,
    val watchPanelScrimIds: List<String>,
    val chromeExact: Set<String>,
    val chromeContains: List<String>,
    val chromePrefixes: List<String>
)

data class TikTokRules(
    val rootViewSuffix: String,
    val titleSuffix: String,
    val descSuffix: String
)

data class SnapchatRules(
    val spotlightContainerIds: List<String>,
    val chromeLabels: Set<String>
)

data class FacebookRules(
    val actionKeywords: Set<String>
)

data class KeywordRules(
    val actionKeywords: Set<String>,
    val adLabels: Set<String>,
    val adCtaLabels: Set<String>
)

data class BrowserRules(
    val urlBarIds: List<String>,
    val extraShortFormPatterns: List<String> = emptyList()
) {
    companion object {
        val DEFAULT = BrowserRules(
            urlBarIds = listOf(
                "com.android.chrome:id/url_bar",
                "com.chrome.beta:id/url_bar",
                "com.chrome.dev:id/url_bar",
                "com.brave.browser:id/url_bar",
                "com.microsoft.emmx:id/url_bar",
                "com.sec.android.app.sbrowser:id/location_bar_edit_text",
                "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
                "org.mozilla.fenix:id/mozac_browser_toolbar_url_view",
                "ADDRESSBAR_URL_BOX",
                "com.opera.browser:id/url_field",
                "com.opera.mini.native:id/url_field",
                "com.vivaldi.browser:id/url_bar",
                "com.duckduckgo.mobile.android:id/omniboxTextInput",
                "com.kiwibrowser.browser:id/url_bar",
                "com.zoho.primeum.stable:id/url_bar"
            )
        )
    }
}

data class DetectorRules(
    val version: Int,
    val updatedAt: String,
    val instagram: InstagramRules,
    val youtube: YouTubeRules,
    val tiktok: TikTokRules,
    val snapchat: SnapchatRules,
    val facebook: FacebookRules,
    val keywords: KeywordRules,
    val browser: BrowserRules = BrowserRules.DEFAULT
) {
    companion object {
        val DEFAULT = DetectorRules(
            version = 1,
            updatedAt = "bundled",
            instagram = InstagramRules(
                clipsPagerIds = listOf("com.instagram.android:id/clips_viewer_view_pager"),
                videoContainerIds = listOf(
                    "com.instagram.android:id/clips_video_container",
                    "com.instagram.android:id/clips_media_component"
                ),
                captionComponentIds = listOf("com.instagram.android:id/clips_caption_component"),
                panelOpenIds = listOf(
                    "com.instagram.android:id/layout_comment_thread_edittext",
                    "com.instagram.android:id/igds_snackbar"
                )
            ),
            youtube = YouTubeRules(
                reelContainerIds = listOf(
                    "com.google.android.youtube:id/reel_player_page_content",
                    "com.google.android.youtube:id/reel_recycler"
                ),
                panelOpenIds = listOf(
                    "com.google.android.youtube:id/app_engagement_panel",
                    "com.google.android.youtube:id/design_bottom_sheet"
                ),
                watchPanelScrimIds = listOf("com.google.android.youtube:id/watch_panel_scrim"),
                chromeExact = setOf(
                    "video progress", "home", "shorts", "library", "you",
                    "create", "search", "more options", "trends", "live"
                ),
                chromeContains = listOf(
                    " seconds of ", " second of ", " minutes of ", " minute of ",
                    "content available", "new content is available"
                ),
                chromePrefixes = listOf(
                    "subscriptions", "subscribe", "unsubscribe", "like this video",
                    "dislike", "share this", "view", "remix this", "see more",
                    "go to", "donate", "navigate"
                )
            ),
            tiktok = TikTokRules(
                rootViewSuffix = ":id/view_rootview",
                titleSuffix = ":id/title",
                descSuffix = ":id/desc"
            ),
            snapchat = SnapchatRules(
                spotlightContainerIds = listOf("com.snapchat.android:id/spotlight_container"),
                chromeLabels = setOf(
                    "spotlight", "camera", "chat", "map", "stories", "search",
                    "add friends", "story sent", "more", "play", "share", "comment",
                    "like", "subscribe", "follow", "for you", "explore", "send", "reply"
                )
            ),
            facebook = FacebookRules(
                actionKeywords = setOf(
                    "reactions", "comment", "share", "comments", "shares", "likes"
                )
            ),
            keywords = KeywordRules(
                actionKeywords = setOf(
                    "like", "dislike", "comment", "share", "remix", "try remix",
                    "like button", "view comments", "send", "subscribe", "not interested",
                    "reactions", "save", "more", "comments", "shares", "whatsapp",
                    "navigate to your reels"
                ),
                adLabels = setOf("sponsored", "ad", "paid partnership"),
                adCtaLabels = setOf(
                    "shop now", "learn more", "sign up", "install", "install now",
                    "book now", "order now", "get offer", "download", "download now",
                    "send message", "send whatsapp message", "contact us", "get quote",
                    "apply now", "see menu", "use app", "play game", "play now",
                    "get directions", "watch more", "watch now", "visit site",
                    "get app", "buy now"
                )
            )
        )
    }
}

object DetectorRulesParser {
    fun parse(rawJson: String): DetectorRules? = runCatching {
        val root = JSONObject(rawJson)
        val version = root.optInt("version", -1)
        if (version < 1) return null

        val updatedAt = root.optString("updatedAt", "")

        val igObj = root.getJSONObject("instagram")
        val ig = InstagramRules(
            clipsPagerIds = igObj.getJSONArray("clipsPagerIds").toNonEmptyList() ?: return null,
            videoContainerIds = igObj.getJSONArray("videoContainerIds").toNonEmptyList() ?: return null,
            captionComponentIds = igObj.getJSONArray("captionComponentIds").toNonEmptyList() ?: return null,
            panelOpenIds = igObj.optJSONArray("panelOpenIds")?.toStringList().orEmpty()
        )

        val ytObj = root.getJSONObject("youtube")
        val yt = YouTubeRules(
            reelContainerIds = ytObj.getJSONArray("reelContainerIds").toNonEmptyList() ?: return null,
            panelOpenIds = ytObj.optJSONArray("panelOpenIds")?.toStringList().orEmpty(),
            watchPanelScrimIds = ytObj.optJSONArray("watchPanelScrimIds")?.toStringList().orEmpty(),
            chromeExact = ytObj.optJSONArray("chromeExact")?.toLowercaseSet().orEmpty(),
            chromeContains = ytObj.optJSONArray("chromeContains")?.toLowercaseList().orEmpty(),
            chromePrefixes = ytObj.optJSONArray("chromePrefixes")?.toLowercaseList().orEmpty()
        )

        val ttObj = root.getJSONObject("tiktok")
        val tt = TikTokRules(
            rootViewSuffix = ttObj.getString("rootViewSuffix").takeIf { it.isNotBlank() } ?: return null,
            titleSuffix = ttObj.getString("titleSuffix").takeIf { it.isNotBlank() } ?: return null,
            descSuffix = ttObj.getString("descSuffix").takeIf { it.isNotBlank() } ?: return null
        )

        val scObj = root.getJSONObject("snapchat")
        val sc = SnapchatRules(
            spotlightContainerIds = scObj.getJSONArray("spotlightContainerIds").toNonEmptyList() ?: return null,
            chromeLabels = scObj.optJSONArray("chromeLabels")?.toLowercaseSet().orEmpty()
        )

        val fbObj = root.getJSONObject("facebook")
        val fb = FacebookRules(
            actionKeywords = fbObj.getJSONArray("actionKeywords").toLowercaseSet().takeIf { it.isNotEmpty() }
                ?: return null
        )

        val kwObj = root.getJSONObject("keywords")
        val kw = KeywordRules(
            actionKeywords = kwObj.getJSONArray("actionKeywords").toLowercaseSet().takeIf { it.isNotEmpty() }
                ?: return null,
            adLabels = kwObj.optJSONArray("adLabels")?.toLowercaseSet().orEmpty(),
            adCtaLabels = kwObj.optJSONArray("adCtaLabels")?.toLowercaseSet().orEmpty()
        )

        val browserObj = root.optJSONObject("browser")
        val browser = if (browserObj != null) {
            BrowserRules(
                urlBarIds = browserObj.optJSONArray("urlBarIds")?.toStringList()
                    ?.takeIf { it.isNotEmpty() } ?: BrowserRules.DEFAULT.urlBarIds,
                extraShortFormPatterns = browserObj.optJSONArray("extraShortFormPatterns")
                    ?.toLowercaseList().orEmpty()
            )
        } else {
            BrowserRules.DEFAULT
        }

        DetectorRules(
            version = version,
            updatedAt = updatedAt,
            instagram = ig,
            youtube = yt,
            tiktok = tt,
            snapchat = sc,
            facebook = fb,
            keywords = kw,
            browser = browser
        )
    }.getOrNull()

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

    private fun JSONArray.toNonEmptyList(): List<String>? =
        toStringList().takeIf { it.isNotEmpty() }

    private fun JSONArray.toLowercaseList(): List<String> =
        toStringList().map { it.lowercase(Locale.ROOT) }

    private fun JSONArray.toLowercaseSet(): Set<String> =
        toLowercaseList().toSet()
}
