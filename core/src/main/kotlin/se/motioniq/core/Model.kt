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
    /** Systemet eller en annan app släckte lampan. */
    EXTERNAL,
    CAMERA_UNAVAILABLE,
    /** Processen dog. Längden är okänd. */
    INTERRUPTED,
}

/** Tröskel i m/s² över gravitationen. */
enum class Sensitivity(val threshold: Double) { LOW(15.0), NORMAL(11.0), HIGH(8.0) }

/** Accelerometerprov. [t] är monoton tid i millisekunder från sensorns egen tidsstämpel. */
data class MotionSample(val t: Long, val x: Double, val y: Double, val z: Double)

enum class Proximity {
    /** Telefonen saknar närhetssensor. Fickskyddet är då ur spel. */
    MISSING,
    /** Sensorn finns men har inte rapporterat ännu. */
    UNKNOWN,
    FREE,
    COVERED;

    val blocksStart: Boolean get() = this == UNKNOWN || this == COVERED
    val allowsDeliberateUse: Boolean get() = this == FREE || this == MISSING
}

data class CandleSettings(
    /** 0 = ljusare gult, 1 = djup glöd. */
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
    val background: Boolean = false,
    val sampleRateHz: Int = 50,
    val candle: CandleSettings = CandleSettings(),
)
