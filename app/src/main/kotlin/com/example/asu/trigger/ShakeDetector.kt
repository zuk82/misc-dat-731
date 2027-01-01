package com.example.asu.trigger

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.example.asu.core.DiagnosticLog as Log
import java.util.ArrayDeque

/** Pure 3-shake sequence detector, measured as acceleration magnitude minus gravity. */
internal class ShakeSequenceTracker(
    val threshold: Float = DEFAULT_THRESHOLD,
    private val requiredShakes: Int = DEFAULT_REQUIRED_SHAKES,
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS
) {
    private val shakeTimes = ArrayDeque<Long>()
    private var lastShakeAt: Long? = null
    private var lastTriggerAt: Long? = null

    init {
        require(threshold > 0f)
        require(requiredShakes >= 2)
        require(windowMs > 0L && debounceMs >= 0L && cooldownMs >= 0L)
    }

    fun add(gForce: Float, nowMs: Long): Boolean {
        if (!gForce.isFinite() || nowMs < 0L || gForce <= threshold) return false
        val triggeredAt = lastTriggerAt
        if (triggeredAt != null && nowMs >= triggeredAt && nowMs - triggeredAt < cooldownMs) return false

        val previousShake = lastShakeAt
        if (previousShake != null && nowMs >= previousShake && nowMs - previousShake < debounceMs) return false
        if (previousShake != null && nowMs < previousShake) {
            shakeTimes.clear()
            lastTriggerAt = null
        }

        lastShakeAt = nowMs
        shakeTimes.addLast(nowMs)
        while (shakeTimes.isNotEmpty() && nowMs - shakeTimes.first > windowMs) {
            shakeTimes.removeFirst()
        }
        if (shakeTimes.size < requiredShakes) return false
        shakeTimes.clear()
        lastTriggerAt = nowMs
        return true
    }

    fun reset() {
        shakeTimes.clear()
        lastShakeAt = null
        lastTriggerAt = null
    }

    companion object {
        // Preserve the original 2-second triple-shake gesture window.
        const val DEFAULT_THRESHOLD = 11.0f
        const val DEFAULT_REQUIRED_SHAKES = 3
        const val DEFAULT_WINDOW_MS = 2_000L
        const val DEFAULT_DEBOUNCE_MS = 300L
        const val DEFAULT_COOLDOWN_MS = 1_500L
    }
}

/** Listens to the accelerometer and launches aSu after three deliberate shakes. */
class ShakeDetector(private val onShake: () -> Unit) : SensorEventListener {
    val threshold = ShakeSequenceTracker.DEFAULT_THRESHOLD
    val requiredShakes = ShakeSequenceTracker.DEFAULT_REQUIRED_SHAKES
    val windowMs = ShakeSequenceTracker.DEFAULT_WINDOW_MS
    val debounceMs = ShakeSequenceTracker.DEFAULT_DEBOUNCE_MS
    val cooldownAfterTriggerMs = ShakeSequenceTracker.DEFAULT_COOLDOWN_MS

    private val tracker = ShakeSequenceTracker(threshold, requiredShakes, windowMs, debounceMs, cooldownAfterTriggerMs)
    private var lastLog = 0L
    @Volatile private var registered = false
    private var registeredManager: SensorManager? = null

    @Synchronized fun start(context: Context) {
        if (registered) {
            Log.i(TAG, "already registered")
            return
        }
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: run {
            Log.w(TAG, "SensorManager tidak tersedia")
            return
        }
        val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: run {
            Log.w(TAG, "Accelerometer tidak tersedia pada perangkat")
            return
        }
        registeredManager?.let { old ->
            try { old.unregisterListener(this) } catch (_: Exception) { return }
            registeredManager = null
        }
        registered = try {
            sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
        } catch (error: Exception) {
            Log.w(TAG, "Pendaftaran listener accelerometer gagal", error)
            false
        }
        tracker.reset()
        if (registered) registeredManager = sensorManager
        if (registered) Log.i(TAG, "shake detector STARTED threshold=$threshold")
        else Log.w(TAG, "shake detector gagal didaftarkan")
    }

    @Synchronized fun stop(@Suppress("UNUSED_PARAMETER") context: Context) {
        registered = false
        registeredManager?.let { manager ->
            try {
                manager.unregisterListener(this)
                registeredManager = null
            } catch (error: Exception) {
                Log.w(TAG, "Unregister shake detector gagal", error)
            }
        }
        tracker.reset()
        Log.i(TAG, "shake detector STOPPED")
    }

    fun isRunning(): Boolean = registered

    @Synchronized override fun onSensorChanged(event: SensorEvent) {
        if (!registered || event.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        if (event.values.size < 3) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val magnitude = Math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()
        val gForce = magnitude - SensorManager.GRAVITY_EARTH
        val now = SystemClock.elapsedRealtime()
        if (now - lastLog > 1_000L && gForce > 4f) {
            Log.i(TAG, "motion g=${"%.1f".format(gForce)}")
            lastLog = now
        }
        processGForce(gForce, now)
    }

    fun processGForce(gForce: Float, now: Long = SystemClock.elapsedRealtime()): Boolean {
        val triggered = tracker.add(gForce, now)
        if (triggered) {
            Log.i(TAG, "SHAKE TRIGGER (3x)")
            onShake()
        }
        return triggered
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val TAG = "aSuShake"
    }
}
