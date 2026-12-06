package com.evertrail.doomscroll.detector

/**
 * Supported native short-form video apps and mobile web browsers (for web Reels/Shorts/TikTok).
 */
object TargetApps {
    const val YOUTUBE = "com.google.android.youtube"
    const val INSTAGRAM = "com.instagram.android"
    const val INSTAGRAM_LITE = "com.instagram.lite"
    const val SNAPCHAT = "com.snapchat.android"
    const val FACEBOOK = "com.facebook.katana"
    const val FACEBOOK_LITE = "com.facebook.lite"
    const val TIKTOK_MUSICAL = "com.zhiliaoapp.musically"
    const val TIKTOK_TRILL = "com.ss.android.ugc.trill"

    const val CHROME = "com.android.chrome"
    const val CHROME_BETA = "com.chrome.beta"
    const val CHROME_DEV = "com.chrome.dev"
    const val BRAVE = "com.brave.browser"
    const val EDGE = "com.microsoft.emmx"
    const val SAMSUNG_BROWSER = "com.sec.android.app.sbrowser"
    const val FIREFOX = "org.mozilla.firefox"
    const val FIREFOX_FENIX = "org.mozilla.fenix"
    const val OPERA = "com.opera.browser"
    const val OPERA_MINI = "com.opera.mini.native"
    const val VIVALDI = "com.vivaldi.browser"
    const val DUCKDUCKGO = "com.duckduckgo.mobile.android"
    const val KIWI = "com.kiwibrowser.browser"

    val ALL_PACKAGES: Set<String> = setOf(
        YOUTUBE,
        INSTAGRAM,
        INSTAGRAM_LITE,
        SNAPCHAT,
        FACEBOOK,
        FACEBOOK_LITE,
        TIKTOK_MUSICAL,
        TIKTOK_TRILL
    )

    val BROWSER_PACKAGES: Set<String> = setOf(
        CHROME,
        CHROME_BETA,
        CHROME_DEV,
        BRAVE,
        EDGE,
        SAMSUNG_BROWSER,
        FIREFOX,
        FIREFOX_FENIX,
        OPERA,
        OPERA_MINI,
        VIVALDI,
        DUCKDUCKGO,
        KIWI
    )

    val ALL_MONITORED_PACKAGES: Set<String> = ALL_PACKAGES + BROWSER_PACKAGES

    val IGNORED_SYSTEM_PACKAGES: Set<String> = setOf(
        "com.android.systemui",
        "android"
    )

    fun displayNameFor(packageName: String): String = when (packageName) {
        YOUTUBE -> "YouTube"
        INSTAGRAM, INSTAGRAM_LITE -> "Instagram"
        SNAPCHAT -> "Snapchat"
        FACEBOOK, FACEBOOK_LITE -> "Facebook"
        TIKTOK_MUSICAL, TIKTOK_TRILL -> "TikTok"
        CHROME, CHROME_BETA, CHROME_DEV -> "Chrome"
        BRAVE -> "Brave"
        EDGE -> "Edge"
        SAMSUNG_BROWSER -> "Samsung Internet"
        FIREFOX, FIREFOX_FENIX -> "Firefox"
        OPERA, OPERA_MINI -> "Opera"
        VIVALDI -> "Vivaldi"
        DUCKDUCKGO -> "DuckDuckGo"
        KIWI -> "Kiwi"
        else -> packageName
    }
}
