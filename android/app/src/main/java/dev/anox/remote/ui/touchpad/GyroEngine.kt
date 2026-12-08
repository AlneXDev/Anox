package dev.anox.remote.ui.touchpad

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sign

/**
 * Calibrated air-mouse / gyro steering.
 *
 * Estimates rest bias automatically on startup or manual calibration, applies a firm
 * deadzone so resting on a desk never drifts the cursor, and uses a subtle quadratic curve
 * so slow aim stays steady while fast wrist turns cover multi-monitor widths.
 */
class GyroEngine(
    context: Context,
    private val onMove: (Float, Float) -> Unit,
) : SensorEventListener {

    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    val available: Boolean get() = sensor != null

    @Volatile var sensitivity: Float = 1.0f

    private var biasZ = 0f
    private var biasX = 0f
    private var calibratingSamples = CALIBRATE_SAMPLES
    private var accumZ = 0f
    private var accumX = 0f
    private var running = false

    fun start() {
        val mgr = manager ?: return
        val s = sensor ?: return
        if (running) return
        recalibrate()
        running = mgr.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!running) return
        running = false
        manager?.unregisterListener(this)
    }

    fun recalibrate() {
        calibratingSamples = CALIBRATE_SAMPLES
        accumZ = 0f
        accumX = 0f
    }

    override fun onSensorChanged(event: SensorEvent) {
        val rawX = event.values.getOrElse(0) { 0f }
        val rawZ = event.values.getOrElse(2) { 0f }

        if (calibratingSamples > 0) {
            accumX += rawX
            accumZ += rawZ
            calibratingSamples--
            if (calibratingSamples == 0) {
                biasX = accumX / CALIBRATE_SAMPLES
                biasZ = accumZ / CALIBRATE_SAMPLES
            }
            return
        }

        val yaw = -(rawZ - biasZ)
        val pitch = -(rawX - biasX)

        val dx = curve(yaw) * BASE_GAIN * sensitivity
        val dy = curve(pitch) * BASE_GAIN * sensitivity
        if (dx != 0f || dy != 0f) {
            onMove(dx, dy)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun curve(rate: Float): Float {
        val mag = abs(rate)
        if (mag <= DEADZONE_RAD_S) return 0f
        val effective = mag - DEADZONE_RAD_S
        return sign(rate) * (effective + 0.45f * effective * effective)
    }

    private companion object {
        const val CALIBRATE_SAMPLES = 20
        const val DEADZONE_RAD_S = 0.045f
        const val BASE_GAIN = 16f
    }
}
