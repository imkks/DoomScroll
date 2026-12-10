package com.evertrail.doomscroll.counter.fallback

import android.media.AudioAttributes
import android.media.AudioPlaybackConfiguration
import android.os.Build
import java.util.Locale

data class ParsedPlaybackConfig(
    val piid: String,
    val uid: Int?,
    val state: String?,
    val isStarted: Boolean,
    val isUnmuted: Boolean
)

data class PlaybackInspectionResult(
    val unmutedStartedPiids: Set<String>,
    val pausedTargetPiids: Set<String>,
    val anyTargetMediaStarted: Boolean
)

/**
 * Extracts active unmuted media playback player IDs (`piid`) from AudioPlaybackConfiguration,
 * verifying playback state (`state:started`) and owning client UID (`u/pid:<uid>/<pid>`)
 * when exposed in the platform string representation.
 */
object AudioPlaybackReelExtractor {
    private val PIID_REGEX = Regex("piid:(\\d+)")
    private val MUTED_STATE_REGEX = Regex("mutedState:([^\\s]+)")
    private val PLAYER_STATE_REGEX = Regex("\\bstate:([a-zA-Z0-9_]+)")
    private val UID_PID_REGEX = Regex("\\bu/pid:(\\d+)/\\d+")

    fun extractUnmutedPiids(
        configs: List<AudioPlaybackConfiguration>,
        targetUid: Int? = null
    ): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        return configs.mapNotNull { config ->
            extractUnmutedPiidFromString(
                usage = config.audioAttributes.usage,
                configString = config.toString(),
                targetUid = targetUid
            )
        }
    }

    fun inspectPlayback(
        configs: List<AudioPlaybackConfiguration>,
        targetUid: Int? = null
    ): PlaybackInspectionResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return PlaybackInspectionResult(emptySet(), emptySet(), anyTargetMediaStarted = false)
        }
        return inspectPlaybackSamples(
            samples = configs.map { it.audioAttributes.usage to it.toString() },
            targetUid = targetUid
        )
    }

    fun inspectPlaybackSamples(
        samples: List<Pair<Int, String>>,
        targetUid: Int? = null
    ): PlaybackInspectionResult {
        val unmutedStarted = LinkedHashSet<String>()
        val paused = LinkedHashSet<String>()
        var anyTargetMediaStarted = false

        for ((usage, raw) in samples) {
            val parsed = parseConfigFromString(usage, raw) ?: continue
            val ownerMatches = targetUid == null || parsed.uid == null || parsed.uid == targetUid
            if (!ownerMatches) continue

            if (parsed.state == "paused") {
                paused.add(parsed.piid)
            }
            if (parsed.isStarted) {
                anyTargetMediaStarted = true
                if (parsed.isUnmuted) {
                    unmutedStarted.add(parsed.piid)
                }
            }
        }
        return PlaybackInspectionResult(
            unmutedStartedPiids = unmutedStarted,
            pausedTargetPiids = paused,
            anyTargetMediaStarted = anyTargetMediaStarted
        )
    }

    fun extractUnmutedPiidFromString(
        usage: Int,
        configString: String,
        targetUid: Int? = null
    ): String? {
        val parsed = parseConfigFromString(usage, configString) ?: return null
        val ownerMatches = targetUid == null || parsed.uid == null || parsed.uid == targetUid
        return if (ownerMatches && parsed.isStarted && parsed.isUnmuted) parsed.piid else null
    }

    private val COUNTABLE_MUTED_STATES = setOf("none", "streamvolume", "streammute")

    internal fun parseConfigFromString(usage: Int, configString: String): ParsedPlaybackConfig? {
        if (usage != AudioAttributes.USAGE_MEDIA) return null
        val piid = PIID_REGEX.find(configString)?.groupValues?.getOrNull(1) ?: return null
        val state = PLAYER_STATE_REGEX.find(configString)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
        val isStarted = state == null || state == "started"
        val uid = UID_PID_REGEX.find(configString)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val mutedState = MUTED_STATE_REGEX.find(configString)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)
        // Treat device/stream volume muted (streamVolume/streamMute) as active user-watched playback,
        // while still rejecting app-internal/preload mutes like clientVolume and appOps.
        val isUnmuted = mutedState == null || mutedState in COUNTABLE_MUTED_STATES
        return ParsedPlaybackConfig(
            piid = piid,
            uid = uid,
            state = state,
            isStarted = isStarted,
            isUnmuted = isUnmuted
        )
    }
}
