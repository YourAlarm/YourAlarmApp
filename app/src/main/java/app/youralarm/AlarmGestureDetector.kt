package app.youralarm

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Helper class to detect shake and flip gestures during an alarm.
 */
class AlarmGestureDetector(
    private val context: Context,
    private val onGesture: (String) -> Unit
) : SensorEventListener {

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var lastShakeTime = 0L
    private var shakeCount = 0
    private var requiredShakes = 3
    private var shakeAction = "none"
    private var flipAction = "none"
    
    private var lastFlipTime = 0L
    private var deviceWasNotFaceDown = false
    private var deviceWasNotFaceUp = false

    private val SHAKE_THRESHOLD = 15f
    private val SHAKE_SLOP_MS = 500
    private val FLIP_SLOP_MS = 1000L

    fun start(shakeAction: String, flipAction: String, shakes: Int) {
        this.shakeAction = shakeAction
        this.flipAction = flipAction
        this.requiredShakes = shakes
        this.shakeCount = 0
        this.deviceWasNotFaceDown = false
        this.deviceWasNotFaceUp = false
        
        sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        accelerometer?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
        sensorManager = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]

        val magnitude = sqrt((x * x + y * y + z * z).toDouble()).toFloat()
        val acceleration = magnitude - SensorManager.GRAVITY_EARTH

        if (shakeAction != "none" && acceleration > SHAKE_THRESHOLD) {
            val now = System.currentTimeMillis()
            if (now - lastShakeTime > SHAKE_SLOP_MS) {
                lastShakeTime = now
                shakeCount++
                if (shakeCount >= requiredShakes) {
                    shakeCount = 0
                    onGesture(shakeAction)
                }
            }
        }

        if (z < -8f) { // Face-down
            if (flipAction != "none" && deviceWasNotFaceDown) {
                val now = System.currentTimeMillis()
                if (now - lastFlipTime > FLIP_SLOP_MS) {
                    lastFlipTime = now
                    deviceWasNotFaceDown = false
                    onGesture(flipAction)
                }
            }
            deviceWasNotFaceUp = true
        } else if (z > 8f) { // Face-up
            if (flipAction != "none" && deviceWasNotFaceUp) {
                val now = System.currentTimeMillis()
                if (now - lastFlipTime > FLIP_SLOP_MS) {
                    lastFlipTime = now
                    deviceWasNotFaceUp = false
                    onGesture(flipAction)
                }
            }
            deviceWasNotFaceDown = true
        } else if (abs(z) < 3f) {
            deviceWasNotFaceDown = true
            deviceWasNotFaceUp = true
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
}
