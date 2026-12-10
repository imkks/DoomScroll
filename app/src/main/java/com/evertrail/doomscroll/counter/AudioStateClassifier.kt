package com.evertrail.doomscroll.counter

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class AudioState {
    SOUND_ON,
    VOLUME_ZERO,
    IN_APP_MUTED
}

interface AudioStateProvider {
    fun currentAudioState(): AudioState
}

/**
 * Classifies current media playback audio state mirroring dm.b / dm.a in the decompiled APK.
 */
@Singleton
class AudioStateClassifier @Inject constructor(
    @ApplicationContext context: Context
) : AudioStateProvider {

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    override fun currentAudioState(): AudioState {
        val manager = audioManager ?: return AudioState.IN_APP_MUTED
        if (manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
            return AudioState.VOLUME_ZERO
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return if (manager.isMusicActive) AudioState.SOUND_ON else AudioState.IN_APP_MUTED
        }
        val activeMedia = manager.activePlaybackConfigurations.filter { config ->
            config.audioAttributes.usage == AudioAttributes.USAGE_MEDIA
        }
        if (activeMedia.isEmpty()) return AudioState.IN_APP_MUTED

        val anyUnmuted = activeMedia.any { config ->
            val mutedState = MUTED_STATE_REGEX.find(config.toString())?.groupValues?.getOrNull(1)
            mutedState == null || mutedState.lowercase(Locale.US) in COUNTABLE_MUTED_STATES
        }
        return if (anyUnmuted) AudioState.SOUND_ON else AudioState.IN_APP_MUTED
    }

    companion object {
        private val MUTED_STATE_REGEX = Regex("mutedState:([^\\s]+)")
        private val COUNTABLE_MUTED_STATES = setOf("none", "streamvolume", "streammute")
    }
}
