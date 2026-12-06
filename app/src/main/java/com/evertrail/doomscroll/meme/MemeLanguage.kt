package com.evertrail.doomscroll.meme

import java.util.Locale

/**
 * 13 meme language pools mirroring qj.r in the decompiled APK.
 */
enum class MemeLanguage(
    val code: String,
    val nativeLabel: String
) {
    TAMIL("tamil", "தமிழ்"),
    TELUGU("telugu", "తెలుగు"),
    KANNADA("kannada", "ಕನ್ನಡ"),
    MALAYALAM("malayalam", "മലയാളം"),
    HINDI("hindi", "हिन्दी"),
    PAKISTAN("pakistan", "اردو"),
    BANGLA("bangla", "বাংলা"),
    INDONESIA("indonesia", "Indonesia"),
    NEPAL("nepal", "नेपाली"),
    PORTUGUESE_BR("portuguese_br", "Português"),
    TURKISH("turkish", "Türkçe"),
    ARABIC("arabic", "العربية"),
    ENGLISH("english", "English");

    companion object {
        val INDIAN_DETECTABLE: List<MemeLanguage> = listOf(
            TAMIL, TELUGU, KANNADA, MALAYALAM, HINDI
        )

        fun fromCode(code: String?): MemeLanguage? {
            if (code.isNullOrBlank()) return null
            val normalized = code.trim().lowercase(Locale.ROOT)
            return entries.firstOrNull { it.code == normalized }
        }

        fun defaultForLocale(locale: Locale = Locale.getDefault()): MemeLanguage {
            val lang = locale.language.lowercase(Locale.ROOT)
            val country = locale.country.uppercase(Locale.ROOT)
            return when {
                lang == "ta" -> TAMIL
                lang == "te" -> TELUGU
                lang == "kn" -> KANNADA
                lang == "ml" -> MALAYALAM
                lang == "hi" -> HINDI
                lang == "ur" || country == "PK" -> PAKISTAN
                lang == "bn" || country == "BD" -> BANGLA
                lang == "id" || lang == "in" || country == "ID" -> INDONESIA
                lang == "ne" || country == "NP" -> NEPAL
                lang == "pt" && country == "BR" -> PORTUGUESE_BR
                lang == "tr" || country == "TR" -> TURKISH
                lang == "ar" -> ARABIC
                else -> ENGLISH
            }
        }
    }
}
