package com.evertrail.doomscroll.blocking.challenge

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Android SensorManager bridge feeding real hardware sensor readings into ChallengeProgressEvaluator.
 */
class SensorChallengeTracker(
    context: Context,
    private val challenge: UnlockChallenge,
    private val evaluator: ChallengeProgressEvaluator,
    private val onProgress: (ChallengeProgress) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var activeSensor: Sensor? = null

    fun start(): Boolean {
        val manager = sensorManager ?: return false
        val sensorType = when (challenge) {
            UnlockChallenge.PHONE_JAIL -> Sensor.TYPE_ACCELEROMETER
            UnlockChallenge.FOREHEAD_SCAN -> Sensor.TYPE_PROXIMITY
            UnlockChallenge.WALK_STEPS -> Sensor.TYPE_STEP_DETECTOR
            UnlockChallenge.JUMP_COUNT -> Sensor.TYPE_LINEAR_ACCELERATION
            else -> return false
        }
        val sensor = manager.getDefaultSensor(sensorType)
            ?: if (challenge == UnlockChallenge.WALK_STEPS) {
                manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            } else {
                null
            }
            ?: return false

        activeSensor = sensor
        return manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        activeSensor = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = System.currentTimeMillis()
        val progress = when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> evaluator.onAccelerometerZ(event.values[2], now)
            Sensor.TYPE_PROXIMITY -> evaluator.onProximity(
                distanceCm = event.values[0],
                maxRangeCm = activeSensor?.maximumRange ?: 5f,
                nowMs = now
            )
            Sensor.TYPE_STEP_DETECTOR -> evaluator.onStepDetected(now)
            Sensor.TYPE_STEP_COUNTER -> evaluator.onStepCounterTotal(event.values[0], now)
            Sensor.TYPE_LINEAR_ACCELERATION -> evaluator.onLinearAccelY(event.values[1], now)
            else -> return
        }
        onProgress(progress)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
