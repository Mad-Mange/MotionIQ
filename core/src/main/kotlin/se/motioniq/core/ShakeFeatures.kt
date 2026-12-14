package se.motioniq.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Ring buffer in memory with the latest samples. Raw samples never leave this class,
 * only the finished vector does. The same code is used for calibration and live use.
 */
class MotionWindow(private val keepMs: Long = 2_500L) {
    private val samples = ArrayDeque<MotionSample>()

    fun add(sample: MotionSample) {
        val last = samples.lastOrNull()
        if (last != null && sample.t <= last.t) return
        samples.addLast(sample)
        while (samples.first().t < sample.t - keepMs) samples.removeFirst()
    }

    fun clear() = samples.clear()

    /** True when the buffer covers a whole window up to [now]. */
    fun warm(now: Long): Boolean = complete(now) != null

    /** Vector for a candidate. Null if the window is incomplete. */
    fun features(shake: Gesture.DoubleShake): DoubleArray? =
        complete(shake.secondPeak)?.let { ShakeFeatures.of(it, shake.secondPeak - shake.firstPeak) }

    /** Vector for an end mark without a candidate. The interval between peaks is then zero. */
    fun features(end: Long): DoubleArray? = complete(end)?.let { ShakeFeatures.of(it, 0) }

    private fun complete(end: Long): List<MotionSample>? {
        val from = end - ShakeFeatures.WINDOW_MS
        val inside = samples.filter { it.t in from..end }
        if (inside.size < ShakeFeatures.MIN_SAMPLES) return null
        // The edges count too. Otherwise half a window could look complete.
        if (inside.first().t - from > ShakeFeatures.MAX_GAP_MS) return null
        if (end - inside.last().t > ShakeFeatures.MAX_GAP_MS) return null
        for (i in 1 until inside.size) {
            if (inside[i].t - inside[i - 1].t > ShakeFeatures.MAX_GAP_MS) return null
        }
        return inside
    }
}

object ShakeFeatures {
    const val SIZE = 4
    const val WINDOW_MS = 1_000L
    const val MIN_SAMPLES = 20
    const val MAX_GAP_MS = 200L

    /** Order: max(a)/30, RMS(a)/12, interval between peaks/650, share of samples with a above 8. */
    fun of(window: List<MotionSample>, peakIntervalMs: Long): DoubleArray {
        require(window.isNotEmpty())
        var peak = 0.0
        var squares = 0.0
        var strong = 0
        for (s in window) {
            val a = abs(sqrt(s.x * s.x + s.y * s.y + s.z * s.z) - GRAVITY)
            peak = max(peak, a)
            squares += a * a
            if (a > 8.0) strong++
        }
        return doubleArrayOf(
            (peak / 30.0).coerceIn(0.0, 1.0),
            (sqrt(squares / window.size) / 12.0).coerceIn(0.0, 1.0),
            (peakIntervalMs / 650.0).coerceIn(0.0, 1.0),
            (strong.toDouble() / window.size).coerceIn(0.0, 1.0),
        )
    }

    fun isValid(v: DoubleArray) = v.size == SIZE && v.all { it.isFinite() }
}
