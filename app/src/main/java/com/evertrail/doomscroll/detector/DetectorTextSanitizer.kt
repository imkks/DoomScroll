package com.evertrail.doomscroll.detector

import java.util.Locale

/**
 * Normalizes accessibility labels and filters volatile UI text (timers, view/like counts,
 * playback state announcements, and caption expansion tails) so watching the same reel
 * produces a stable identifier instead of re-counting on every frame.
 */
object DetectorTextSanitizer {
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val TRUNCATION_SUFFIX_REGEX = Regex(
        "(?:\\.{3}|\\u2026)\\s*(?:more|see more)?$|\\s+(?:see translation|view translation|see original|show more|show less)$",
        RegexOption.IGNORE_CASE
    )
    private val TIMER_REGEX = Regex(
        "^\\d{1,2}(:\\d{2}){1,2}(\\s*/\\s*\\d{1,2}(:\\d{2}){1,2})?$"
    )
    private val PURE_NUMBER_OR_METRIC_REGEX = Regex(
        "^[+\\d][\\d.,]*\\s*[kKmMbB]?$"
    )
    private val COUNT_UNIT_REGEX = Regex(
        "^[+\\d][\\d.,]*\\s*[kKmMbB]?\\s+(?:likes?|comments?|replies|views?|shares?|reposts?|saves?|reactions?|plays?|watching|subscribers?|followers?)$",
        RegexOption.IGNORE_CASE
    )
    private val IG_AD_PREFIX_REGEX = Regex("^sponsored\\s+", RegexOption.IGNORE_CASE)
    private val IG_VOLATILE_CLAUSES_REGEX = Regex(
        "\\b(?:audio is muted|audio muted|audio is unmuted|audio unmuted|audio is on|audio is off|sound is off|sound is on|sound off|sound on|video is playing|video playing|video is paused|video paused|tap to unmute|tap to mute|tap to pause|tap to play|tap for sound|double tap to like|double tap to play or pause|play button|pause button)\\b",
        RegexOption.IGNORE_CASE
    )
    private val EMBEDDED_METRIC_REGEX = Regex(
        "\\b\\d[\\d.,]*\\s*[kKmMbB]?\\s+(?:likes?|comments?|replies|views?|shares?|reposts?|saves?|reactions?|plays?)\\b",
        RegexOption.IGNORE_CASE
    )
    private val EMBEDDED_TIMER_REGEX = Regex(
        "\\b\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*/\\s*\\d{1,2}:\\d{2}(?::\\d{2})?)?\\b"
    )
    private val PUNCT_SPACING_REGEX = Regex("(?:\\s*[.,·•|]+\\s*)+")

    private val TRANSIENT_STATUS_EXACT = setOf(
        "audio is muted",
        "audio muted",
        "audio unmuted",
        "sound off",
        "sound on",
        "video playing",
        "video paused",
        "playing",
        "paused",
        "tap to unmute",
        "tap to mute",
        "tap for sound",
        "tap to play",
        "tap to pause",
        "original audio",
        "original sound",
        "see translation",
        "view translation",
        "see original",
        "add a comment",
        "add comment",
        "write a comment",
        "sponsored",
        "paid partnership"
    )

    fun isControlClass(className: CharSequence?): Boolean {
        val name = className?.toString() ?: return false
        return name.contains("SeekBar") ||
            name.contains("ProgressBar") ||
            name.contains("EditText")
    }

    fun normalizeWhitespace(raw: String): String =
        raw.replace(WHITESPACE_REGEX, " ").trim()

    fun normalizeCaption(raw: String): String {
        val collapsed = normalizeWhitespace(raw)
        if (collapsed.isEmpty()) return ""
        return collapsed.replace(TRUNCATION_SUFFIX_REGEX, "").trim()
    }

    fun isVolatileMetricOrTimer(raw: String): Boolean {
        val trimmed = normalizeWhitespace(raw)
        if (trimmed.isEmpty()) return true
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower in TRANSIENT_STATUS_EXACT) return true
        if (TIMER_REGEX.matches(trimmed)) return true
        if (PURE_NUMBER_OR_METRIC_REGEX.matches(trimmed)) return true
        if (COUNT_UNIT_REGEX.matches(trimmed)) return true
        if (lower.contains(" seconds of ") ||
            lower.contains(" second of ") ||
            lower.contains(" minutes of ") ||
            lower.contains(" minute of ")
        ) {
            return true
        }
        return false
    }

    fun normalizeInstagramMediaDesc(raw: String): String {
        val cleaned = normalizeWhitespace(raw)
            .replace(IG_AD_PREFIX_REGEX, "")
            .replace(IG_VOLATILE_CLAUSES_REGEX, " ")
            .replace(EMBEDDED_METRIC_REGEX, " ")
            .replace(EMBEDDED_TIMER_REGEX, " ")
            .replace(PUNCT_SPACING_REGEX, " ")
            .trim()
        return cleaned.ifEmpty { normalizeWhitespace(raw) }
    }
}
