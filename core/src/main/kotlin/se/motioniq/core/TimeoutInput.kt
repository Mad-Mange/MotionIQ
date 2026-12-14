package se.motioniq.core

/** Validation of a custom time. Only valid values may be saved. */
object TimeoutInput {
    const val MIN = 5
    const val MAX = 3600
    const val DEFAULT = 30

    fun isValid(seconds: Int): Boolean = seconds in MIN..MAX

    /** An empty field counts as zero. Returns null if the sum is invalid or the text is not a number. */
    fun parse(minutes: String, seconds: String): Int? {
        val m = field(minutes) ?: return null
        val s = field(seconds) ?: return null
        val total = m * 60 + s
        return if (total in MIN.toLong()..MAX.toLong()) total.toInt() else null
    }

    private fun field(text: String): Long? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        if (trimmed.length > 5 || !trimmed.all { it in '0'..'9' }) return null
        return trimmed.toLong()
    }
}
