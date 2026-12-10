package com.evertrail.doomscroll.blocking

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.DoomScrollApplication
import com.evertrail.doomscroll.R
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Safely launches BlockReelsOverlayActivity with launch-loop debouncing, exclusive audio focus
 * silencing (preventing YouTube PiP playback), floating bubble hide, and a high-priority
 * notification fallback when background activity launch lacks SYSTEM_ALERT_WINDOW / Accessibility.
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

        val canLaunchReliablyFromBackground =
            Settings.canDrawOverlays(context) || ReelsAccessibilityService.isConnected.value

        val started = runCatching {
            context.startActivity(intent)
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to launch BlockReelsOverlayActivity", err)
        }.getOrDefault(false)

        val fallbackNotified = if (!started || !canLaunchReliablyFromBackground) {
            postBlockFallbackNotification(context, intent, decision)
        } else {
            false
        }

        if (started || fallbackNotified) {
            BlockReelsOverlayActivity.markLaunchAttempt()
        }
        return started
    }

    private fun postBlockFallbackNotification(
        context: Context,
        launchIntent: Intent,
        decision: BlockDecision
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val pendingIntent = PendingIntent.getActivity(
            context,
            NotificationIds.BLOCK_FALLBACK_ALERT,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = when (decision) {
            BlockDecision.SHOW_REELS_EXHAUSTED -> "Reel limit reached"
            BlockDecision.SHOW_BLOCK_ACTIVE -> "Reels shield active"
            BlockDecision.D1_LOCKED -> "Scheduled lock active"
            BlockDecision.D1_PAUSE -> "Pause before reels"
        }
        val notification = NotificationCompat.Builder(
            context,
            DoomScrollApplication.CHANNEL_PERMISSION_HEALTH
        )
            .setSmallIcon(R.drawable.ic_stat_mascot)
            .setContentTitle(title)
            .setContentText("Tap to open block screen. Grant Display Over Other Apps for instant blocking.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        return runCatching {
            manager.notify(NotificationIds.BLOCK_FALLBACK_ALERT, notification)
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "BlockOverlayLauncher"
    }
}
