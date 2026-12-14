package se.motioniq.app.ui

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import se.motioniq.app.BuildConfig
import se.motioniq.app.R
import se.motioniq.core.AppSettings
import se.motioniq.core.ControllerState
import se.motioniq.core.LightMode
import se.motioniq.core.Sensitivity

@Composable
fun SettingsScreen(
    model: MainViewModel,
    settings: AppSettings,
    control: ControllerState,
    gate: (onGranted: () -> Unit) -> Unit,
    onCalibrate: () -> Unit,
) {
    val profiles by model.profiles.collectAsStateWithLifecycle()
    // Changes that would invalidate an active profile require an explicit choice.
    var conflict by remember { mutableStateOf<((AppSettings) -> AppSettings)?>(null) }
    val change = { edit: (AppSettings) -> AppSettings ->
        val breaksProfile = profiles.governing(settings) != null && profiles.governing(edit(settings)) == null
        if (breaksProfile) conflict = edit else model.update(edit)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenTitle(stringResource(R.string.nav_settings))

        SectionCard(title = stringResource(R.string.settings_gestures)) {
            SwitchRow(
                stringResource(R.string.settings_shake),
                stringResource(R.string.settings_shake_body),
                settings.shakeEnabled,
                { on ->
                    val apply = { model.update { it.copy(shakeEnabled = on) } }
                    if (on && settings.mode == LightMode.FLASHLIGHT && model.hasFlash) gate(apply) else apply()
                },
            )
            Text(stringResource(R.string.settings_sensitivity))
            Column(Modifier.selectableGroup()) {
                Sensitivity.entries.forEach { level ->
                    SensitivityRow(level, level == settings.sensitivity) { change { it.copy(sensitivity = level) } }
                }
            }
            SwitchRow(
                stringResource(R.string.settings_flip),
                stringResource(R.string.settings_flip_body),
                settings.flipToOff,
                { on -> model.update { it.copy(flipToOff = on) } },
            )
            SwitchRow(
                stringResource(R.string.settings_vibrate),
                stringResource(R.string.settings_vibrate_body),
                settings.vibrate,
                { on -> model.update { it.copy(vibrate = on) } },
            )
        }

        SectionCard(title = stringResource(R.string.settings_time)) {
            SwitchRow(
                stringResource(R.string.settings_smart),
                stringResource(R.string.settings_smart_body),
                settings.smartTimeout,
                { on -> model.update { it.copy(smartTimeout = on) } },
                Modifier.testTag("smart"),
            )
        }

        SectionCard(title = stringResource(R.string.settings_background)) {
            BackgroundRow(model, settings, control, gate)
            SwitchRow(
                stringResource(R.string.settings_rate),
                stringResource(R.string.settings_rate_body),
                settings.sampleRateHz == 25,
                { on -> change { it.copy(sampleRateHz = if (on) 25 else 50) } },
            )
        }

        SectionCard(title = stringResource(R.string.settings_phone)) {
            Capability(R.string.phone_flash, model.hasFlash)
            Capability(R.string.phone_accelerometer, model.hasAccelerometer)
            Capability(R.string.phone_wake_up, model.hasWakeUp)
            Capability(R.string.phone_proximity, model.hasProximity)
            Text(
                stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall,
                color = Palette.Muted,
            )
        }
    }

    conflict?.let { edit ->
        ProfileConflict(
            onStandard = {
                model.usePersonal(false)
                model.update(edit)
                conflict = null
            },
            onCalibrate = {
                model.usePersonal(false)
                model.update(edit)
                conflict = null
                onCalibrate()
            },
            onDismiss = { conflict = null },
        )
    }
}

@Composable
private fun SensitivityRow(level: Sensitivity, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected, onClick = null)
        Column {
            Text(stringResource(level.label))
            Text(
                stringResource(
                    when (level) {
                        Sensitivity.LOW -> R.string.sensitivity_low_body
                        Sensitivity.NORMAL -> R.string.sensitivity_normal_body
                        Sensitivity.HIGH -> R.string.sensitivity_high_body
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.Muted,
            )
        }
    }
}

@Composable
private fun BackgroundRow(
    model: MainViewModel,
    settings: AppSettings,
    control: ControllerState,
    gate: (onGranted: () -> Unit) -> Unit,
) {
    val notifications = LocalContext.current.getSystemService(NotificationManager::class.java)
    var noticeVisible by remember { mutableStateOf(notifications.areNotificationsEnabled()) }
    LifecycleResumeEffect(Unit) {
        noticeVisible = notifications.areNotificationsEnabled()
        onPauseOrDispose {}
    }
    val enable = { model.update { it.copy(background = true) } }
    // The mode starts even if the notification is denied. The app then shows where to stop it instead.
    val askNotice = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        noticeVisible = ok
        enable()
    }
    SwitchRow(
        stringResource(R.string.settings_background_title),
        stringResource(
            if (settings.shakeEnabled) R.string.settings_background_body else R.string.settings_background_needs_shake,
        ),
        settings.background && settings.shakeEnabled,
        { on ->
            if (!on) {
                model.update { it.copy(background = false) }
            } else {
                gate {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !noticeVisible) {
                        askNotice.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        enable()
                    }
                }
            }
        },
        Modifier.testTag("background"),
        enabled = settings.shakeEnabled,
    )
    if (!model.hasWakeUp) Warning(R.string.settings_background_no_wake_up)
    if (control.backgroundRunning && !noticeVisible) Warning(R.string.settings_notification_denied)
}

@Composable
private fun Warning(text: Int) =
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = Palette.Amber)

@Composable
private fun Capability(label: Int, present: Boolean) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(stringResource(label), Modifier.weight(1f))
        Text(stringResource(if (present) R.string.yes else R.string.no), color = Palette.Muted)
    }
}

@Composable
private fun ProfileConflict(onStandard: () -> Unit, onCalibrate: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profile_conflict_title)) },
        text = { Text(stringResource(R.string.profile_conflict_body)) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onStandard) { Text(stringResource(R.string.profile_conflict_standard)) }
                TextButton(onCalibrate) { Text(stringResource(R.string.profile_conflict_calibrate)) }
                TextButton(onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
