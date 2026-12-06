package com.evertrail.doomscroll.core.receiver

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.evertrail.doomscroll.blocking.BlockEngine
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Handles the one-tap "Lock Now" action directly from DoomScroll pace nudge notifications.
 */
@AndroidEntryPoint
class LockNowNotificationReceiver : BroadcastReceiver() {

    @Inject
    lateinit var blockEngine: BlockEngine

    @Inject
    lateinit var widgetUpdater: WidgetUpdater

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_LOCK_NOW) return
        val minutes = intent.getLongExtra(EXTRA_MINUTES, 15L).coerceIn(5L, 240L)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                blockEngine.activateHardBlock(minutes * 60_000L)
                widgetUpdater.refreshNow()
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.cancel(NotificationIds.PACE_NUDGE)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_LOCK_NOW = "com.evertrail.doomscroll.action.LOCK_NOW"
        const val EXTRA_MINUTES = "extra_lock_minutes"
    }
}
