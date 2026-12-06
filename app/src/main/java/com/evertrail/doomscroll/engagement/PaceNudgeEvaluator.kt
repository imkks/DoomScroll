package com.evertrail.doomscroll.engagement

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.DoomScrollApplication
import com.evertrail.doomscroll.MainActivity
import com.evertrail.doomscroll.R
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.core.notification.MascotNotificationHelper
import com.evertrail.doomscroll.counter.SessionSummary
import com.evertrail.doomscroll.ui.components.MascotMood
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class PaceNudgeDecision(
    val shouldNotify: Boolean,
    val title: String = "",
    val message: String = ""
)

/**
 * Evaluates session reel velocity/length on session end (mirroring jj.f in decompiled code)
 * and posts a sharp, mascot-backed push notification with a one-tap "Lock Now" action.
 */
@Singleton
class PaceNudgeEvaluator @Inject constructor(
    @ApplicationContext private val context: Context
) {
    @Volatile
    private var lastNudgeSentMs: Long = 0L

    fun evaluate(summary: SessionSummary, nowMs: Long = System.currentTimeMillis()): PaceNudgeDecision {
        if (lastNudgeSentMs > 0L && (nowMs - lastNudgeSentMs) < NUDGE_COOLDOWN_MS) {
            return PaceNudgeDecision(shouldNotify = false)
        }

        val isLongBinge = summary.totalReels >= LONG_SESSION_REEL_THRESHOLD
        val isFastPace = summary.totalReels >= FAST_PACE_REEL_THRESHOLD &&
            summary.sessionDurationMs <= FAST_PACE_WINDOW_MS

        if (!isLongBinge && !isFastPace) {
            return PaceNudgeDecision(shouldNotify = false)
        }

        lastNudgeSentMs = nowMs
        val mins = (summary.sessionDurationMs / 60_000L).coerceAtLeast(1L)
        val title = if (isLongBinge) {
            "${summary.totalReels} reels in ${mins}m. Put it down."
        } else {
            "${summary.totalReels} reels in ${mins}m. Close the app."
        }
        val message = "You won't remember any of those tomorrow. Tap Lock Now to stop the spiral."
        return PaceNudgeDecision(shouldNotify = true, title = title, message = message)
    }

    fun evaluateAndNotify(summary: SessionSummary, nowMs: Long = System.currentTimeMillis()): PaceNudgeDecision {
        val decision = evaluate(summary, nowMs)
        if (decision.shouldNotify) {
            val mood = if (summary.totalReels >= LONG_SESSION_REEL_THRESHOLD) {
                MascotMood.MELTING
            } else {
                MascotMood.JUDGING
            }
            postNotification(decision.title, decision.message, mood)
        }
        return decision
    }

    private fun postNotification(title: String, message: String, mood: MascotMood) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            PACE_NUDGE_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, DoomScrollApplication.CHANNEL_NUDGES)
            .setSmallIcon(R.drawable.ic_stat_mascot)
            .setLargeIcon(MascotNotificationHelper.largeIconForMood(context, mood))
            .setColor(MascotNotificationHelper.accentArgb(mood))
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .addAction(
                R.drawable.ic_stat_mascot,
                "Lock Now (15m)",
                MascotNotificationHelper.lockNowPendingIntent(context, 15L)
            )
            .build()
        manager.notify(PACE_NUDGE_NOTIFICATION_ID, notification)
    }

    companion object {
        const val LONG_SESSION_REEL_THRESHOLD = 15
        const val FAST_PACE_REEL_THRESHOLD = 10
        const val FAST_PACE_WINDOW_MS = 10 * 60_000L
        const val NUDGE_COOLDOWN_MS = 30 * 60_000L
        private const val PACE_NUDGE_NOTIFICATION_ID = NotificationIds.PACE_NUDGE
    }
}
