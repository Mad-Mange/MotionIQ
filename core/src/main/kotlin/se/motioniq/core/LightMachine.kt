package se.motioniq.core

enum class LightProblem {
    NO_FLASH,
    NO_PERMISSION,
    CAMERA_BUSY,
    TURN_ON_FAILED,
    NOT_CONFIRMED,

    /** Turning off could not be confirmed. The user is pointed to the system's flashlight button. */
    TURN_OFF_FAILED,
}

/** Off, TurningOn, On, TurningOff and Failed. */
sealed interface LightState {
    data object Off : LightState

    data class TurningOn(val mode: LightMode) : LightState

    data class On(
        val sessionId: String,
        val mode: LightMode,
        val source: StartSource,
        val startedAt: Long,
        val deadline: Long,
        val cap: Long,
        val autoExtensions: Int = 0,
        val manualExtensions: Int = 0,
    ) : LightState {
        val canExtend: Boolean get() = deadline < cap
    }

    data class TurningOff(val mode: LightMode, val reason: EndReason) : LightState

    data class Failed(val problem: LightProblem, val maybeLit: Boolean) : LightState

    /** The light is on, is about to turn on or may still be on. */
    val lit: Boolean
        get() = when (this) {
            Off -> false
            is Failed -> maybeLit
            is On, is TurningOn, is TurningOff -> true
        }
}

sealed interface LightEvent {
    val now: Long

    data class TurnOn(
        val mode: LightMode,
        val source: StartSource,
        val timeoutSeconds: Int,
        val smart: Boolean,
        override val now: Long,
    ) : LightEvent

    data class TurnOff(val reason: EndReason, override val now: Long) : LightEvent
    data class AddTime(override val now: Long) : LightEvent
    data class DeliberateUse(override val now: Long) : LightEvent
    data class Deadline(val sessionId: String, override val now: Long) : LightEvent
    data class Tick(override val now: Long) : LightEvent
    data class Reject(val problem: LightProblem, override val now: Long) : LightEvent
    data class DismissProblem(override val now: Long) : LightEvent

    // Reports from the hardware
    data class TorchReported(val on: Boolean, override val now: Long) : LightEvent
    data class TorchUnavailable(override val now: Long) : LightEvent
    data class TorchFailed(val requestId: Long, val busy: Boolean, override val now: Long) : LightEvent
    data class ConfirmTimeout(val requestId: Long, override val now: Long) : LightEvent
}

sealed interface LightEffect {
    data class SetTorch(val on: Boolean, val requestId: Long) : LightEffect
    data class ScheduleConfirm(val requestId: Long, val delayMs: Long) : LightEffect

    /** Ask the hardware to report its current status again. */
    data object RecheckTorch : LightEffect
    data class ScheduleDeadline(val sessionId: String, val at: Long) : LightEffect
    data object CancelDeadline : LightEffect
    data class SessionStarted(
        val id: String,
        val mode: LightMode,
        val source: StartSource,
        val timeoutSeconds: Int,
        val cap: Long,
    ) : LightEffect

    data class SessionExtended(val id: String, val autoExtensions: Int, val manualExtensions: Int) : LightEffect
    data class SessionEnded(
        val id: String,
        val durationMs: Long,
        val reason: EndReason,
        val autoExtensions: Int,
        val manualExtensions: Int,
    ) : LightEffect
}

/**
 * Serialised reducer for the light. Every event goes through [handle] from a single thread.
 * The class knows nothing about Android: it answers with effects that the owner carries out.
 */
class LightMachine(private val newId: () -> String) {
    private class Pending(
        val mode: LightMode,
        val source: StartSource,
        val timeoutSeconds: Int,
        val smart: Boolean,
    )

    private class Live(
        val id: String,
        val mode: LightMode,
        val source: StartSource,
        val session: Session,
    ) {
        var auto = 0
        var manual = 0
    }

    var state: LightState = LightState.Off
        private set

    /** The light is on but was turned on outside MotionIQ. Android never says who owns it. */
    var externalTorch = false
        private set

    private var torchBlocked = false
    private var pending: Pending? = null
    private var live: Live? = null
    private var offReason = EndReason.BUTTON
    private var requestId = 0L
    private var attempts = 0
    private var fx = mutableListOf<LightEffect>()

