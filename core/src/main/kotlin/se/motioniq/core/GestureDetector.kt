package se.motioniq.core

import kotlin.math.abs
import kotlin.math.sqrt

const val GRAVITY = 9.81

sealed interface Gesture {
    data object None : Gesture

    /** The times of the two peaks are included so that calibration and live use compute the same window. */
    data class DoubleShake(val firstPeak: Long, val secondPeak: Long) : Gesture

    /** Four peaks in a row that began from calm. Only reported while the proximity sensor is covered. */
    data class LongShake(val firstPeak: Long, val lastPeak: Long) : Gesture

    /** Sent for every sample while the screen stays face down past [GestureDetector.FACE_DOWN_MS]. */
    data object FaceDown : Gesture
}

/**
 * One serialised owner. Monotonic time in milliseconds, sensor values in m/s².
 *
 * A closed case looks the same as a pocket to the proximity sensor. While it is covered, a double
 * shake is therefore not enough, but a [Gesture.LongShake] is.
 */
class GestureDetector(private val threshold: Double = Sensitivity.NORMAL.threshold) {
    private var first: Long? = null
    private var down: Long? = null
    private var ready = true
    private var lockedUntil = 0L
    private var last = -1L
    private val series = PeakSeries(threshold)

    fun sample(t: Long, x: Double, y: Double, z: Double, pocket: Boolean): Gesture {
        if (t <= last) return Gesture.None
        if (last >= 0 && t - last > MAX_GAP_MS) {
            first = null
            down = null
            ready = true
            series.interrupted()
        }
        last = t
        val norm = sqrt(x * x + y * y + z * z)
        val a = abs(norm - GRAVITY)
        // Always followed, so that peaks during the lockout or with the sensor free still break the calm.
        val complete = series.sample(t, a)
        val stillDown = z < -8.8 && abs(norm - GRAVITY) < 1.4
        if (!stillDown) {
            down = null
        } else {
            val since = down ?: t.also { down = it }
            if (t - since >= FACE_DOWN_MS) {
                first = null
                return Gesture.FaceDown
            }
        }
        if (pocket || t < lockedUntil) {
            first = null
            ready = false
            if (!pocket || !complete) return Gesture.None
            lockedUntil = t + LOCKOUT_MS
            return Gesture.LongShake(series.start, t)
        }
        if (a < threshold * 0.4) ready = true
        if (!ready || a < threshold) return Gesture.None
        ready = false
        val start = first
        val delta = t - (start ?: t)
        if (start != null && delta in MIN_PEAK_GAP_MS..MAX_PEAK_GAP_MS) {
            first = null
            lockedUntil = t + LOCKOUT_MS
            series.spend()
            return Gesture.DoubleShake(start, t)
        }
        if (start == null || delta > MAX_PEAK_GAP_MS) first = t
        return Gesture.None
    }

    companion object {
        const val FACE_DOWN_MS = 800L
        const val MIN_PEAK_GAP_MS = 130L
        const val MAX_PEAK_GAP_MS = 650L
        const val LOCKOUT_MS = 1200L
        const val MAX_GAP_MS = 200L
        const val LONG_SHAKE_PEAKS = 4

        /** Longer than the lockout, and several steps when running. */
        const val CALM_MS = 1500L
    }
}

/**
 * Counts evenly spaced peaks from the first one after a calm spell. Running in a pocket gives peaks
 * with the same spacing as shaking, but it is one long series and can therefore only complete once.
 */
private class PeakSeries(private val threshold: Double) {
    var start = 0L
        private set
    private var count = 0
    private var lastPeak = 0L
    private var restlessAt: Long? = null
    private var ready = true

    /** True exactly when the last peak needed arrives. */
    fun sample(t: Long, a: Double): Boolean {
        // Nothing is known about the time before the first sample, so it does not count as calm.
        val calmFor = t - (restlessAt ?: t.also { restlessAt = it })
        if (a < threshold * 0.4) ready = true
        if (a < threshold) return false
        restlessAt = t
        if (!ready) return false
        ready = false
        val gap = t - lastPeak
        if (calmFor >= GestureDetector.CALM_MS) {
            start = t
            count = 1
        } else if (count == 0 || gap < GestureDetector.MIN_PEAK_GAP_MS) {
            return false
        } else {
            count = if (gap <= GestureDetector.MAX_PEAK_GAP_MS) count + 1 else 0
        }
        lastPeak = t
        if (count < GestureDetector.LONG_SHAKE_PEAKS) return false
        count = 0
        return true
    }

    /** The peaks have been used by another gesture. A new series has to begin from calm. */
    fun spend() {
        count = 0
    }

    fun interrupted() {
        count = 0
        restlessAt = null
    }
}
