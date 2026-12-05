package com.evertrail.doomscroll.detector

/**
 * Supported short-form video packages (verified from kc.a / mf.d in decompiled code).
 */
object TargetApps {
    const val YOUTUBE = "com.google.android.youtube"
    const val INSTAGRAM = "com.instagram.android"
    const val SNAPCHAT = "com.snapchat.android"
    const val FACEBOOK = "com.facebook.katana"
    const val TIKTOK_MUSICAL = "com.zhiliaoapp.musically"
    const val TIKTOK_TRILL = "com.ss.android.ugc.trill"

    val ALL_PACKAGES: Set<String> = setOf(
        YOUTUBE,
        INSTAGRAM,
        SNAPCHAT,
        FACEBOOK,
        TIKTOK_MUSICAL,
        TIKTOK_TRILL
    )

    fun displayNameFor(packageName: String): String = when (packageName) {
        YOUTUBE -> "YouTube"
        INSTAGRAM -> "Instagram"
        SNAPCHAT -> "Snapchat"
        FACEBOOK -> "Facebook"
        TIKTOK_MUSICAL, TIKTOK_TRILL -> "TikTok"
        else -> packageName
    }
}
