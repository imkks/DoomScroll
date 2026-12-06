package com.evertrail.doomscroll.blocking.challenge

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.core.content.ContextCompat
import com.evertrail.doomscroll.blocking.nfc.NfcHardwareState
import com.evertrail.doomscroll.core.data.prefs.AppPreferences
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

data class DeviceChallengeCapabilities(
    val hasAccelerometer: Boolean,
    val hasProximity: Boolean,
    val hasStepSensor: Boolean,
    val hasLinearAcceleration: Boolean,
    val nfcReady: Boolean,
    val nfcPreferred: Boolean
) {
    companion object {
        fun inspect(
            context: Context,
            nfcState: NfcHardwareState,
            nfcPreferred: Boolean
        ): DeviceChallengeCapabilities {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val hasActivityPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
            val hasStepHw = sm?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null ||
                sm?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

            return DeviceChallengeCapabilities(
                hasAccelerometer = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null,
                hasProximity = sm?.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null,
                hasStepSensor = hasStepHw && hasActivityPerm,
                hasLinearAcceleration = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null,
                nfcReady = nfcState == NfcHardwareState.READY,
                nfcPreferred = nfcPreferred
            )
        }
    }
}

/**
 * Zero-decision unlock challenge assigner (Hick's Law):
 * - Filters strictly to sensors actually available & permitted on this device.
 * - Excludes NFC from the random pool unless the user explicitly enabled NFC in Settings.
 * - Excludes noisy active movement challenges (Walk Steps / Jumps) during quiet hours (10 PM - 7 AM).
 * - Avoids repeating the previously assigned challenge so friction stays genuinely pattern-interrupting.
 */
@Singleton
class UnlockChallengeSelector @Inject constructor(
    private val appPreferences: AppPreferences
) {

    fun eligiblePhysicalChallenges(
        capabilities: DeviceChallengeCapabilities,
        hourOfDay: Int = LocalTime.now().hour
    ): List<UnlockChallenge> {
        val quietHours = isQuietHours(hourOfDay)
        val pool = mutableListOf(
            UnlockChallenge.THUMB_DETOX,
            UnlockChallenge.SCROLL
        )
        if (capabilities.hasAccelerometer) {
            pool.add(UnlockChallenge.PHONE_JAIL)
        }
        if (capabilities.hasProximity) {
            pool.add(UnlockChallenge.FOREHEAD_SCAN)
        }
        if (!quietHours && capabilities.hasStepSensor) {
            pool.add(UnlockChallenge.WALK_STEPS)
        }
        if (!quietHours && capabilities.hasLinearAcceleration) {
            pool.add(UnlockChallenge.JUMP_COUNT)
        }
        return pool
    }

    fun pickInitial(
        capabilities: DeviceChallengeCapabilities,
        hourOfDay: Int = LocalTime.now().hour,
        random: Random = Random.Default
    ): UnlockChallenge {
        if (capabilities.nfcPreferred && capabilities.nfcReady) {
            appPreferences.lastUnlockChallengeKey = UnlockChallenge.NFC.key
            return UnlockChallenge.NFC
        }

        val pool = eligiblePhysicalChallenges(capabilities, hourOfDay)
        val lastKey = appPreferences.lastUnlockChallengeKey
        val freshPool = pool.filter { it.key != lastKey }.ifEmpty { pool }
        val chosen = freshPool[random.nextInt(freshPool.size)]
        appPreferences.lastUnlockChallengeKey = chosen.key
        return chosen
    }

    fun pickAlternative(
        current: UnlockChallenge,
        capabilities: DeviceChallengeCapabilities,
        hourOfDay: Int = LocalTime.now().hour,
        random: Random = Random.Default
    ): UnlockChallenge {
        val pool = eligiblePhysicalChallenges(capabilities, hourOfDay)
        val candidates = pool.filter { it != current }.ifEmpty { listOf(UnlockChallenge.THUMB_DETOX) }
        val chosen = candidates[random.nextInt(candidates.size)]
        appPreferences.lastUnlockChallengeKey = chosen.key
        return chosen
    }

    companion object {
        fun isQuietHours(hourOfDay: Int): Boolean = hourOfDay >= 22 || hourOfDay < 7
    }
}
