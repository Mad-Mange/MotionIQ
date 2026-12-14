package se.motioniq.app.ui

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.delay
import se.motioniq.app.R
import se.motioniq.core.AppSettings
import se.motioniq.core.ControllerState
import se.motioniq.core.LightMode
import se.motioniq.core.LightProblem
import se.motioniq.core.LightState
import se.motioniq.core.MonitorLimit
import se.motioniq.core.TimeoutInput
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@get:StringRes
val LightMode.label: Int
    get() = when (this) {
        LightMode.FLASHLIGHT -> R.string.mode_flashlight
        LightMode.CANDLE -> R.string.mode_candle
    }

@Composable
fun HomeScreen(
    model: MainViewModel,
    settings: AppSettings,
    control: ControllerState,
    gate: (onGranted: () -> Unit) -> Unit,
) {
    val toggle = {
        val needsCamera = settings.mode == LightMode.FLASHLIGHT && model.hasFlash &&
            !control.light.lit && !control.externalTorch
        if (needsCamera) gate(model::toggle) else model.toggle()
    }
    val status = @Composable {
        MonitorCard(settings, control) { on ->
            val enable = { model.update { it.copy(shakeEnabled = on) } }
            if (on && settings.mode == LightMode.FLASHLIGHT && model.hasFlash) gate(enable) else enable()
        }
    }
    val choices = @Composable {
        Notices(
            control = control,
            onPermission = {
                model.dismissProblem()
                gate {}
            },
            onDismiss = model::dismissProblem,
            onFalseShake = model::reportFalseShake,
        )
        ModePicker(settings.mode, model::setMode)
        TimeoutPicker(settings.timeoutSeconds, model::setTimeout)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Height is scarce in landscape. The button must never end up underneath the Turn off row.
        val buttonSize = min(240.dp, maxHeight - 16.dp)
        if (maxWidth > maxHeight && maxWidth > 560.dp) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LightButton(settings.mode, control, Modifier.weight(0.8f), maxSize = buttonSize, toggle)
                Column(
                    Modifier.weight(1.2f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    status()
                    choices()
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                status()
                LightButton(settings.mode, control, Modifier.fillMaxWidth(), maxSize = 260.dp, toggle)
                choices()
            }
        }
    }
}

@Composable
private fun MonitorCard(settings: AppSettings, control: ControllerState, onChange: (Boolean) -> Unit) {
    val limits = control.monitor.limits
    val title = when {
        !settings.shakeEnabled -> R.string.shake_off
        limits.isEmpty() -> R.string.shake_ready
        else -> R.string.shake_limited
    }
    val detail = when {
        !settings.shakeEnabled -> stringResource(R.string.shake_off_hint)
        limits.isNotEmpty() -> limits.map { stringResource(it.text) }.joinToString(" ")
        control.backgroundRunning -> stringResource(R.string.shake_background_on)
        else -> stringResource(R.string.shake_ready_hint) + " " + stringResource(R.string.shake_foreground_only)
    }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val (icon, tint) = when {
                !settings.shakeEnabled -> R.drawable.ic_train to Palette.Muted
                limits.isEmpty() -> R.drawable.ic_check to Palette.Mint
                else -> R.drawable.ic_warning to Palette.Amber
            }
            Icon(painterResource(icon), contentDescription = null, tint = tint)
            SwitchRow(stringResource(title), detail, settings.shakeEnabled, onChange, Modifier.testTag("shake"))
        }
    }
}

@get:StringRes
val MonitorLimit.text: Int
    get() = when (this) {
        MonitorLimit.NO_ACCELEROMETER -> R.string.limit_no_accelerometer
        MonitorLimit.NO_PROXIMITY -> R.string.limit_no_proximity
        MonitorLimit.WAITING_FOR_PROXIMITY -> R.string.limit_waiting_proximity
        MonitorLimit.NO_WAKE_UP_SENSOR -> R.string.limit_no_wake_up
        MonitorLimit.NO_FLASH -> R.string.limit_no_flash
        MonitorLimit.NO_CAMERA_PERMISSION -> R.string.limit_no_camera
        MonitorLimit.CANDLE_NEEDS_SCREEN -> R.string.limit_candle_screen
        MonitorLimit.PERSONAL_WARM_UP -> R.string.limit_warm_up
        MonitorLimit.PROFILE_MISMATCH -> R.string.limit_profile_mismatch
        MonitorLimit.BACKGROUND_REFUSED -> R.string.limit_background_refused
    }

