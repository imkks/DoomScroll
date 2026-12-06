package com.evertrail.doomscroll.counter.fallback

import android.media.AudioAttributes
import android.media.AudioPlaybackConfiguration
import android.os.Build

/**
 * Extracts active unmuted media playback player IDs (`piid`) from AudioPlaybackConfiguration,
 * mirroring FallbackReelsCounterService.n() in the decompiled APK.
 */
object AudioPlaybackReelExtractor {
    private val PIID_REGEX = Regex("piid:(\\d+)")
    private val MUTED_STATE_REGEX = Regex("mutedState:([^\\s]+)")

    fun extractUnmutedPiids(configs: List<AudioPlaybackConfiguration>): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
        return configs.mapNotNull { config ->
            extractUnmutedPiidFromString(
                usage = config.audioAttributes.usage,
                configString = config.toString()
            )
        }
    }

    fun extractUnmutedPiidFromString(usage: Int, configString: String): String? {
        if (usage != AudioAttributes.USAGE_MEDIA) return null
        val piid = PIID_REGEX.find(configString)?.groupValues?.getOrNull(1) ?: return null
        val mutedState = MUTED_STATE_REGEX.find(configString)?.groupValues?.getOrNull(1)
        return if (mutedState == null || mutedState == "none") piid else null
    }
}
