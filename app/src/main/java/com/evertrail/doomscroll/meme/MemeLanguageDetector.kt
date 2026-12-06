package com.evertrail.doomscroll.meme

import java.util.Locale

/**
 * Local on-device caption language detector mirroring qj.l in the decompiled APK.
 * Detects both Unicode script blocks (Tamil, Telugu, Kannada, Malayalam, Devanagari,
 * Bengali, Arabic) and Romanized/transliterated vocabulary (Tanglish, Tenglish,
 * Kanglish, Manglish, Hinglish).
 */
object MemeLanguageDetector {

    private val NON_LATIN_SPLIT = Regex("[^a-z]+")

    private val TRANSLITERATED_WORDS: Map<MemeLanguage, Set<String>> = mapOf(
        MemeLanguage.TAMIL to setOf(
            "semma", "sema", "romba", "thalaivar", "thalaiva", "thalaivaa",
            "nanba", "nanbaa", "kalakkal", "paaru", "sollu", "vaanga",
            "ponga", "irukku", "panna", "pannu", "venum", "mokka", "gethu",
            "thambi", "dei", "enna", "vera level", "vera maari", "kadhal",
            "summa", "theriyum", "pochu"
        ),
        MemeLanguage.TELUGU to setOf(
            "enti", "chala", "bagundi", "cheppu", "emaindi", "ekkada",
            "enduku", "ledu", "undi", "babai", "bava", "nenu", "meeru",
            "chesthe", "cheyyi", "vachindi", "ayindi", "kottu", "baboi", "ento"
        ),
        MemeLanguage.KANNADA to setOf(
            "maga", "swalpa", "sakkath", "banni", "gottilla", "yenu",
            "beda", "chennagide", "houdu", "yaake", "maadi", "hudugi",
            "huduga", "kano", "bekagilla", "aitu", "nodi", "hogbeku"
        ),
        MemeLanguage.MALAYALAM to setOf(
            "adipoli", "chetta", "chettan", "entha", "enthu", "kidu",
            "mone", "alle", "poli", "pwoli", "machane", "ivide", "avide",
            "onnum", "ningal", "njan", "ente", "polichu", "enthanu", "aliya"
        ),
        MemeLanguage.HINDI to setOf(
            "bhai", "yaar", "kya", "nahi", "nahin", "hai", "hain", "bahut",
            "kaise", "accha", "kyun", "mera", "tera", "kuch", "matlab",
            "abhi", "bilkul", "kya baat"
        )
    )

    fun detect(text: String?): MemeLanguage? {
        if (text.isNullOrBlank()) return null

        // 1. Check native Unicode scripts first (high confidence)
        detectByScript(text)?.let { return it }

        // 2. Check transliterated Latin vocabulary
        val lower = text.lowercase(Locale.ROOT)
        val tokens = lower.split(NON_LATIN_SPLIT).filter { it.length >= 2 }.toSet()
        if (tokens.isEmpty()) return null

        var bestLang: MemeLanguage? = null
        var bestScore = 0
        var tied = false

        for ((lang, vocab) in TRANSLITERATED_WORDS) {
            var score = 0
            for (entry in vocab) {
                val matched = if (entry.contains(' ')) {
                    lower.contains(entry)
                } else {
                    entry in tokens
                }
                if (matched) score++
            }
            if (score > bestScore) {
                bestScore = score
                bestLang = lang
                tied = false
            } else if (score == bestScore && score > 0) {
                tied = true
            }
        }

        // Require at least 1 strong unambiguous match (or 2+ for Hinglish common words)
        if (bestLang == null || tied || bestScore == 0) return null
        return bestLang
    }

    private fun detectByScript(text: String): MemeLanguage? {
        val counts = HashMap<MemeLanguage, Int>()
        for (ch in text) {
            val lang = when (ch.code) {
                in 0x0B80..0x0BFF -> MemeLanguage.TAMIL
                in 0x0C00..0x0C7F -> MemeLanguage.TELUGU
                in 0x0C80..0x0CFF -> MemeLanguage.KANNADA
                in 0x0D00..0x0D7F -> MemeLanguage.MALAYALAM
                in 0x0900..0x097F -> MemeLanguage.HINDI
                in 0x0980..0x09FF -> MemeLanguage.BANGLA
                in 0x0600..0x06FF -> MemeLanguage.ARABIC
                else -> null
            }
            if (lang != null) {
                counts[lang] = (counts[lang] ?: 0) + 1
            }
        }
        return counts.maxByOrNull { it.value }
            ?.takeIf { it.value >= MIN_SCRIPT_CHARS }
            ?.key
    }

    private const val MIN_SCRIPT_CHARS = 2
}
