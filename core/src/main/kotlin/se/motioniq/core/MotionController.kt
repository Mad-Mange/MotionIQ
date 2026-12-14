package se.motioniq.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class MonitorLimit {
    NO_ACCELEROMETER,
    NO_PROXIMITY,
    WAITING_FOR_PROXIMITY,
    NO_WAKE_UP_SENSOR,
    NO_FLASH,
    NO_CAMERA_PERMISSION,
    CANDLE_NEEDS_SCREEN,
    PERSONAL_WARM_UP,
    PROFILE_MISMATCH,
    BACKGROUND_REFUSED,
}

/** The status of the monitoring, entirely separate from whether the light is on. */
data class MonitorStatus(val enabled: Boolean = false, val limits: Set<MonitorLimit> = emptySet())

data class ControllerState(
    val light: LightState = LightState.Off,
    val externalTorch: Boolean = false,
    val monitor: MonitorStatus = MonitorStatus(),
    /** The light was last turned on by a shake and can be marked as a mistake. */
    val canReportFalseShake: Boolean = false,
    val backgroundRunning: Boolean = false,
)

/**
 * Ties together sensors, gesture rules, reducer and hardware. All calls must come from the thread
 * that [scope] runs on. Monitoring (sensors) and the light (sessions) are kept apart.
 */
