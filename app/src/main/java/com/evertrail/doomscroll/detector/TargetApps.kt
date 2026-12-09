package com.evertrail.doomscroll.detector

/**
 * Supported native short-form video apps (including YouTube ReVanced/RVX variants)
 * and mobile web browsers (for web Reels/Shorts/TikTok).
 */
object TargetApps {
    const val YOUTUBE = "com.google.android.youtube"
    const val INSTAGRAM = "com.instagram.android"
    const val INSTAGRAM_LITE = "com.instagram.lite"
    const val SNAPCHAT = "com.snapchat.android"
    const val SNAPCHAT_ALT = "com.snap.android"
    const val FACEBOOK = "com.facebook.katana"
    const val FACEBOOK_LITE = "com.facebook.lite"
    const val TIKTOK_MUSICAL = "com.zhiliaoapp.musically"
    const val TIKTOK_TRILL = "com.ss.android.ugc.trill"

    val YOUTUBE_PACKAGES: Set<String> = setOf(
        YOUTUBE,
        "app.revanced.android.youtube",
        "app.rvx.android.youtube",
        "com.gold.android.youtube",
        "app.rex.android.youtube",
        "com.rvx.android.youtube",
        "com.rve.android.youtube",
        "com.gbox.com.google.android.youtube",
        "com.ktd.android.youtube"
    )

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
    const val ZOHO_ULAA = "com.zoho.primeum.stable"

    val ALL_PACKAGES: Set<String> = YOUTUBE_PACKAGES + setOf(
        INSTAGRAM,
        INSTAGRAM_LITE,
        SNAPCHAT,
        SNAPCHAT_ALT,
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
        KIWI,
        ZOHO_ULAA
    )

    val ALL_MONITORED_PACKAGES: Set<String> = ALL_PACKAGES + BROWSER_PACKAGES

    val IGNORED_SYSTEM_PACKAGES: Set<String> = setOf(
        "com.android.systemui",
        "android"
    )

    fun isIgnoredSystemOrOverlayPackage(packageName: String): Boolean =
        packageName in IGNORED_SYSTEM_PACKAGES ||
            packageName.contains("screenrecord", ignoreCase = true) ||
            packageName.contains("smartcapture", ignoreCase = true) ||
            packageName.contains("inputmethod", ignoreCase = true)

    fun displayNameFor(packageName: String): String = when {
        packageName in YOUTUBE_PACKAGES -> "YouTube"
        packageName == INSTAGRAM || packageName == INSTAGRAM_LITE -> "Instagram"
        packageName == SNAPCHAT || packageName == SNAPCHAT_ALT -> "Snapchat"
        packageName == FACEBOOK || packageName == FACEBOOK_LITE -> "Facebook"
        packageName == TIKTOK_MUSICAL || packageName == TIKTOK_TRILL -> "TikTok"
        packageName == CHROME || packageName == CHROME_BETA || packageName == CHROME_DEV -> "Chrome"
        packageName == BRAVE -> "Brave"
        packageName == EDGE -> "Edge"
        packageName == SAMSUNG_BROWSER -> "Samsung Internet"
        packageName == FIREFOX || packageName == FIREFOX_FENIX -> "Firefox"
        packageName == OPERA || packageName == OPERA_MINI -> "Opera"
        packageName == VIVALDI -> "Vivaldi"
        packageName == DUCKDUCKGO -> "DuckDuckGo"
        packageName == KIWI -> "Kiwi"
        packageName == ZOHO_ULAA -> "Ulaa"
        else -> packageName
    }
}
