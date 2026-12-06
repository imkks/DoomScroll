package com.evertrail.doomscroll.core.worker

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.evertrail.doomscroll.DoomScrollApplication
import com.evertrail.doomscroll.MainActivity
import com.evertrail.doomscroll.R
import com.evertrail.doomscroll.core.config.NotificationIds
import com.evertrail.doomscroll.core.notification.MascotNotificationHelper
import com.evertrail.doomscroll.ui.components.MascotMood
import com.evertrail.doomscroll.core.data.repository.BlockingRepository
import com.evertrail.doomscroll.core.permission.PermissionChecker
import com.evertrail.doomscroll.core.permission.PermissionSnapshot
import com.evertrail.doomscroll.counter.ReelsAccessibilityService
import com.evertrail.doomscroll.counter.fallback.FallbackTierController
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

enum class PermissionHealthStatus {
    HEALTHY,
    FALLBACK_ONLY,
    NO_TRACKING_PERMISSION
}

object PermissionHealthEvaluator {
    fun evaluate(
        snapshot: PermissionSnapshot,
        accessibilityConnected: Boolean
    ): PermissionHealthStatus = when {
        snapshot.accessibilityEnabled && accessibilityConnected -> PermissionHealthStatus.HEALTHY
        snapshot.usageStatsGranted -> PermissionHealthStatus.FALLBACK_ONLY
        else -> PermissionHealthStatus.NO_TRACKING_PERMISSION
    }
}

/**
 * Periodic worker mirroring PermissionHealthWorker in the decompiled APK.
 * Syncs fallback tier handoff and alerts the user if Accessibility was revoked by the OS.
 */
@HiltWorker
class PermissionHealthWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val permissionChecker: PermissionChecker,
    private val blockingRepository: BlockingRepository,
    private val fallbackTierController: FallbackTierController
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val snapshot = permissionChecker.snapshot()
        val a11yConnected = ReelsAccessibilityService.isConnected.value
        val status = PermissionHealthEvaluator.evaluate(snapshot, a11yConnected)

        fallbackTierController.syncTierState(applicationContext, a11yConnected)

        val blockingEnabled = blockingRepository.getConfig().isBlockEnabled
        if (status == PermissionHealthStatus.NO_TRACKING_PERMISSION ||
            (blockingEnabled && status != PermissionHealthStatus.HEALTHY)
        ) {
            postHealthAlert(status)
        } else {
            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            manager?.cancel(HEALTH_NOTIFICATION_ID)
        }
        return Result.success()
    }

    private fun postHealthAlert(status: PermissionHealthStatus) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            HEALTH_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val message = when (status) {
            PermissionHealthStatus.NO_TRACKING_PERMISSION ->
                "Your shield is completely off. Tap to re-arm it."
            PermissionHealthStatus.FALLBACK_ONLY ->
                "Android paused your shield. Tap to restore full blocking."
            PermissionHealthStatus.HEALTHY -> return
        }

        val notification = NotificationCompat.Builder(
            applicationContext,
            DoomScrollApplication.CHANNEL_PERMISSION_HEALTH
        )
            .setSmallIcon(R.drawable.ic_stat_mascot)
            .setLargeIcon(MascotNotificationHelper.largeIconForMood(applicationContext, MascotMood.MELTING))
            .setColor(MascotNotificationHelper.accentArgb(MascotMood.MELTING))
            .setContentTitle("Your shield is down.")
            .setContentText(message)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        manager.notify(HEALTH_NOTIFICATION_ID, notification)
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "doomscroll_permission_health"
        private const val HEALTH_NOTIFICATION_ID = NotificationIds.PERMISSION_HEALTH

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<PermissionHealthWorker>(
                6L, TimeUnit.HOURS
            ).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
