package se.motioniq.core

import kotlin.math.abs
import kotlin.math.sqrt

const val GRAVITY = 9.81

sealed interface Gesture {
    data object None : Gesture

    /** The times of the two peaks are included so that calibration and live use compute the same window. */
    data class DoubleShake(val firstPeak: Long, val secondPeak: Long) : Gesture

    /** Sent for every sample while the screen stays face down past [GestureDetector.FACE_DOWN_MS]. */
    data object FaceDown : Gesture
}

/** One serialised owner. Monotonic time in milliseconds, sensor values in m/s². */
class GestureDetector(private val threshold: Double = Sensitivity.NORMAL.threshold) {
    private var first: Long? = null
    private var down: Long? = null
    private var ready = true
    private var lockedUntil = 0L
    private var last = -1L

    fun sample(t: Long, x: Double, y: Double, z: Double, pocket: Boolean): Gesture {
        if (t <= last) return Gesture.None
        if (last >= 0 && t - last > MAX_GAP_MS) {
            first = null
            down = null
            ready = true
        }
        last = t
        val norm = sqrt(x * x + y * y + z * z)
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
            return Gesture.None
        }
        val a = abs(norm - GRAVITY)
        if (a < threshold * 0.4) ready = true
        if (!ready || a < threshold) return Gesture.None
        ready = false
        val start = first
        val delta = t - (start ?: t)
        if (start != null && delta in MIN_PEAK_GAP_MS..MAX_PEAK_GAP_MS) {
            first = null
            lockedUntil = t + LOCKOUT_MS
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
    }
}
