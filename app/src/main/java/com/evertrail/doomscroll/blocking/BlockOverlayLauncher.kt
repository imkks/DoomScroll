package com.evertrail.doomscroll.blocking

import android.content.Context
import android.content.Intent
import android.util.Log
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Safely launches BlockReelsOverlayActivity with launch-loop debouncing, exclusive audio focus
 * silencing (preventing YouTube PiP playback), and floating bubble hide.
 */
@Singleton
class BlockOverlayLauncher @Inject constructor(
    private val floatingBubbleController: FloatingBubbleController,
    private val mediaSilencer: MediaSilencer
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
        mediaSilencer.silenceAndHoldFocus(context)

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

    companion object {
        private const val TAG = "BlockOverlayLauncher"
    }
}