    fun handle(event: LightEvent): List<LightEffect> {
        fx = mutableListOf()
        val expired = expire(event.now)
        when (event) {
            is LightEvent.TorchReported -> reported(event.on, event.now)
            is LightEvent.TorchUnavailable -> unavailable(event.now)
            is LightEvent.TorchFailed -> failed(event)
            is LightEvent.ConfirmTimeout -> confirmTimeout(event)
            // Expired time takes precedence. Whatever the user did at the same moment is then used up,
            // but the hardware reports above must always be handled.
            else -> if (!expired) command(event)
        }
        return fx
    }

    private fun command(event: LightEvent) {
        when (event) {
            is LightEvent.TurnOn -> turnOn(event)
            is LightEvent.TurnOff -> turnOff(event.reason, event.now)
            is LightEvent.AddTime -> extend(event.now, deliberate = false)
            is LightEvent.DeliberateUse -> extend(event.now, deliberate = true)
            is LightEvent.Deadline -> {
                // The timer may wake up early. A job from an old session has the wrong id and is ignored.
                val current = live
                if (state is LightState.On && current?.id == event.sessionId) {
                    fx += LightEffect.ScheduleDeadline(current.id, current.session.deadline)
                }
            }
            is LightEvent.Reject ->
                if (!state.lit) state = LightState.Failed(event.problem, maybeLit = false)
            is LightEvent.DismissProblem -> {
                val s = state
                if (s is LightState.Failed && !s.maybeLit) state = LightState.Off
            }
            else -> Unit
        }
    }

    private fun expire(now: Long): Boolean {
        val current = live ?: return false
        if (state !is LightState.On || current.session.active(now)) return false
        beginOff(EndReason.TIMEOUT, now)
        return true
    }

    private fun turnOn(e: LightEvent.TurnOn) {
        if (state.lit) return
        when (e.mode) {
            LightMode.CANDLE -> {
                pending = Pending(e.mode, e.source, e.timeoutSeconds, e.smart)
                start(e.now)
            }
            LightMode.FLASHLIGHT -> {
                if (externalTorch) return
                if (torchBlocked) {
                    state = LightState.Failed(LightProblem.CAMERA_BUSY, maybeLit = false)
                    return
                }
                pending = Pending(e.mode, e.source, e.timeoutSeconds, e.smart)
                attempts = 0
                state = LightState.TurningOn(e.mode)
                requestTorch(on = true)
            }
        }
    }

    private fun turnOff(reason: EndReason, now: Long) {
        when (val s = state) {
            is LightState.On, is LightState.TurningOn -> beginOff(reason, now)
            // Another press while turning off sends the command again. It never does any harm.
            is LightState.TurningOff -> requestTorch(on = false)
            is LightState.Failed -> if (s.maybeLit) beginOff(offReason, now) else externalOff(reason, now)
            LightState.Off -> externalOff(reason, now)
        }
    }

    /** Only an explicit press may turn off a light that someone else turned on. */
    private fun externalOff(reason: EndReason, now: Long) {
        if (externalTorch && (reason == EndReason.BUTTON || reason == EndReason.NOTIFICATION)) {
            beginOff(reason, now)
        }
    }

    private fun beginOff(reason: EndReason, now: Long) {
        pending = null
        offReason = reason
        val mode = live?.mode ?: LightMode.FLASHLIGHT
        if (mode == LightMode.CANDLE) {
            finish(reason, now)
            return
        }
        fx += LightEffect.CancelDeadline
        attempts = 0
        state = LightState.TurningOff(mode, reason)
        requestTorch(on = false)
    }

    private fun requestTorch(on: Boolean) {
        requestId++
        fx += LightEffect.SetTorch(on, requestId)
        fx += LightEffect.ScheduleConfirm(requestId, CONFIRM_MS)
    }

    private fun extend(now: Long, deliberate: Boolean) {
        val current = live ?: return
        if (state !is LightState.On) return
        val before = current.session.deadline
        if (deliberate) current.session.active(now, deliberateUse = true) else current.session.addTime(now)
        if (current.session.deadline == before) return
        if (deliberate) current.auto++ else current.manual++
        publishOn(current)
        fx += LightEffect.ScheduleDeadline(current.id, current.session.deadline)
        fx += LightEffect.SessionExtended(current.id, current.auto, current.manual)
    }

