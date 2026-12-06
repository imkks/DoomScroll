package com.evertrail.doomscroll.lock

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.util.Log
import android.view.KeyEvent
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class D1LockOverlayLauncher @Inject constructor(
    private val floatingBubbleController: FloatingBubbleController
) {
    fun launch(
        context: Context,
        sourceAppId: String,
        scheduleLabel: String,
        endMinuteOfDay: Int,
        scheduleId: Long
    ): Boolean {
        if (D1LockOverlayActivity.isOverlayActiveOrRecentlyLaunched()) {
            return false
        }

        D1LockOverlayActivity.markLaunchAttempt()
        floatingBubbleController.hide(context)
        pauseBackgroundMedia(context)

        val intent = Intent(context, D1LockOverlayActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(D1LockOverlayActivity.EXTRA_SOURCE_APP_ID, sourceAppId)
            putExtra(D1LockOverlayActivity.EXTRA_SCHEDULE_LABEL, scheduleLabel)
            putExtra(D1LockOverlayActivity.EXTRA_END_MINUTE, endMinuteOfDay)
            putExtra(D1LockOverlayActivity.EXTRA_SCHEDULE_ID, scheduleId)
        }

        return runCatching {
            context.startActivity(intent)
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to launch D1LockOverlayActivity", err)
        }.getOrDefault(false)
    }

    private fun pauseBackgroundMedia(context: Context) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
        }
    }

    companion object {
        private const val TAG = "D1LockOverlayLauncher"
    }
}
