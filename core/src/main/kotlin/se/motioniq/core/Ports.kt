package se.motioniq.core

/** Monoton tid för allt som mäts, väggklocka enbart för statistikens datum. */
interface Clock {
    /** Millisekunder sedan start, räknar även vila (elapsedRealtime). */
    fun elapsed(): Long
    fun wallMillis(): Long
    fun zoneId(): String
}

sealed interface TorchSignal {
    data class Mode(val on: Boolean) : TorchSignal
    data object Unavailable : TorchSignal
    data class Failed(val requestId: Long, val busy: Boolean) : TorchSignal
}

/** Signaler levereras på samma tråd som styr [MotionController]. */
interface TorchPort {
    /** Telefonen har en bakre kamera med blixt. */
    val present: Boolean
    fun start(listener: (TorchSignal) -> Unit)
    fun set(on: Boolean, requestId: Long)

    /** Begär aktuell status på nytt. */
    fun recheck()
    fun stop()
}

data class MotionRequest(
    val rateHz: Int,
    /** Väckande sensor, bara för övervakning med släckt skärm. */
    val wakeUp: Boolean,
    val proximity: Boolean,
    /** Tillåten buffring i hårdvaran. Noll ger omedelbar leverans. */
    val batchMs: Int,
)

interface MotionPort {
    val hasAccelerometer: Boolean
    val hasWakeUpAccelerometer: Boolean
    val hasProximity: Boolean

    /** Startar eller ändrar lyssnarna. Närhetssensorn rapporterar true när den är täckt. */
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

/** Anropen köas i ordning av implementationen. Inget får blockera. */
interface SessionLog {
    fun started(start: SessionStart)
    fun extended(id: String, autoExtensions: Int, manualExtensions: Int)
    fun ended(id: String, durationMs: Long, reason: EndReason, autoExtensions: Int, manualExtensions: Int)
}

fun interface Haptics {
    fun tick()
}

/** Håller processorn vaken under en aktiv ficklampssession, alltid med ett hårt tak. */
interface AwakeGuard {
    fun hold(maxMs: Long)
    fun release()
}

fun interface CameraAccess {
    fun granted(): Boolean
}
