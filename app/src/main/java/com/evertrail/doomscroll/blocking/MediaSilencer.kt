package com.evertrail.doomscroll.blocking

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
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
    private var pendingReleaseRunnable: Runnable? = null

    fun silenceAndHoldFocus(context: Context) {
        val appContext = context.applicationContext ?: context
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        synchronized(lock) {
            cancelPendingReleaseLocked()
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
        val appContext = context.applicationContext ?: context
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        synchronized(lock) {
            cancelPendingReleaseLocked()
            val req = activeFocusRequest ?: return
            runCatching { audio.abandonAudioFocusRequest(req) }
            activeFocusRequest = null
        }
    }

    /**
     * Releases AudioFocus after a short grace window so the target app finishes transitioning
     * to background/Home before focus returns, preventing PiP or audio flicker on exit.
     */
    fun releaseFocusDelayed(context: Context, delayMs: Long = EXIT_FOCUS_HOLD_MS) {
        val appContext = context.applicationContext ?: context
        val handler = runCatching { Handler(Looper.getMainLooper()) }.getOrNull()
        if (handler == null) {
            releaseFocus(appContext)
            return
        }
        synchronized(lock) {
            if (activeFocusRequest == null) return
            cancelPendingReleaseLocked()
            val runnable = Runnable { releaseFocus(appContext) }
            pendingReleaseRunnable = runnable
            handler.postDelayed(runnable, delayMs)
        }
    }

    private fun cancelPendingReleaseLocked() {
        val runnable = pendingReleaseRunnable ?: return
        pendingReleaseRunnable = null
        runCatching { Handler(Looper.getMainLooper()).removeCallbacks(runnable) }
    }

    companion object {
        const val EXIT_FOCUS_HOLD_MS = 800L
    }
}
