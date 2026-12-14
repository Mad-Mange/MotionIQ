package se.motioniq.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import se.motioniq.app.R
import se.motioniq.core.DayStats
import se.motioniq.core.EndReason
import se.motioniq.core.Stats
import se.motioniq.core.StatsPeriod
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val DAY_PATTERN = "EEE d MMM"
private const val SHORT_PATTERN = "d MMM"

@Composable
fun StatsScreen(model: StatsViewModel) {
    val view by model.stats.collectAsStateWithLifecycle()
    val period by model.period.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val current = view ?: return

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenTitle(stringResource(R.string.nav_stats))
        if (current.empty) {
            SectionCard(title = stringResource(R.string.stats_empty_title)) {
                Text(stringResource(R.string.stats_empty_body), color = Palette.Muted)
            }
            return@Column
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatsPeriod.entries.forEach {
                FilterChip(
                    selected = it == period,
                    onClick = { model.setPeriod(it) },
                    label = { Text(stringResource(it.label)) },
                )
            }
        }
        Numbers(current.stats)
        DayChart(current.stats.days)
        Breakdown(current.stats)
        TextButton({ confirmDelete = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.stats_delete), color = Palette.Danger)
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.stats_delete),
            body = stringResource(R.string.stats_delete_body),
            confirm = stringResource(R.string.delete),
            onConfirm = model::deleteAll,
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun Numbers(stats: Stats) {
    val none = stringResource(R.string.stats_none)
    SectionCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Number(R.string.stats_count, stats.totals.count.toString(), Modifier.weight(1f))
            Number(R.string.stats_lit, duration(stats.totals.litMs), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Number(R.string.stats_mean, stats.totals.meanMs?.let { duration(it) } ?: none, Modifier.weight(1f))
            Number(R.string.stats_extensions, stats.autoExtensions.toString(), Modifier.weight(1f))
        }
        if (stats.unknownDuration > 0) {
            Text(
                pluralStringResource(R.plurals.stats_unknown, stats.unknownDuration, stats.unknownDuration),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
            )
        }
    }
}

@Composable
private fun Number(@StringRes label: Int, value: String, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
    }
}

@Composable
private fun Breakdown(stats: Stats) {
    SectionCard(title = stringResource(R.string.stats_source)) {
        Line(stringResource(R.string.stats_shake), stats.shakeCount.toString())
        Line(stringResource(R.string.stats_button), stats.buttonCount.toString())
    }
    if (stats.endReasons.isNotEmpty()) {
        SectionCard(title = stringResource(R.string.stats_reasons)) {
            stats.endReasons.entries.sortedByDescending { it.value }.forEach { (reason, count) ->
                Line(stringResource(reason.label), count.toString())
            }
        }
    }
    SectionCard(title = stringResource(R.string.stats_modes)) {
        val none = stringResource(R.string.stats_none)
        stats.perMode.forEach { (mode, totals) ->
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(stringResource(mode.label), fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(
                        R.string.stats_mode_line,
                        pluralStringResource(R.plurals.stats_times, totals.count, totals.count),
                        duration(totals.litMs),
                        totals.meanMs?.let { duration(it) } ?: none,
                    ),
                    color = Palette.Muted,
                )
            }
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

/** A single series, so one hue is enough. Tap a bar for exact figures. The list is the text version. */
@Composable
private fun DayChart(days: List<DayStats>) {
    var selected by rememberSaveable(days.size) { mutableIntStateOf(days.lastIndex) }
    var list by rememberSaveable { mutableStateOf(false) }
    val max = days.maxOf { it.litMs }
    val top = days.maxBy { it.litMs }
    val description = if (max == 0L) {
        stringResource(R.string.stats_chart_empty)
    } else {
        stringResource(R.string.stats_chart_description, top.date.text(), duration(max))
    }
    SectionCard(title = stringResource(R.string.stats_chart_title, days.size)) {
        if (max == 0L) {
            Text(description, color = Palette.Muted)
            return@SectionCard
        }
        Text(days[selected.coerceIn(days.indices)].line(), Modifier.testTag("day"))
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(140.dp)
                .semantics { contentDescription = description }
                .pointerInput(days.size) {
                    // The whole column is a touch target, not just the coloured part.
                    detectTapGestures { at ->
                        selected = (at.x / size.width * days.size).toInt().coerceIn(days.indices)
                    }
                },
        ) {
            val slot = size.width / days.size
            val bar = minOf(slot - 2.dp.toPx(), 28.dp.toPx())
            val base = size.height - 1.dp.toPx()
            drawLine(Palette.Outline, Offset(0f, base), Offset(size.width, base), 1.dp.toPx())
            days.forEachIndexed { i, day ->
                if (day.litMs == 0L) return@forEachIndexed
                val height = (day.litMs.toFloat() / max * base).coerceAtLeast(3.dp.toPx())
                val left = slot * i + (slot - bar) / 2
                val radius = CornerRadius(minOf(4.dp.toPx(), bar / 2, height))
                val shape = Path().apply {
                    addRoundRect(
                        RoundRect(
                            Rect(Offset(left, base - height), Size(bar, height)),
                            topLeft = radius,
                            topRight = radius,
                        ),
                    )
                }
                drawPath(shape, Palette.Mint, alpha = if (i == selected) 1f else 0.55f)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(days.first(), days.last()).forEach {
                Text(
                    it.date.text(SHORT_PATTERN),
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.Muted,
                )
            }
        }
        TextButton({ list = !list }, Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(if (list) R.string.stats_hide_list else R.string.stats_show_list))
        }
        if (list) days.filter { it.litMs > 0 || it.count > 0 }.asReversed().forEach { Text(it.line()) }
    }
}

@Composable
private fun DayStats.line() = stringResource(
    R.string.stats_day_line,
    date.text(),
    duration(litMs),
    pluralStringResource(R.plurals.stats_times, count, count),
)

@Composable
private fun LocalDate.text(pattern: String = DAY_PATTERN): String {
    val tag = stringResource(R.string.date_locale)
    return remember(this, pattern, tag) {
        val locale = Locale.forLanguageTag(tag)
        // Swedish abbreviations end with a period, which clashes with the colon after the date.
        format(DateTimeFormatter.ofPattern(pattern, locale))
            .replace(".", "")
            .replaceFirstChar { it.titlecase(locale) }
    }
}

@get:StringRes
private val StatsPeriod.label: Int
    get() = when (this) {
        StatsPeriod.TODAY -> R.string.period_today
        StatsPeriod.WEEK -> R.string.period_week
        StatsPeriod.MONTH -> R.string.period_month
        StatsPeriod.ALL -> R.string.period_all
    }

@get:StringRes
private val EndReason.label: Int
    get() = when (this) {
        EndReason.BUTTON -> R.string.reason_button
        EndReason.NOTIFICATION -> R.string.reason_notification
        EndReason.SHAKE -> R.string.reason_shake
        EndReason.FLIP -> R.string.reason_flip
        EndReason.TIMEOUT -> R.string.reason_timeout
        EndReason.MODE_CHANGED -> R.string.reason_mode
        EndReason.LEFT_APP -> R.string.reason_left
        EndReason.SCREEN_OFF -> R.string.reason_screen_off
        EndReason.SERVICE_STOPPED -> R.string.reason_service
        EndReason.CALIBRATION -> R.string.reason_calibration
        EndReason.EXTERNAL -> R.string.reason_external
        EndReason.CAMERA_UNAVAILABLE -> R.string.reason_camera
        EndReason.INTERRUPTED -> R.string.reason_interrupted
    }
