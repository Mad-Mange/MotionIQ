package se.motioniq.core

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Deliberate use for Smart Timeout: a new tilt of at least 25 degrees held steady for 400 ms,
 * after at least 1 s of steady grip. Walking drops out because every step breaks the steady grip,
 * and stronger movements reset everything.
 */
class TiltDetector {
    private class Vec(val x: Double, val y: Double, val z: Double)

    private var reference: Vec? = null
    private var anchor: Vec? = null
    private var anchorSince = 0L
    private var last = -1L

    fun reset() {
        reference = null
        anchor = null
        last = -1L
    }

    fun sample(s: MotionSample, proximity: Proximity): Boolean {
        if (last >= 0 && s.t <= last) return false
        if (last >= 0 && s.t - last > GestureDetector.MAX_GAP_MS) reset()
        last = s.t

        val norm = sqrt(s.x * s.x + s.y * s.y + s.z * s.z)
        val deviation = abs(norm - GRAVITY)
        if (!proximity.allowsDeliberateUse || deviation > SHAKE_DEVIATION || norm == 0.0) {
            reference = null
            anchor = null
            return false
        }
        val v = Vec(s.x / norm, s.y / norm, s.z / norm)
        if (v.z < FACE_DOWN_Z) {
            reference = null
            anchor = null
            return false
        }
        if (deviation > STEADY_DEVIATION) {
            anchor = null
            return false
        }
        val held = anchor
        if (held == null || degrees(held, v) > STEADY_DEGREES) {
            anchor = v
            anchorSince = s.t
            return false
        }
        val steadyFor = s.t - anchorSince
        val ref = reference
        if (ref != null && steadyFor >= HOLD_MS && degrees(ref, v) >= TILT_DEGREES) {
            // A new reference is needed after every accepted movement, that is another 1 s of steady grip.
            reference = null
            anchor = v
            anchorSince = s.t
            return true
        }
        if (steadyFor >= GRIP_MS) reference = held
        return false
    }

    private fun degrees(a: Vec, b: Vec): Double {
        val dot = (a.x * b.x + a.y * b.y + a.z * b.z).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(dot))
    }

    companion object {
        const val TILT_DEGREES = 25.0
        const val HOLD_MS = 400L
        const val GRIP_MS = 1_000L
        private const val STEADY_DEGREES = 8.0
        private const val STEADY_DEVIATION = 1.2
        private const val SHAKE_DEVIATION = 4.0
        private const val FACE_DOWN_Z = -0.85
    }
}

/**
 * Flip to Off may only turn off if the phone has been out of the face-down position since turning on.
 * Shake noise while the phone lies on its screen does not count as lifting it.
 */
class FlipGuard {
    var armed = false
        private set

    fun reset() {
        armed = false
    }

    fun sample(s: MotionSample) {
        if (armed) return
        val norm = sqrt(s.x * s.x + s.y * s.y + s.z * s.z)
        if (abs(norm - GRAVITY) < 3.0 && s.z / norm > -0.8) armed = true
    }
}
