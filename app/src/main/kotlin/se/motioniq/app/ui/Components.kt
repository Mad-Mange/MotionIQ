package se.motioniq.app.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import se.motioniq.app.R

object Palette {
    val Background = Color(0xFF10141C)
    val Surface = Color(0xFF1A212D)
    val Raised = Color(0xFF263040)
    val Text = Color(0xFFF3F6FB)
    val Muted = Color(0xFFB3BECE)
    val Outline = Color(0xFF6C7A90)
    val Mint = Color(0xFF68E5C0)
    val Amber = Color(0xFFFFC477)
    val Danger = Color(0xFFFFB4AB)
}

@Composable
fun MotionIqTheme(content: @Composable () -> Unit) {
    val base = Typography()
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Mint,
            onPrimary = Palette.Background,
            primaryContainer = Color(0xFF1E4A40),
            onPrimaryContainer = Palette.Text,
            secondary = Palette.Amber,
            onSecondary = Palette.Background,
            secondaryContainer = Palette.Raised,
            onSecondaryContainer = Palette.Text,
            background = Palette.Background,
            onBackground = Palette.Text,
            surface = Palette.Background,
            onSurface = Palette.Text,
            surfaceVariant = Palette.Raised,
            onSurfaceVariant = Palette.Muted,
            surfaceContainerLowest = Palette.Background,
            surfaceContainerLow = Palette.Surface,
            surfaceContainer = Palette.Surface,
            surfaceContainerHigh = Palette.Surface,
            surfaceContainerHighest = Palette.Raised,
            outline = Palette.Outline,
            outlineVariant = Palette.Outline,
            error = Palette.Danger,
            onError = Palette.Background,
        ),
        typography = base.copy(
            headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        ),
        content = content,
    )
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Palette.Surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (title != null) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
            }
            content()
        }
    }
}

@Composable
fun ScreenTitle(text: String) = Text(
    text,
    style = MaterialTheme.typography.headlineSmall,
    modifier = Modifier.semantics { heading() },
)

/** The whole row is a touch target and is read out as a single switch. */
@Composable
fun SwitchRow(
    title: String,
    body: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) Palette.Text else Palette.Muted)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun duration(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 60 -> stringResource(R.string.duration_seconds, s.toInt())
        s < 3600 && s % 60 == 0L -> stringResource(R.string.duration_minutes, (s / 60).toInt())
        s < 3600 -> stringResource(R.string.duration_minutes_seconds, (s / 60).toInt(), (s % 60).toInt())
        else -> stringResource(R.string.duration_hours_minutes, (s / 3600).toInt(), (s % 3600 / 60).toInt())
    }
}

/**
 * Asks for camera permission in the visible interface exactly when the flashlight is needed. If it
 * is permanently denied, the way to the phone's settings is shown.
 */
@Composable
fun rememberCameraGate(granted: () -> Boolean): (onGranted: () -> Unit) -> Unit {
    val activity = LocalActivity.current
    var explain by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val isGranted by rememberUpdatedState(granted)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val action = pending
        pending = null
        if (ok) {
            action?.invoke()
        } else if (activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false) {
            explain = true
        }
    }
    if (explain) {
        ConfirmDialog(
            title = stringResource(R.string.permission_title),
            body = stringResource(R.string.permission_body),
            confirm = stringResource(R.string.open_settings),
            onConfirm = { activity?.openAppSettings() },
            onDismiss = { explain = false },
        )
    }
    return { onGranted ->
        if (isGranted()) {
            onGranted()
        } else {
            pending = onGranted
            launcher.launch(Manifest.permission.CAMERA)
        }
    }
}

/**
 * Asks for the notification that background mode shows. The mode starts even if the answer is no,
 * and the settings page then shows where to stop it instead.
 */
@Composable
fun rememberNotificationGate(): (then: () -> Unit) -> Unit {
    val notifications = LocalContext.current.getSystemService(NotificationManager::class.java)
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        val action = pending
        pending = null
        action?.invoke()
    }
    return { then ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifications.areNotificationsEnabled()) {
            pending = then
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            then()
        }
    }
}

fun Context.openAppSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)
