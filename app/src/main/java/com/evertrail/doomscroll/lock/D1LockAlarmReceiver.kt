package com.evertrail.doomscroll.lock

import android.Manifest
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.DoomScrollApplication
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Triggered at D1 lock schedule start/end boundaries to refresh widgets, notify state,
 * and schedule the next upcoming boundary alarm.
 */
@AndroidEntryPoint
class D1LockAlarmReceiver : BroadcastReceiver() {

    @Inject
    lateinit var d1LockController: D1LockController

    @Inject
    lateinit var alarmScheduler: D1LockAlarmScheduler

    @Inject
    lateinit var widgetUpdater: WidgetUpdater

    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val decision = d1LockController.checkLock()
                updateLockNotification(context, decision)
                widgetUpdater.refreshNow()
                alarmScheduler.rescheduleNextBoundary()
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun updateLockNotification(context: Context, decision: D1LockDecision) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (decision !is D1LockDecision.Locked) {
            manager.cancel(LOCK_NOTIFICATION_ID)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val endFormatted = D1LockController.formatMinutes(decision.schedule.endMinuteOfDay)
        val notification = NotificationCompat.Builder(context, DoomScrollApplication.CHANNEL_NUDGES)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("${decision.schedule.label} Active")
            .setContentText("Short-form reels are locked until $endFormatted.")
            .setOngoing(true)
            .build()
        manager.notify(LOCK_NOTIFICATION_ID, notification)
    }

    companion object {
        const val ACTION_LOCK_BOUNDARY = "com.evertrail.doomscroll.lock.ACTION_LOCK_BOUNDARY"
        private const val LOCK_NOTIFICATION_ID = NotificationIds.D1_LOCK_STATUS
    }
}