class MotionController(
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val torch: TorchPort,
    private val motion: MotionPort,
    private val log: SessionLog,
    private val haptics: Haptics,
    private val awake: AwakeGuard,
    private val camera: CameraAccess,
    newId: () -> String,
    private val onShadow: (modelAccepted: Boolean) -> Unit = {},
) {
    private val machine = LightMachine(newId)
    private val queue = ArrayDeque<LightEvent>()
    private var draining = false
    private val mutableState = MutableStateFlow(ControllerState())
    val state: StateFlow<ControllerState> = mutableState.asStateFlow()

    private var settings = AppSettings()
    private var profiles = ProfileBook()
    private var foreground = false
    private var service = false
    private var backgroundRefused = false
    private var capture: ((MotionSample) -> Unit)? = null

    private var detector = GestureDetector(settings.sensitivity.threshold)
    private val window = MotionWindow()
    private val tilt = TiltDetector()
    private val flip = FlipGuard()
    private var proximity = Proximity.UNKNOWN
    private var request: MotionRequest? = null
    private var torchStarted = false
    private var lastLitAt = Long.MIN_VALUE
    private var lastSampleAt: Long? = null
    private var shakeVector: DoubleArray? = null

    private var deadlineJob: Job? = null
    private var confirmJob: Job? = null

    // --- User and lifecycle ---

    /** The big button. Turns on if everything is off, otherwise turns off. */
    fun toggle() {
        val external = machine.externalTorch && settings.mode == LightMode.FLASHLIGHT
        if (machine.state.lit || external) turnOff(EndReason.BUTTON) else turnOn(StartSource.BUTTON)
    }

    fun turnOff(reason: EndReason = EndReason.BUTTON) = dispatch(LightEvent.TurnOff(reason, clock.elapsed()))

    fun addTime() = dispatch(LightEvent.AddTime(clock.elapsed()))

    fun dismissProblem() = dispatch(LightEvent.DismissProblem(clock.elapsed()))

    /** Changing mode turns off first. The user then starts the other mode. */
    fun updateSettings(next: AppSettings) {
        val old = settings
        settings = next
        if (next.sensitivity != old.sensitivity) detector = GestureDetector(next.sensitivity.threshold)
        val s = machine.state
        val litMode = (s as? LightState.On)?.mode ?: (s as? LightState.TurningOn)?.mode
        if (litMode != null && litMode != next.mode) turnOff(EndReason.MODE_CHANGED)
        refresh()
    }

    fun updateProfiles(next: ProfileBook) {
        profiles = next
        publish()
    }

    /** [screenOff] tells a screen lock apart from the user switching apps. */
    fun setForeground(visible: Boolean, screenOff: Boolean = false) {
        foreground = visible
        if (!visible) {
            capture = null
            leftScreen(if (screenOff) EndReason.SCREEN_OFF else EndReason.LEFT_APP)
        }
        refresh()
    }

    fun setService(running: Boolean) {
        service = running
        if (running) backgroundRefused = false
        if (!running && !foreground) turnOff(EndReason.SERVICE_STOPPED)
        refresh()
    }

    /** "Stop monitoring" in the notification: always turns off our own light. */
    fun stopMonitoring() {
        turnOff(EndReason.SERVICE_STOPPED)
        setService(false)
    }

    fun reportBackgroundRefused() {
        backgroundRefused = true
        refresh()
    }

    /** Called when a permission may have changed. */
    fun refreshCapabilities() = refresh()

    /** Training takes over the sensors. The light stays off for as long as it lasts. */
    fun beginCapture(listener: (MotionSample) -> Unit) {
        turnOff(EndReason.CALIBRATION)
        capture = listener
        refresh()
    }

    fun endCapture() {
        if (capture == null) return
        capture = null
        resetMotion()
        refresh()
    }

    /** Hands out the vector from the latest shake start, at most once, and turns off. */
    fun takeFalseShake(): DoubleArray? {
        val v = shakeVector
        shakeVector = null
        if (machine.state.lit) turnOff(EndReason.BUTTON) else publish()
        return v
    }

    // --- Sensors ---

    private fun onProximity(covered: Boolean) {
        proximity = if (covered) Proximity.COVERED else Proximity.FREE
        publish()
    }

    private fun onSample(s: MotionSample) {
        if (request == null) return
        capture?.let {
            it(s)
            return
        }
        val previous = lastSampleAt
        lastSampleAt = s.t
        if (previous != null && s.t - previous > GestureDetector.MAX_GAP_MS) window.clear()
        window.add(s)

        val now = clock.elapsed()
        val wasLit = machine.state.lit
        // Check the time before every decision. A delayed timer must never keep the light on.
        if (machine.state is LightState.On) dispatch(LightEvent.Tick(now))

        // The pocket guard only makes turning on harder and must never stop a turn-off.
        val gesture = detector.sample(s.t, s.x, s.y, s.z, pocket = !wasLit && proximity.blocksStart)
        val on = machine.state is LightState.On
        if (on) flip.sample(s)
        val deliberate = on && settings.smartTimeout && tilt.sample(s, proximity)

        when (gesture) {
            Gesture.FaceDown -> if (on && settings.flipToOff && flip.armed) turnOff(EndReason.FLIP)
            is Gesture.DoubleShake -> onShake(gesture, wasLit, now)
            is Gesture.LongShake -> onLongShake(gesture, now)
            Gesture.None -> if (deliberate) dispatch(LightEvent.DeliberateUse(now))
        }
        if (MonitorLimit.PERSONAL_WARM_UP in mutableState.value.monitor.limits) publish()
    }

    private fun onShake(gesture: Gesture.DoubleShake, wasLit: Boolean, now: Long) {
        if (!settings.shakeEnabled) return
        if (wasLit) {
            // If turning off is already under way, the gesture is used up.
            if (machine.state.lit && machine.state !is LightState.TurningOff) turnOff(EndReason.SHAKE)
            return
        }
        if (!mayStart(gesture.firstPeak, gesture.secondPeak, now)) return

        val vector = window.features(gesture)
        profiles.shadowed(settings)?.let { onShadow(vector != null && it.accepts(vector)) }
        val governing = profiles.governing(settings)
        if (governing != null && (vector == null || !governing.accepts(vector))) return

        if (turnOn(StartSource.SHAKE)) {
            shakeVector = vector
            publish()
        }
    }

    /** The personal profile is left out, since it has only learned what a double shake looks like. */
    private fun onLongShake(gesture: Gesture.LongShake, now: Long) {
        if (!settings.shakeEnabled || machine.state.lit) return
        if (mayStart(gesture.firstPeak, gesture.lastPeak, now)) turnOn(StartSource.SHAKE)
    }

    private fun mayStart(firstPeak: Long, lastPeak: Long, now: Long): Boolean = when {
        // The gesture began while the light was still on, so it was meant to turn it off.
        firstPeak <= lastLitAt -> false
        now - lastPeak > MAX_EVENT_AGE_MS -> false
        else -> settings.mode != LightMode.CANDLE || foreground
    }

    // --- Light ---

    private fun turnOn(source: StartSource): Boolean {
        val now = clock.elapsed()
        val mode = settings.mode
        shakeVector = null
        if (mode == LightMode.CANDLE && !foreground) return false
        if (mode == LightMode.FLASHLIGHT) {
            val problem = when {
                !torch.present -> LightProblem.NO_FLASH
                !camera.granted() -> LightProblem.NO_PERMISSION
                else -> null
            }
            if (problem != null) {
                dispatch(LightEvent.Reject(problem, now))
                return false
            }
        }
        dispatch(LightEvent.TurnOn(mode, source, settings.timeoutSeconds, settings.smartTimeout, now))
        return machine.state.lit
    }

    private fun leftScreen(reason: EndReason) {
        val s = machine.state
        val candle = s is LightState.On && s.mode == LightMode.CANDLE
        if (candle || (s.lit && !service)) turnOff(reason)
    }

    private fun onTorch(signal: TorchSignal) {
        val now = clock.elapsed()
        dispatch(
            when (signal) {
                is TorchSignal.Mode -> LightEvent.TorchReported(signal.on, now)
                TorchSignal.Unavailable -> LightEvent.TorchUnavailable(now)
                is TorchSignal.Failed -> LightEvent.TorchFailed(signal.requestId, signal.busy, now)
            },
        )
    }

    /** Events raised while another one is being handled are queued, so that they are taken in turn. */
    private fun dispatch(event: LightEvent) {
        queue += event
        if (draining) return
        draining = true
        try {
            while (queue.isNotEmpty()) process(queue.removeFirst())
        } finally {
            draining = false
        }
    }

    private fun process(event: LightEvent) {
        val before = machine.state
        val effects = machine.handle(event)
        val after = machine.state
        if (before.lit && !after.lit) lastLitAt = event.now
        if (before !is LightState.On && after is LightState.On) {
            flip.reset()
            tilt.reset()
        }
        effects.forEach(::perform)
        if (before != after) refresh() else publish()
    }

    private fun perform(effect: LightEffect) {
        when (effect) {
            is LightEffect.SetTorch -> torch.set(effect.on, effect.requestId)
            LightEffect.RecheckTorch -> torch.recheck()
            is LightEffect.ScheduleConfirm -> {
                confirmJob?.cancel()
                confirmJob = scope.launch {
                    delay(effect.delayMs)
                    dispatch(LightEvent.ConfirmTimeout(effect.requestId, clock.elapsed()))
                }
            }
            is LightEffect.ScheduleDeadline -> {
                deadlineJob?.cancel()
                deadlineJob = scope.launch {
                    delay((effect.at - clock.elapsed()).coerceAtLeast(0))
                    dispatch(LightEvent.Deadline(effect.sessionId, clock.elapsed()))
                }
            }
            LightEffect.CancelDeadline -> {
                deadlineJob?.cancel()
                deadlineJob = null
            }
            is LightEffect.SessionStarted -> {
                log.started(
                    SessionStart(
                        effect.id,
                        clock.wallMillis(),
                        clock.zoneId(),
                        effect.mode,
                        effect.source,
                        effect.timeoutSeconds,
                    ),
                )
                if (effect.mode == LightMode.FLASHLIGHT) {
                    awake.hold(effect.cap - clock.elapsed() + AWAKE_MARGIN_MS)
                }
                if (settings.vibrate) haptics.tick()
            }
            is LightEffect.SessionExtended ->
                log.extended(effect.id, effect.autoExtensions, effect.manualExtensions)
            is LightEffect.SessionEnded -> {
                awake.release()
                log.ended(
                    effect.id,
                    effect.durationMs,
                    effect.reason,
                    effect.autoExtensions,
                    effect.manualExtensions,
                )
                if (settings.vibrate) haptics.tick()
            }
        }
    }

    // --- Resources and status ---

    private fun refresh() {
        updateTorch()
        updateMotion()
        publish()
    }

    private fun updateTorch() {
        val wanted = torch.present && (foreground || service || machine.state.lit)
        if (wanted && !torchStarted) {
            torchStarted = true
            torch.start(::onTorch)
        } else if (!wanted && torchStarted) {
            torchStarted = false
            confirmJob?.cancel()
            torch.stop()
        }
    }

    private fun updateMotion() {
        val next = wantedRequest()
        if (next == request) return
        val proximityStaysOn = request?.proximity == true && next?.proximity == true
        request = next
        if (!proximityStaysOn) {
            proximity = if (motion.hasProximity) Proximity.UNKNOWN else Proximity.MISSING
        }
        if (next == null) {
            motion.stop()
            resetMotion()
        } else {
            motion.apply(next, ::onSample, ::onProximity)
        }
    }

    private fun wantedRequest(): MotionRequest? {
        if (!motion.hasAccelerometer) return null
        if (capture != null) {
            return MotionRequest(settings.sampleRateHz, wakeUp = false, proximity = false, batchMs = 0)
        }
        if (!foreground && !service) return null
        val shake = settings.shakeEnabled && (foreground || settings.mode == LightMode.FLASHLIGHT)
        val whileLit = machine.state.lit && (settings.flipToOff || settings.smartTimeout)
        if (!shake && !whileLit) return null
        return MotionRequest(
            rateHz = settings.sampleRateHz,
            wakeUp = !foreground && motion.hasWakeUpAccelerometer,
            proximity = motion.hasProximity && (shake || settings.smartTimeout),
            batchMs = if (foreground) 0 else BACKGROUND_BATCH_MS,
        )
    }

    private fun resetMotion() {
        detector = GestureDetector(settings.sensitivity.threshold)
        window.clear()
        tilt.reset()
        lastSampleAt = null
    }

    private fun limits(): Set<MonitorLimit> = buildSet {
        if (!settings.shakeEnabled) return@buildSet
        if (!motion.hasAccelerometer) add(MonitorLimit.NO_ACCELEROMETER)
        if (!motion.hasProximity) {
            add(MonitorLimit.NO_PROXIMITY)
        } else if (request?.proximity == true && proximity == Proximity.UNKNOWN) {
            add(MonitorLimit.WAITING_FOR_PROXIMITY)
        }
        if (settings.background) {
            if (!motion.hasWakeUpAccelerometer) add(MonitorLimit.NO_WAKE_UP_SENSOR)
            if (settings.mode == LightMode.CANDLE) add(MonitorLimit.CANDLE_NEEDS_SCREEN)
            if (backgroundRefused) add(MonitorLimit.BACKGROUND_REFUSED)
        }
        if (settings.mode == LightMode.FLASHLIGHT) {
            if (!torch.present) {
                add(MonitorLimit.NO_FLASH)
            } else if (!camera.granted()) {
                add(MonitorLimit.NO_CAMERA_PERMISSION)
            }
        }
        if (profiles.personal && profiles.active != null) {
            if (profiles.governing(settings) == null) {
                add(MonitorLimit.PROFILE_MISMATCH)
            } else if (lastSampleAt?.let { window.warm(it) } != true) {
                add(MonitorLimit.PERSONAL_WARM_UP)
            }
        }
    }

    private fun publish() {
        mutableState.value = ControllerState(
            light = machine.state,
            externalTorch = machine.externalTorch,
            monitor = MonitorStatus(settings.shakeEnabled, limits()),
            canReportFalseShake = shakeVector != null && profiles.correctable(settings) != null,
            backgroundRunning = service,
        )
    }

    companion object {
        const val MAX_EVENT_AGE_MS = 1_000L
        const val BACKGROUND_BATCH_MS = 250
        const val AWAKE_MARGIN_MS = 10_000L
    }
}
