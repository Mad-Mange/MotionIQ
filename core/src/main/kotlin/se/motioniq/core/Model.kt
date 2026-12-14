package se.motioniq.core

enum class LightMode { FLASHLIGHT, CANDLE }

enum class StartSource { BUTTON, SHAKE }

enum class EndReason {
    BUTTON,
    NOTIFICATION,
    SHAKE,
    FLIP,
    TIMEOUT,
    MODE_CHANGED,
    LEFT_APP,
    SCREEN_OFF,
    SERVICE_STOPPED,
    CALIBRATION,
    /** The system or another app turned off the light. */
    EXTERNAL,
    CAMERA_UNAVAILABLE,
    /** The process died. The length is unknown. */
    INTERRUPTED,
}

/** Threshold in m/s² above gravity. */
enum class Sensitivity(val threshold: Double) { LOW(15.0), NORMAL(11.0), HIGH(8.0) }

/** Accelerometer sample. [t] is monotonic time in milliseconds from the sensor's own timestamp. */
data class MotionSample(val t: Long, val x: Double, val y: Double, val z: Double)

enum class Proximity {
    /** The phone has no proximity sensor, so the pocket guard is out of action. */
    MISSING,
    /** The sensor exists but has not reported yet. */
    UNKNOWN,
    FREE,
    COVERED;

    /** A double shake is then not enough to turn on the light, see [Gesture.LongShake]. */
    val blocksStart: Boolean get() = this == UNKNOWN || this == COVERED
    val allowsDeliberateUse: Boolean get() = this == FREE || this == MISSING
}

data class CandleSettings(
    /** 0 = lighter yellow, 1 = deep glow. */
    val warmth: Float = 0.6f,
    val brightness: Float = 0.5f,
    val flicker: Float = 0.5f,
    val still: Boolean = false,
)

data class AppSettings(
    val introSeen: Boolean = false,
    val mode: LightMode = LightMode.FLASHLIGHT,
    val timeoutSeconds: Int = TimeoutInput.DEFAULT,
    val shakeEnabled: Boolean = false,
    val sensitivity: Sensitivity = Sensitivity.NORMAL,
    val vibrate: Boolean = false,
    val flipToOff: Boolean = true,
    val smartTimeout: Boolean = false,
    /** Applies once shake control is on. */
    val background: Boolean = true,
    val sampleRateHz: Int = 50,
    val candle: CandleSettings = CandleSettings(),
)
