package se.motioniq.core

/** Monotonic time for everything that is measured, wall clock only for the dates in the statistics. */
interface Clock {
    /** Milliseconds since boot, including sleep (elapsedRealtime). */
    fun elapsed(): Long
    fun wallMillis(): Long
    fun zoneId(): String
}

sealed interface TorchSignal {
    data class Mode(val on: Boolean) : TorchSignal
    data object Unavailable : TorchSignal
    data class Failed(val requestId: Long, val busy: Boolean) : TorchSignal
}

/** Signals are delivered on the same thread that drives [MotionController]. */
interface TorchPort {
    /** The phone has a rear camera with a flash. */
    val present: Boolean
    fun start(listener: (TorchSignal) -> Unit)
    fun set(on: Boolean, requestId: Long)

    /** Asks for the current status again. */
    fun recheck()
    fun stop()
}

data class MotionRequest(
    val rateHz: Int,
    /** Wake-up sensor, only for monitoring with the screen off. */
    val wakeUp: Boolean,
    val proximity: Boolean,
    /** Allowed buffering in the hardware. Zero means immediate delivery. */
    val batchMs: Int,
)

interface MotionPort {
    val hasAccelerometer: Boolean
    val hasWakeUpAccelerometer: Boolean
    val hasProximity: Boolean

    /** Starts or changes the listeners. The proximity sensor reports true when it is covered. */
    fun apply(request: MotionRequest, onSample: (MotionSample) -> Unit, onProximity: (Boolean) -> Unit)
    fun stop()
}

data class SessionStart(
    val id: String,
    val startUtcMs: Long,
    val zoneId: String,
    val mode: LightMode,
    val source: StartSource,
    val timeoutSeconds: Int,
)

/** The implementation queues the calls in order. Nothing may block. */
interface SessionLog {
    fun started(start: SessionStart)
    fun extended(id: String, autoExtensions: Int, manualExtensions: Int)
    fun ended(id: String, durationMs: Long, reason: EndReason, autoExtensions: Int, manualExtensions: Int)
}

fun interface Haptics {
    fun tick()
}

/** Keeps the processor awake during an active flashlight session, always with a hard cap. */
interface AwakeGuard {
    fun hold(maxMs: Long)
    fun release()
}

fun interface CameraAccess {
    fun granted(): Boolean
}
