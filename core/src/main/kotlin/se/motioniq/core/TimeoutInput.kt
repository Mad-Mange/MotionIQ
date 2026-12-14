package se.motioniq.core

/** Validering av egen tid. Endast giltiga värden får sparas. */
object TimeoutInput {
    const val MIN = 5
    const val MAX = 3600
    const val DEFAULT = 30

    fun isValid(seconds: Int): Boolean = seconds in MIN..MAX

    /** Tomt fält räknas som noll. Returnerar null om summan är ogiltig eller texten inte är ett tal. */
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
