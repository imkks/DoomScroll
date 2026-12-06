package com.evertrail.doomscroll.core.notification

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.evertrail.doomscroll.core.receiver.LockNowNotificationReceiver
import com.evertrail.doomscroll.ui.components.MascotMood

/**
 * Shared mascot artwork, semantic accent colors, and quick-action PendingIntents
 * for high-craft DoomScroll notifications.
 */
object MascotNotificationHelper {

    fun largeIconForMood(context: Context, mood: MascotMood): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
        BitmapFactory.decodeResource(context.resources, mood.drawableRes, opts)
    }.getOrNull()

    fun accentArgb(mood: MascotMood): Int = when (mood) {
        MascotMood.FRESH -> Color.parseColor("#3CF2A4")
        MascotMood.JUDGING -> Color.parseColor("#FFB547")
        MascotMood.MELTING -> Color.parseColor("#FF4D6A")
    }

    fun lockNowPendingIntent(context: Context, minutes: Long = 15L): PendingIntent {
        val intent = Intent(context, LockNowNotificationReceiver::class.java).apply {
            action = LockNowNotificationReceiver.ACTION_LOCK_NOW
            putExtra(LockNowNotificationReceiver.EXTRA_MINUTES, minutes)
        }
        return PendingIntent.getBroadcast(
            context,
            LOCK_NOW_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private const val LOCK_NOW_REQUEST_CODE = 4201
}
