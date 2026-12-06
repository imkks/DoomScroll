package com.evertrail.doomscroll.blocking

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Safely launches BlockReelsOverlayActivity with launch-loop debouncing, media pause,
 * and floating bubble hide.
 */
@Singleton
class BlockOverlayLauncher @Inject constructor(
    private val floatingBubbleController: FloatingBubbleController
) {
    fun launch(
        context: Context,
        sourceAppId: String,
        decision: BlockDecision
    ): Boolean {
        if (BlockReelsOverlayActivity.isOverlayActiveOrRecentlyLaunched()) {
            return false
        }

        BlockReelsOverlayActivity.markLaunchAttempt()
        floatingBubbleController.hide(context)
        pauseBackgroundMedia(context)

        val intent = Intent(context, BlockReelsOverlayActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(BlockReelsOverlayActivity.EXTRA_SOURCE_APP_ID, sourceAppId)
            putExtra(BlockReelsOverlayActivity.EXTRA_DECISION, decision.name)
        }

        return runCatching {
            context.startActivity(intent)
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to launch BlockReelsOverlayActivity", err)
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
        private const val TAG = "BlockOverlayLauncher"
    }
}
