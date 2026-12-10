package com.evertrail.doomscroll

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.evertrail.doomscroll.core.worker.FallbackTierHeartbeatWorker
import com.evertrail.doomscroll.core.worker.PermissionHealthWorker
import com.evertrail.doomscroll.core.worker.ReelsEventsPruneWorker
import com.evertrail.doomscroll.core.worker.RemoteDetectorConfigSyncWorker
import com.evertrail.doomscroll.core.worker.RoastMemeSyncWorker
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class DoomScrollApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        PermissionHealthWorker.schedule(this)
        FallbackTierHeartbeatWorker.schedule(this)
        ReelsEventsPruneWorker.schedule(this)
        RemoteDetectorConfigSyncWorker.schedule(this)
        RoastMemeSyncWorker.schedule(this)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channels = listOf(
            NotificationChannel(
                CHANNEL_FOREGROUND,
                getString(R.string.channel_foreground_name),
                NotificationManager.IMPORTANCE_LOW
            ),
            NotificationChannel(
                CHANNEL_FALLBACK_COUNTER,
                getString(R.string.channel_fallback_name),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            },
            NotificationChannel(
                CHANNEL_NUDGES,
                getString(R.string.channel_nudges_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ),
            NotificationChannel(
                CHANNEL_PERMISSION_HEALTH,
                getString(R.string.channel_health_name),
                NotificationManager.IMPORTANCE_HIGH
            )
        )
        manager.createNotificationChannels(channels)
    }

    companion object {
        const val CHANNEL_FOREGROUND = "doomscroll_foreground"
        const val CHANNEL_FALLBACK_COUNTER = "doomscroll_fallback_counter"
        const val CHANNEL_NUDGES = "doomscroll_nudges"
        const val CHANNEL_PERMISSION_HEALTH = "doomscroll_permission_health"
    }
}
