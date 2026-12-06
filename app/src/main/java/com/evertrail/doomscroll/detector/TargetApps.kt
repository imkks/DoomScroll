package com.evertrail.doomscroll.detector

/**
 * Supported short-form video packages (verified from kc.a / mf.d / AndroidManifest <queries>).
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
        else -> packageName
    }
}
