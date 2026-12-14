package se.motioniq.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

enum class TrainerHint {
    /** Movement was seen but did not reach the threshold. */
    TOO_WEAK,

    /** Only one peak, or two with the wrong spacing. */
    NOT_TWO_PEAKS,

    /** Less than a second of continuous data. */
    INCOMPLETE,

    /** No double shake was found in time. Counts as a miss. */
    MISSED,
}

/**
 * Runs the same detector and the same window as live use on a recording session.
 * Keeps only a short ring buffer in memory.
 */
class ShakeRecorder(sensitivity: Sensitivity) {
    sealed interface Event {
        data object None : Event

        /** [vector] is null if the window was incomplete. */
        class Shake(val vector: DoubleArray?) : Event
        data class Rejected(val hint: TrainerHint) : Event
    }

    private val threshold = sensitivity.threshold
    private val detector = GestureDetector(threshold)
    private val window = MotionWindow()
    private var last: Long? = null
    private var lastShake = Long.MIN_VALUE / 2

    // A burst of movement: from the first clear movement until it has been calm for a while.
    private var burstStart: Long? = null
    private var burstPeak = 0.0
    private var lastMotion = 0L

    fun sample(s: MotionSample): Event {
        last?.let { if (s.t - it > GestureDetector.MAX_GAP_MS) reset() }
        last = s.t
        window.add(s)
        val gesture = detector.sample(s.t, s.x, s.y, s.z, pocket = false)
        if (gesture is Gesture.DoubleShake) {
            lastShake = s.t
            burstStart = null
            return Event.Shake(window.features(gesture))
        }
        return burst(s)
    }

    /** Vector for an end mark without a candidate. */
    fun mark(): DoubleArray? = last?.let { window.features(it) }

    private fun burst(s: MotionSample): Event {
        val a = abs(sqrt(s.x * s.x + s.y * s.y + s.z * s.z) - GRAVITY)
        if (a > MOTION_LEVEL) {
            // Aftershakes of an accepted gesture are not a new attempt.
            if (s.t - lastShake < GestureDetector.LOCKOUT_MS) return Event.None
            if (burstStart == null) {
                burstStart = s.t
                burstPeak = 0.0
            }
            burstPeak = max(burstPeak, a)
            lastMotion = s.t
            return Event.None
        }
        if (burstStart == null || s.t - lastMotion < QUIET_MS) return Event.None
        burstStart = null
        return Event.Rejected(if (burstPeak < threshold) TrainerHint.TOO_WEAK else TrainerHint.NOT_TWO_PEAKS)
    }

    private fun reset() {
        window.clear()
        burstStart = null
    }

    private companion object {
        const val MOTION_LEVEL = 3.5
        const val QUIET_MS = 700L
    }
}

enum class EverydayMove { WALK, PICK_UP, SIT_DOWN, PUT_DOWN, POCKET }

/** Actual counts from the guided test. Five trials are a start, not a reliable quality measure. */
data class Evaluation(
    val baselineHits: Int = 0,
    val modelHits: Int = 0,
    val baselineFalse: Int = 0,
    val modelFalse: Int = 0,
    val total: Int = Trainer.EXAMPLES,
) {
    val recommendStandard: Boolean
        get() = total - modelHits > 1 || modelFalse > baselineFalse
}

enum class TrainerPhase { IDLE, SHAKES, EVERYDAY, CALIBRATED, TEST_SHAKES, TEST_EVERYDAY, RESULT }

data class TrainerState(
    val phase: TrainerPhase = TrainerPhase.IDLE,
    val done: Int = 0,
    val recording: Boolean = false,
    val hint: TrainerHint? = null,
    /** Number of everyday movements that the basic detector also reacted to. */
    val hardExamples: Int = 0,
    val evaluation: Evaluation = Evaluation(),
) {
    val move: EverydayMove get() = EverydayMove.entries[done.coerceIn(0, EverydayMove.entries.lastIndex)]
    val usesSensors: Boolean
        get() = phase == TrainerPhase.SHAKES || phase == TrainerPhase.EVERYDAY ||
            phase == TrainerPhase.TEST_SHAKES || phase == TrainerPhase.TEST_EVERYDAY
}

/** Calibration and guided test. Never turns on the light and never saves raw data. */
class Trainer(private val sensitivity: Sensitivity, private val sampleRateHz: Int) {
    var state = TrainerState()
        private set
    var profile: ShakeProfile? = null
        private set

    private var recorder = ShakeRecorder(sensitivity)
    private val positive = mutableListOf<DoubleArray>()
    private val negative = mutableListOf<DoubleArray>()
    private var recordingSince: Long? = null
    private var baselineFired = false
    private var modelFired = false

    fun startCalibration() {
        positive.clear()
        negative.clear()
        profile = null
        recorder = ShakeRecorder(sensitivity)
        state = TrainerState(TrainerPhase.SHAKES)
    }

