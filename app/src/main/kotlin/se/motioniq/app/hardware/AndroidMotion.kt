package se.motioniq.app.hardware

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import se.motioniq.core.MotionPort
import se.motioniq.core.MotionRequest
import se.motioniq.core.MotionSample
import kotlin.math.min

/** Accelerometer and proximity sensor. No raw values are saved or logged. */
class AndroidMotion(context: Context) : MotionPort {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val accelerometer: Sensor? = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val wakeUpAccelerometer: Sensor? = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
    private val proximity: Sensor? = manager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val main = Handler(Looper.getMainLooper())

    private var current: MotionRequest? = null
    private var onSample: ((MotionSample) -> Unit)? = null
    private var onProximity: ((Boolean) -> Unit)? = null

    override val hasAccelerometer get() = accelerometer != null
    override val hasWakeUpAccelerometer get() = wakeUpAccelerometer != null
    override val hasProximity get() = proximity != null

    private val motionListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            onSample?.invoke(
                MotionSample(
                    t = event.timestamp / 1_000_000,
                    x = event.values[0].toDouble(),
                    y = event.values[1].toDouble(),
                    z = event.values[2].toDouble(),
                ),
            )
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    private val proximityListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            // Many sensors are binary and report 0 or the maximum value.
            val limit = min(event.sensor.maximumRange, NEAR_CM)
            onProximity?.invoke(event.values[0] < limit)
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    override fun apply(
        request: MotionRequest,
        onSample: (MotionSample) -> Unit,
        onProximity: (Boolean) -> Unit,
    ) {
        this.onSample = onSample
        this.onProximity = onProximity
        val old = current
        current = request

        if (old == null || old.copy(proximity = request.proximity) != request) {
            manager.unregisterListener(motionListener)
            val sensor = if (request.wakeUp) wakeUpAccelerometer ?: accelerometer else accelerometer
            manager.registerListener(
                motionListener,
                sensor,
                1_000_000 / request.rateHz,
                request.batchMs * 1_000,
                main,
            )
        }
        if (request.proximity != (old?.proximity == true)) {
            if (request.proximity) {
                manager.registerListener(proximityListener, proximity, SensorManager.SENSOR_DELAY_NORMAL, main)
            } else {
                manager.unregisterListener(proximityListener)
            }
        }
    }

    override fun stop() {
        manager.unregisterListener(motionListener)
        manager.unregisterListener(proximityListener)
        current = null
        onSample = null
        onProximity = null
    }

    private companion object {
        const val NEAR_CM = 5f
    }
}
