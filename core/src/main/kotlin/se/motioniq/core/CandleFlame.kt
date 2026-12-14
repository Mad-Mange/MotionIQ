package se.motioniq.core

import kotlin.math.PI
import kotlin.math.sin

/** [glow] är ljusstyrkan och [spread] lågans utbredning, båda runt 1. */
data class FlameFrame(val glow: Float, val spread: Float) {
    companion object {
        val STILL = FlameFrame(1f, 1f)
    }
}

/**
 * Två långsamma oregelbundna kurvor. Varje kurva är en summa av sinusvågor vars perioder inte går
 * jämnt upp i varandra. Den snabbaste vågen ligger under 1 Hz, långt från blinkningar som kan störa.
 */
object CandleFlame {
    const val MAX_DIM = 0.28f
    const val MAX_SPREAD = 0.14f

    fun at(timeMs: Long, flicker: Float, still: Boolean): FlameFrame {
        val amount = flicker.coerceIn(0f, 1f)
        if (still || amount == 0f) return FlameFrame.STILL
        val t = timeMs / 1000.0
        val a = wave(t, 0.131, 0.317, 0.733, 0.0)
        val b = wave(t, 0.089, 0.233, 0.571, 1.7)
        return FlameFrame(
            glow = (1.0 - MAX_DIM * amount * (0.5 + 0.5 * a)).toFloat(),
            spread = (1.0 + MAX_SPREAD * amount * b).toFloat(),
        )
    }

    private fun wave(t: Double, f1: Double, f2: Double, f3: Double, phase: Double): Double =
        0.5 * sin(2 * PI * f1 * t + phase) +
            0.32 * sin(2 * PI * f2 * t + phase * 2.3) +
            0.18 * sin(2 * PI * f3 * t + phase * 0.7)
}