/** Time left is always computed from the session's deadline and therefore never restarts. */
@Composable
fun remainingMs(light: LightState.On): Long {
    val now by produceState(SystemClock.elapsedRealtime(), light.sessionId) {
        while (true) {
            value = SystemClock.elapsedRealtime()
            delay(100)
        }
    }
    return (light.deadline - now).coerceAtLeast(0)
}

@Composable
fun endTime(light: LightState.On): String = remember(light.deadline) {
    LocalTime.now()
        .plusNanos((light.deadline - SystemClock.elapsedRealtime()) * 1_000_000)
        .format(DateTimeFormatter.ofPattern("HH:mm:ss"))
}

/** Rounds up, so that 0:00 only shows once the time is up. */
fun countdown(ms: Long): String {
    val s = (ms + 999) / 1000
    return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

@Composable
private fun LightButton(
    mode: LightMode,
    control: ControllerState,
    modifier: Modifier,
    maxSize: Dp,
    onClick: () -> Unit,
) {
    val light = control.light
    val external = control.externalTorch && mode == LightMode.FLASHLIGHT && !light.lit
    val on = light as? LightState.On
    val active = light.lit || external
    val accent = if (mode == LightMode.CANDLE) Palette.Amber else Palette.Mint
    val action = stringResource(
        when (mode) {
            LightMode.FLASHLIGHT ->
                if (active) R.string.describe_flashlight_off else R.string.describe_flashlight_on
            LightMode.CANDLE -> if (active) R.string.describe_candle_off else R.string.describe_candle_on
        },
    )
    // The end time is read out instead of the countdown, otherwise TalkBack would speak every second.
    val spoken = when {
        on != null -> stringResource(R.string.describe_lit, endTime(on))
        external -> stringResource(R.string.light_external)
        light is LightState.TurningOn -> stringResource(R.string.light_turning_on)
        light is LightState.TurningOff -> stringResource(R.string.light_turning_off)
        light is LightState.Failed && light.maybeLit -> stringResource(R.string.light_maybe_lit)
        else -> stringResource(R.string.light_is_off)
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (active) accent else Palette.Surface,
            contentColor = if (active) Palette.Background else Palette.Text,
            border = if (active) null else BorderStroke(2.dp, accent),
            modifier = Modifier
                .widthIn(max = maxSize)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clearAndSetSemantics {
                    role = Role.Button
                    contentDescription = action
                    stateDescription = spoken
                    testTag = "light"
                    onClick {
                        onClick()
                        true
                    }
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (on != null) {
                    val left = remainingMs(on)
                    val total = (on.deadline - on.startedAt).coerceAtLeast(1)
                    TimeRing(left.toFloat() / total)
                    Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            countdown(left),
                            style = MaterialTheme.typography.displayMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(stringResource(R.string.ends_at, endTime(on)), textAlign = TextAlign.Center)
                        // Does not fit in the circle with large text. The Turn off button is still shown below.
                        if (LocalDensity.current.fontScale <= 1.3f) {
                            Text(
                                stringResource(R.string.light_tap_to_turn_off),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                } else {
                    Column(
                        Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_power),
                            contentDescription = null,
                            tint = if (active) Palette.Background else accent,
                            modifier = Modifier.size(56.dp),
                        )
                        Text(
                            if (active) spoken else stringResource(R.string.light_on_button),
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeRing(fraction: Float) {
    Canvas(Modifier.fillMaxSize().padding(10.dp)) {
        val stroke = Stroke(8.dp.toPx(), cap = StrokeCap.Round)
        drawArc(Color(0x33000000), 0f, 360f, useCenter = false, style = stroke)
        drawArc(Palette.Background, -90f, 360f * fraction.coerceIn(0f, 1f), useCenter = false, style = stroke)
    }
}

@Composable
private fun Notices(
    control: ControllerState,
    onPermission: () -> Unit,
    onDismiss: () -> Unit,
    onFalseShake: () -> Unit,
) {
    val failed = control.light as? LightState.Failed
    if (failed != null) {
        NoticeCard(stringResource(failed.problem.text)) {
            when {
                failed.problem == LightProblem.NO_PERMISSION ->
                    TextButton(onPermission) { Text(stringResource(R.string.give_permission)) }
                !failed.maybeLit -> TextButton(onDismiss) { Text(stringResource(R.string.ok)) }
            }
        }
    }
    if (control.externalTorch && !control.light.lit) NoticeCard(stringResource(R.string.external_notice)) {}
    if (control.canReportFalseShake) {
        Column {
            OutlinedButton(onFalseShake, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.false_shake))
            }
            Text(
                stringResource(R.string.false_shake_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
            )
        }
    }
}

@Composable
private fun NoticeCard(text: String, action: @Composable () -> Unit) {
    SectionCard(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = Palette.Amber)
            Text(text, Modifier.weight(1f))
            action()
        }
    }
}

@get:StringRes
private val LightProblem.text: Int
    get() = when (this) {
        LightProblem.NO_FLASH -> R.string.problem_no_flash
        LightProblem.NO_PERMISSION -> R.string.problem_no_permission
        LightProblem.CAMERA_BUSY -> R.string.problem_camera_busy
        LightProblem.TURN_ON_FAILED -> R.string.problem_turn_on_failed
        LightProblem.NOT_CONFIRMED -> R.string.problem_not_confirmed
        LightProblem.TURN_OFF_FAILED -> R.string.problem_turn_off_failed
    }

@Composable
private fun ModePicker(selected: LightMode, onSelect: (LightMode) -> Unit) {
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LightMode.entries.forEach { mode ->
            val accent = if (mode == LightMode.CANDLE) Palette.Amber else Palette.Mint
            val chosen = mode == selected
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (chosen) Palette.Raised else Palette.Surface,
                border = if (chosen) BorderStroke(2.dp, accent) else null,
                modifier = Modifier
                    .weight(1f)
                    .selectable(chosen, role = Role.RadioButton) { onSelect(mode) },
            ) {
                Column(
                    Modifier.heightIn(min = 72.dp).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    val icon = if (mode == LightMode.CANDLE) R.drawable.ic_candle else R.drawable.ic_torch
                    Icon(painterResource(icon), contentDescription = null, tint = accent)
                    Text(stringResource(mode.label), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

private val presets = listOf(15, 30, 60)

@Composable
private fun TimeoutPicker(seconds: Int, onChange: (Int) -> Unit) {
    var dialog by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.timeout_title), color = Palette.Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { preset ->
                FilterChip(
                    selected = seconds == preset,
                    onClick = { onChange(preset) },
                    label = { Text(duration(preset * 1000L)) },
                )
            }
            val custom = seconds !in presets
            FilterChip(
                selected = custom,
                onClick = { dialog = true },
                label = {
                    Text(
                        if (custom) {
                            stringResource(R.string.timeout_custom_value, duration(seconds * 1000L))
                        } else {
                            stringResource(R.string.timeout_custom)
                        },
                    )
                },
            )
        }
    }
    if (dialog) TimeoutDialog(seconds, onChange) { dialog = false }
}

@Composable
private fun TimeoutDialog(seconds: Int, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var minutesText by rememberSaveable { mutableStateOf((seconds / 60).toString()) }
    var secondsText by rememberSaveable { mutableStateOf((seconds % 60).toString()) }
    val value = TimeoutInput.parse(minutesText, secondsText)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.timeout_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.timeout_dialog_body))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TimeField(R.string.timeout_minutes, minutesText, value == null, Modifier.weight(1f)) {
                        minutesText = it
                    }
                    TimeField(R.string.timeout_seconds, secondsText, value == null, Modifier.weight(1f)) {
                        secondsText = it
                    }
                }
                if (value == null) {
                    Text(
                        stringResource(R.string.timeout_error),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = value != null,
                onClick = {
                    value?.let(onSave)
                    onDismiss()
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun TimeField(
    @StringRes label: Int,
    text: String,
    error: Boolean,
    modifier: Modifier,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = text,
        onValueChange = { new -> onChange(new.filter { it in '0'..'9' }.take(4)) },
        label = { Text(stringResource(label)) },
        isError = error,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
