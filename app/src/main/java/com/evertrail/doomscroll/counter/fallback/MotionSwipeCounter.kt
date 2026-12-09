package com.evertrail.doomscroll.counter.fallback

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Gyroscope swipe motion detector mirroring mf.b in the decompiled APK.
 *
 * Thresholds verified from mf/b.java:
 * - Rotational speed magnitude >= 0.25 rad/s
 * - 1500ms debounce between accepted spikes
 * - Rolling 8000ms window; > 4 spikes indicates handling/walking noise -> ignored
 */
class MotionSwipeCounter(
    private val context: Context? = null,
    private val magnitudeThreshold: Double = MAGNITUDE_THRESHOLD,
    private val debounceMs: Long = DEBOUNCE_MS,
    private val burstWindowMs: Long = BURST_WINDOW_MS,
    private val maxSpikesInWindow: Int = MAX_SPIKES_IN_WINDOW,
    private val onSwipeDetected: ((Long) -> Unit)? = null
) : SensorEventListener {

    private val recentSpikes = ArrayDeque<Long>()

    @Volatile
    var lastSpikeMs: Long = 0L
        private set

    private var registered = false

    fun start(): Boolean {
        val ctx = context ?: return false
        if (registered) return true
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return false
        registered = sm.registerListener(this, gyro, SensorManager.SENSOR_DELAY_NORMAL)
        return registered
    }

    fun stop() {
        val ctx = context ?: return
        if (!registered) return
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        sm?.unregisterListener(this)
        registered = false
        recentSpikes.clear()
    }

    fun onGyroSample(x: Float, y: Float, z: Float, nowMs: Long): Boolean {
        val magnitude = sqrt((x * x + y * y + z * z).toDouble())
        if (magnitude < magnitudeThreshold) return false
        if (lastSpikeMs > 0L && (nowMs - lastSpikeMs) < debounceMs) return false

        lastSpikeMs = nowMs
        recentSpikes.addLast(nowMs)
        while (recentSpikes.isNotEmpty() && (nowMs - recentSpikes.first()) > burstWindowMs) {
            recentSpikes.removeFirst()
        }

        if (recentSpikes.size > maxSpikesInWindow) {
            // Handling / walking noise burst -> ignore
            return false
        }

        onSwipeDetected?.invoke(nowMs)
        return true
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_GYROSCOPE || event.values.size < 3) return
        onGyroSample(event.values[0], event.values[1], event.values[2], System.currentTimeMillis())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        const val MAGNITUDE_THRESHOLD = 0.25
        const val DEBOUNCE_MS = 1_500L
        const val BURST_WINDOW_MS = 8_000L
        const val MAX_SPIKES_IN_WINDOW = 4
    }
}
