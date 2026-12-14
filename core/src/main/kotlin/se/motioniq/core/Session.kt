package se.motioniq.core

import kotlin.math.min

/**
 * Created only once the light is confirmed on. A new instance per session.
 * Always schedule the next check at [deadline]. The answer false means the session must end.
 */
class Session(val start: Long, seconds: Int, val smart: Boolean) {
    init {
        require(TimeoutInput.isValid(seconds))
    }

    val cap = start + min(seconds * 3000L, 3_600_000L)
    var deadline = start + seconds * 1000L
        private set

    fun addTime(now: Long): Boolean {
        if (now >= deadline || deadline >= cap) return false
        deadline = min(deadline + EXTENSION_MS, cap)
        return true
    }

    fun active(now: Long, deliberateUse: Boolean = false): Boolean {
        if (now >= deadline) return false
        if (smart && deliberateUse && deadline - now <= SMART_WINDOW_MS) addTime(now)
        return true
    }

    companion object {
        const val EXTENSION_MS = 15_000L
        const val SMART_WINDOW_MS = 5_000L
    }
}
