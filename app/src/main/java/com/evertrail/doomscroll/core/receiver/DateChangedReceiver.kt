package com.evertrail.doomscroll.core.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.evertrail.doomscroll.core.data.repository.ReelsRepository
import com.evertrail.doomscroll.widget.WidgetUpdater
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Refreshes UI date streams and widgets when the local calendar day, time, or timezone changes.
 */
@AndroidEntryPoint
class DateChangedReceiver : BroadcastReceiver() {

    @Inject
    lateinit var reelsRepository: ReelsRepository

    @Inject
    lateinit var widgetUpdater: WidgetUpdater

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_DATE_CHANGED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_TIMEZONE_CHANGED
        ) {
            return
        }

        reelsRepository.refreshCurrentDate()
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                widgetUpdater.refreshNow()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