    private fun start(now: Long) {
        val p = pending ?: return
        pending = null
        val current = Live(newId(), p.mode, p.source, Session(now, p.timeoutSeconds, p.smart))
        live = current
        publishOn(current)
        fx += LightEffect.SessionStarted(current.id, p.mode, p.source, p.timeoutSeconds, current.session.cap)
        fx += LightEffect.ScheduleDeadline(current.id, current.session.deadline)
    }

    private fun publishOn(current: Live) {
        state = LightState.On(
            sessionId = current.id,
            mode = current.mode,
            source = current.source,
            startedAt = current.session.start,
            deadline = current.session.deadline,
            cap = current.session.cap,
            autoExtensions = current.auto,
            manualExtensions = current.manual,
        )
    }

    /** The only place where a session ends, so it is counted exactly once. */
    private fun finish(reason: EndReason, now: Long) {
        val current = live
        live = null
        pending = null
        state = LightState.Off
        fx += LightEffect.CancelDeadline
        if (current != null) {
            fx += LightEffect.SessionEnded(
                current.id,
                (now - current.session.start).coerceAtLeast(0),
                reason,
                current.auto,
                current.manual,
            )
        }
    }

    private fun torchIsOurs(): Boolean = live?.mode == LightMode.FLASHLIGHT

    private fun reported(on: Boolean, now: Long) {
        torchBlocked = false
        val s = state
        if (on) {
            when {
                s is LightState.TurningOn -> start(now)
                s is LightState.TurningOff -> Unit
                s is LightState.Failed && s.maybeLit -> Unit
                s is LightState.On && torchIsOurs() -> Unit
                else -> externalTorch = true
            }
            return
        }
        externalTorch = false
        when {
            // An early "off" is just an old status. After the recheck it is an answer.
            s is LightState.TurningOn -> if (attempts > 0) fail(LightProblem.NOT_CONFIRMED)
            s is LightState.TurningOff -> finish(s.reason, now)
            s is LightState.Failed && s.maybeLit -> finish(offReason, now)
            s is LightState.On && torchIsOurs() -> finish(EndReason.EXTERNAL, now)
        }
    }

    private fun unavailable(now: Long) {
        torchBlocked = true
        externalTorch = false
        val s = state
        when {
            s is LightState.TurningOn -> fail(LightProblem.CAMERA_BUSY)
            s is LightState.TurningOff -> finish(s.reason, now)
            s is LightState.Failed && s.maybeLit -> finish(offReason, now)
            s is LightState.On && torchIsOurs() -> finish(EndReason.CAMERA_UNAVAILABLE, now)
        }
    }

    private fun failed(e: LightEvent.TorchFailed) {
        // A failed turn-off is retried when the confirmation fails to arrive, not in a tight loop.
        if (e.requestId == requestId && state is LightState.TurningOn) {
            fail(if (e.busy) LightProblem.CAMERA_BUSY else LightProblem.TURN_ON_FAILED)
        }
    }

    private fun confirmTimeout(e: LightEvent.ConfirmTimeout) {
        if (e.requestId != requestId) return
        when (state) {
            is LightState.TurningOn ->
                if (attempts++ == 0) {
                    fx += LightEffect.RecheckTorch
                    fx += LightEffect.ScheduleConfirm(requestId, CONFIRM_MS)
                } else {
                    fail(LightProblem.NOT_CONFIRMED)
                }
            is LightState.TurningOff ->
                if (++attempts < OFF_ATTEMPTS) {
                    requestTorch(on = false)
                    fx += LightEffect.RecheckTorch
                } else {
                    state = LightState.Failed(LightProblem.TURN_OFF_FAILED, maybeLit = true)
                }
            else -> Unit
        }
    }

    /** Failed to turn on. No session has been created. */
    private fun fail(problem: LightProblem) {
        pending = null
        state = LightState.Failed(problem, maybeLit = false)
        if (problem == LightProblem.NOT_CONFIRMED) {
            // Turn off to be safe, in case the command goes through after the fact.
            requestId++
            fx += LightEffect.SetTorch(false, requestId)
        }
    }

    companion object {
        const val CONFIRM_MS = 1_500L
        const val OFF_ATTEMPTS = 3
    }
}
