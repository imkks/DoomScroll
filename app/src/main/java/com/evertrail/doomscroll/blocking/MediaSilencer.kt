package com.evertrail.doomscroll.blocking

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.view.KeyEvent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Aggressively pauses and silences background short-form video playback (YouTube Shorts,
 * Instagram Reels, TikTok, and mobile browser <video> elements) by combining:
 * 1. Transient exclusive AudioFocus (AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE) — synchronously
 *    forces YouTube & HTML5 browser players to pause BEFORE onUserLeaveHint(), preventing
 *    YouTube from shrinking into a floating Picture-in-Picture (PiP) mini-window.
 * 2. Media key PAUSE dispatch for players that ignore focus loss alone.
 */
@Singleton
class MediaSilencer @Inject constructor() {

    private val lock = Any()
    private var activeFocusRequest: AudioFocusRequest? = null

    fun silenceAndHoldFocus(context: Context) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        synchronized(lock) {
            if (activeFocusRequest == null) {
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(attributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener { /* Hold focus until overlay closes */ }
                    .build()
                runCatching {
                    audio.requestAudioFocus(request)
                    activeFocusRequest = request
                }
            }
        }

        runCatching {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
    }

    fun releaseFocus(context: Context) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        synchronized(lock) {
            val req = activeFocusRequest ?: return
            runCatching { audio.abandonAudioFocusRequest(req) }
            activeFocusRequest = null
        }
    }
}