    fun startTest(candidate: ShakeProfile) {
        profile = candidate
        recorder = ShakeRecorder(sensitivity)
        state = TrainerState(TrainerPhase.TEST_SHAKES)
    }

    fun cancel() {
        positive.clear()
        negative.clear()
        state = TrainerState()
    }

    /** Starts a recording in the steps where each example is marked separately. */
    fun beginRecording() {
        if (!state.usesSensors || state.phase == TrainerPhase.SHAKES) return
        recordingSince = null
        baselineFired = false
        modelFired = false
        state = state.copy(recording = true, hint = null)
    }

    /** End mark from the user. */
    fun endRecording() {
        if (!state.recording) return
        when (state.phase) {
            TrainerPhase.EVERYDAY -> acceptEveryday(recorder.mark(), hard = false)
            TrainerPhase.TEST_SHAKES -> finishTestShake(hit = false, accepted = false)
            TrainerPhase.TEST_EVERYDAY -> finishTestEveryday()
            else -> Unit
        }
    }

    fun onSample(s: MotionSample) {
        val event = recorder.sample(s)
        if (state.phase == TrainerPhase.SHAKES) {
            onPractice(event)
            return
        }
        if (!state.recording) return
        val since = recordingSince ?: s.t.also { recordingSince = it }
        val elapsed = s.t - since
        when (state.phase) {
            TrainerPhase.EVERYDAY -> when {
                event is ShakeRecorder.Event.Shake -> acceptEveryday(event.vector, hard = true)
                elapsed >= MAX_EVERYDAY_MS -> acceptEveryday(recorder.mark(), hard = false)
            }
            TrainerPhase.TEST_SHAKES -> when {
                event is ShakeRecorder.Event.Shake -> finishTestShake(hit = true, accepted = modelAccepts(event.vector))
                elapsed >= MAX_TEST_SHAKE_MS -> finishTestShake(hit = false, accepted = false)
            }
            TrainerPhase.TEST_EVERYDAY -> {
                if (event is ShakeRecorder.Event.Shake) {
                    baselineFired = true
                    if (modelAccepts(event.vector)) modelFired = true
                }
                if (elapsed >= MAX_EVERYDAY_MS) finishTestEveryday()
            }
            else -> Unit
        }
    }

    private fun onPractice(event: ShakeRecorder.Event) {
        when (event) {
            ShakeRecorder.Event.None -> Unit
            is ShakeRecorder.Event.Rejected -> state = state.copy(hint = event.hint)
            is ShakeRecorder.Event.Shake -> {
                val v = event.vector
                if (v == null) {
                    state = state.copy(hint = TrainerHint.INCOMPLETE)
                    return
                }
                positive += v
                state = if (positive.size == EXAMPLES) {
                    TrainerState(TrainerPhase.EVERYDAY)
                } else {
                    state.copy(done = positive.size, hint = null)
                }
            }
        }
    }

    private fun acceptEveryday(v: DoubleArray?, hard: Boolean) {
        if (v == null) {
            state = state.copy(recording = false, hint = TrainerHint.INCOMPLETE)
            return
        }
        negative += v
        val hardExamples = state.hardExamples + if (hard) 1 else 0
        state = if (negative.size == EXAMPLES) {
            profile = ShakeProfile(positive.toList(), negative.toList(), sensitivity, sampleRateHz)
            TrainerState(TrainerPhase.CALIBRATED, hardExamples = hardExamples)
        } else {
            state.copy(done = negative.size, recording = false, hint = null, hardExamples = hardExamples)
        }
    }

    private fun finishTestShake(hit: Boolean, accepted: Boolean) {
        val e = state.evaluation
        val next = e.copy(
            baselineHits = e.baselineHits + if (hit) 1 else 0,
            modelHits = e.modelHits + if (accepted) 1 else 0,
        )
        val done = state.done + 1
        state = if (done == EXAMPLES) {
            TrainerState(TrainerPhase.TEST_EVERYDAY, evaluation = next)
        } else {
            state.copy(
                done = done,
                recording = false,
                hint = if (hit) null else TrainerHint.MISSED,
                evaluation = next,
            )
        }
    }

    private fun finishTestEveryday() {
        val e = state.evaluation
        val next = e.copy(
            baselineFalse = e.baselineFalse + if (baselineFired) 1 else 0,
            modelFalse = e.modelFalse + if (modelFired) 1 else 0,
        )
        val done = state.done + 1
        state = if (done == EXAMPLES) {
            TrainerState(TrainerPhase.RESULT, evaluation = next)
        } else {
            state.copy(done = done, recording = false, hint = null, evaluation = next)
        }
    }

    private fun modelAccepts(v: DoubleArray?) = v != null && profile?.accepts(v) == true

    companion object {
        const val EXAMPLES = 5
        const val MAX_EVERYDAY_MS = 30_000L
        const val MAX_TEST_SHAKE_MS = 5_000L
    }
}
