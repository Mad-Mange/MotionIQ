package se.motioniq.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

data class SessionRecord(
    val id: String,
    val startUtcMs: Long,
    val zoneId: String,
    val mode: LightMode,
    val source: StartSource,
    val timeoutSeconds: Int,
    val autoExtensions: Int = 0,
    val manualExtensions: Int = 0,
    /** Null while the light is on and for interrupted sessions, whose length is unknown. */
    val durationMs: Long? = null,
    val endReason: EndReason? = null,
)

enum class StatsPeriod(val days: Int?, val chartDays: Int) {
    TODAY(1, 7),
    WEEK(7, 7),
    MONTH(30, 30),
    ALL(null, 30),
}

data class Totals(val count: Int, val litMs: Long, val meanMs: Long?)

data class DayStats(val date: LocalDate, val count: Int, val litMs: Long)

data class Stats(
    val totals: Totals,
    val perMode: Map<LightMode, Totals>,
    val shakeCount: Int,
    val buttonCount: Int,
    val endReasons: Map<EndReason, Int>,
    val autoExtensions: Int,
    /** Sessions that count as starts but have no known length. */
    val unknownDuration: Int,
    val days: List<DayStats>,
)

object StatsCalculator {
    /** Starts are counted on the starting day, lit time is spread over the local days it was really lit. */
    fun compute(records: List<SessionRecord>, today: LocalDate, period: StatsPeriod): Stats {
        val items = records.map(::Item)
        val from = period.days?.let { today.minusDays(it - 1L) }
        val inPeriod: (LocalDate) -> Boolean = { from == null || (it >= from && it <= today) }
        val started = items.filter { inPeriod(it.startDate) }

        val litByDay = HashMap<LocalDate, Long>()
        val countByDay = HashMap<LocalDate, Int>()
        for (item in items) {
            countByDay.merge(item.startDate, 1, Int::plus)
            item.litByDay.forEach { (date, ms) -> litByDay.merge(date, ms, Long::plus) }
        }
        val days = (period.chartDays - 1 downTo 0).map { back ->
            val date = today.minusDays(back.toLong())
            DayStats(date, countByDay[date] ?: 0, litByDay[date] ?: 0L)
        }

        return Stats(
            totals = totals(items, inPeriod),
            perMode = LightMode.entries.associateWith { mode ->
                totals(items.filter { it.record.mode == mode }, inPeriod)
            },
            shakeCount = started.count { it.record.source == StartSource.SHAKE },
            buttonCount = started.count { it.record.source == StartSource.BUTTON },
            endReasons = started.mapNotNull { it.record.endReason }.groupingBy { it }.eachCount(),
            autoExtensions = started.sumOf { it.record.autoExtensions },
            unknownDuration = started.count { it.record.endReason != null && it.record.durationMs == null },
            days = days,
        )
    }

    private fun totals(items: List<Item>, inPeriod: (LocalDate) -> Boolean): Totals {
        val started = items.filter { inPeriod(it.startDate) }
        val known = started.mapNotNull { it.record.durationMs }
        return Totals(
            count = started.size,
            litMs = items.sumOf { item -> item.litByDay.filterKeys(inPeriod).values.sum() },
            meanMs = if (known.isEmpty()) null else known.sum() / known.size,
        )
    }

    private class Item(val record: SessionRecord) {
        private val zone = zoneOf(record.zoneId)
        val startDate: LocalDate = Instant.ofEpochMilli(record.startUtcMs).atZone(zone).toLocalDate()
        val litByDay: Map<LocalDate, Long> =
            record.durationMs?.let { splitByDay(record.startUtcMs, it, zone) } ?: emptyMap()
    }

    /** Splits a monotonically measured length at local midnight. Also handles 23 and 25 hour days. */
    fun splitByDay(startUtcMs: Long, durationMs: Long, zone: ZoneId): Map<LocalDate, Long> {
        val result = LinkedHashMap<LocalDate, Long>()
        var at = startUtcMs
        val end = startUtcMs + durationMs
        while (at < end) {
            val date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
            val midnight = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val stop = minOf(midnight, end)
            result.merge(date, stop - at, Long::plus)
            at = stop
        }
        return result
    }

    private fun zoneOf(id: String): ZoneId = runCatching { ZoneId.of(id) }.getOrDefault(ZoneOffset.UTC)
}
