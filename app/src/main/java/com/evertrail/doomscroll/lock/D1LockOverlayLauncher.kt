package com.evertrail.doomscroll.lock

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
import com.evertrail.doomscroll.blocking.MediaSilencer
import com.evertrail.doomscroll.bubble.FloatingBubbleController
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class D1LockOverlayLauncher @Inject constructor(
    private val floatingBubbleController: FloatingBubbleController,
    private val mediaSilencer: MediaSilencer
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

        floatingBubbleController.hide(context)
        mediaSilencer.silenceAndHoldFocus(context)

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

        val canLaunchReliablyFromBackground =
            Settings.canDrawOverlays(context) || ReelsAccessibilityService.isConnected.value

        val started = runCatching {
            context.startActivity(intent)
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to launch D1LockOverlayActivity", err)
        }.getOrDefault(false)

        val fallbackNotified = if (!started || !canLaunchReliablyFromBackground) {
            postLockFallbackNotification(context, intent, scheduleLabel)
        } else {
            false
        }

        if (started || fallbackNotified) {
            D1LockOverlayActivity.markLaunchAttempt()
        }
        return started
    }

    private fun postLockFallbackNotification(
        context: Context,
        launchIntent: Intent,
        scheduleLabel: String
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
            NotificationIds.D1_LOCK_FALLBACK_ALERT,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(
            context,
            DoomScrollApplication.CHANNEL_PERMISSION_HEALTH
        )
            .setSmallIcon(R.drawable.ic_stat_mascot)
            .setContentTitle("$scheduleLabel is active")
            .setContentText("Tap to open lock screen. Grant Display Over Other Apps for instant locking.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        return runCatching {
            manager.notify(NotificationIds.D1_LOCK_FALLBACK_ALERT, notification)
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "D1LockOverlayLauncher"
    }
}
