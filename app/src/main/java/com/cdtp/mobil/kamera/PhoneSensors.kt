package com.cdtp.mobil.kamera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Surface
import kotlin.math.sqrt

/** Telefonun duruşu: "yukarı" yönü ve elde hareket edip etmediği. */
class PhoneSensors(context: Context) : SensorEventListener {
    private val manager = context.applicationContext.getSystemService(SensorManager::class.java)
    private val gravity = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyro = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    @Volatile private var filtered: FloatArray? = null
    @Volatile private var movedAt = 0L

    val available: Boolean get() = gravity != null

    fun start() {
        gravity?.let { manager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        gyro?.let { manager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        manager?.unregisterListener(this)
        filtered = null
    }

    val moving: Boolean get() = movedAt != 0L && SystemClock.elapsedRealtime() - movedAt < SETTLE_MS

    /** Kamera eksenlerinde (x sağa, y aşağı, z ileri) yukarı yönü; ölçüm gelmediyse null. */
    fun up(displayRotation: Int): DoubleArray? = filtered?.let { toCamera(it, displayRotation) }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            if (sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) > MOVING_RATE) movedAt = SystemClock.elapsedRealtime()
            return
        }
        val old = filtered
        filtered = if (old == null || moving) v.copyOf(3) else FloatArray(3) { old[it] + (v[it] - old[it]) * SMOOTHING }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        /** rad/s. Tripoddaki titreşimin üstünde, elde gezdirmenin altında. */
        const val MOVING_RATE = 0.12f
        const val SETTLE_MS = 400L
        const val SMOOTHING = 0.05f

        /** Sensör ekseni telefona, kamera ekseni ekrana göredir; ekran dönüşü hesaba katılır. */
        fun toCamera(v: FloatArray, displayRotation: Int): DoubleArray {
            val (right, top) = when (displayRotation) {
                Surface.ROTATION_90 -> -v[1] to v[0]
                Surface.ROTATION_180 -> -v[0] to -v[1]
                Surface.ROTATION_270 -> v[1] to -v[0]
                else -> v[0] to v[1]
            }
            val n = sqrt((v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble()).coerceAtLeast(1e-6)
            return doubleArrayOf(right / n, -top / n, -v[2] / n)
        }
    }
}
