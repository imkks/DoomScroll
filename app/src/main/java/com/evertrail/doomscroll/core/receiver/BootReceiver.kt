package com.evertrail.doomscroll.core.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.evertrail.doomscroll.core.worker.FallbackTierHeartbeatWorker
import com.evertrail.doomscroll.counter.fallback.FallbackTierController
import com.evertrail.doomscroll.lock.D1LockAlarmScheduler
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Restores scheduled D1 lock alarms, fallback counter tier, and widgets after device reboot.
 */
@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {

    @Inject
    lateinit var d1LockAlarmScheduler: D1LockAlarmScheduler

    @Inject
    lateinit var fallbackTierController: FallbackTierController

    @Inject
    lateinit var widgetUpdater: WidgetUpdater

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                d1LockAlarmScheduler.rescheduleNextBoundary()
                FallbackTierHeartbeatWorker.schedule(context)
                fallbackTierController.syncTierState(context)
                widgetUpdater.refreshNow()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
