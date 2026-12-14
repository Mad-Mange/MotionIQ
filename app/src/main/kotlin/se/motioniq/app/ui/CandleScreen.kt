package se.motioniq.app.ui

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import se.motioniq.app.R
import se.motioniq.core.CandleFlame
import se.motioniq.core.CandleSettings
import se.motioniq.core.FlameFrame
import se.motioniq.core.LightState

@Composable
fun CandleScreen(
    candle: CandleSettings,
    light: LightState.On,
    onChange: (CandleSettings) -> Unit,
    onOff: () -> Unit,
    onAdd: () -> Unit,
) {
    var controls by rememberSaveable { mutableStateOf(true) }
    val description = stringResource(R.string.candle_description)
    BackHandler(onBack = onOff)

    Box(Modifier.fillMaxSize()) {
        Flame(
            candle,
            Modifier
                .fillMaxSize()
                .testTag("candle")
                .clickable(remember { MutableInteractionSource() }, indication = null) { controls = !controls }
                .semantics { contentDescription = description },
        )
        Column(
            Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp).widthIn(max = 480.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AnimatedVisibility(controls, Modifier.weight(1f, fill = false)) {
                CandleControls(candle, light, onChange)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onOff,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.Background,
                        contentColor = Palette.Text,
                    ),
                ) {
                    Icon(painterResource(R.drawable.ic_power), contentDescription = null)
                    Text(stringResource(R.string.turn_off), Modifier.padding(start = 8.dp))
                }
                if (controls && light.canExtend) {
                    val label = stringResource(R.string.plus_15_description)
                    OutlinedButton(
                        onClick = onAdd,
                        modifier = Modifier.heightIn(min = 56.dp).semantics { contentDescription = label },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Palette.Background,
                            contentColor = Palette.Text,
                        ),
                    ) { Text(stringResource(R.string.plus_15)) }
                }
            }
        }
    }
}

@Composable
private fun CandleControls(candle: CandleSettings, light: LightState.On, onChange: (CandleSettings) -> Unit) {
    Surface(color = Palette.Background.copy(alpha = 0.88f), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(
                countdown(remainingMs(light)) + "  ·  " + stringResource(R.string.ends_at, endTime(light)),
                color = Palette.Text,
            )
            Control(R.string.candle_warmth, candle.warmth) { onChange(candle.copy(warmth = it)) }
            Control(R.string.candle_brightness, candle.brightness) { onChange(candle.copy(brightness = it)) }
            Control(R.string.candle_flicker, candle.flicker, enabled = !candle.still) {
                onChange(candle.copy(flicker = it))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(candle.still, role = Role.Switch) { onChange(candle.copy(still = it)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.candle_still), Modifier.weight(1f), color = Palette.Text)
                Switch(
                    candle.still,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.Amber),
                )
            }
        }
    }
}

@Composable
private fun Control(label: Int, value: Float, enabled: Boolean = true, onChange: (Float) -> Unit) {
    val name = stringResource(label)
    Text(name, color = if (enabled) Palette.Text else Palette.Muted)
    Slider(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        colors = SliderDefaults.colors(thumbColor = Palette.Amber, activeTrackColor = Palette.Amber),
        modifier = Modifier.semantics { contentDescription = name },
    )
}

/** Warm radial gradient on a dimmed background. Redraws at most about 30 times per second. */
@Composable
private fun Flame(candle: CandleSettings, modifier: Modifier) {
    val context = LocalContext.current
    // Anyone who has turned off animations on the phone gets a still light.
    val animationsOff = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val still = candle.still || candle.flicker == 0f || animationsOff
    var frame by remember { mutableStateOf(FlameFrame.STILL) }
    LaunchedEffect(still, candle.flicker) {
        if (still) {
            frame = FlameFrame.STILL
            return@LaunchedEffect
        }
        var drawn = 0L
        while (true) {
            withFrameMillis { now ->
                if (now - drawn >= 32) {
                    drawn = now
                    frame = CandleFlame.at(now, candle.flicker, still = false)
                }
            }
        }
    }
    val core = lerp(Color(0xFFFFF1D0), Color(0xFFFFC477), candle.warmth)
    val mid = lerp(Color(0xFFFFD08A), Color(0xFFE0742A), candle.warmth)
    val edge = lerp(Color(0xFF6B4A22), Color(0xFF3A1606), candle.warmth)
    Canvas(modifier) {
        val dark = Color(0xFF0B0604)
        fun dim(c: Color) = lerp(dark, c, frame.glow)
        drawRect(
            Brush.radialGradient(
                0f to dim(core),
                0.3f to dim(mid),
                1f to dim(edge),
                center = Offset(size.width / 2, size.height * 0.4f),
                radius = size.maxDimension * 0.62f * frame.spread,
            ),
        )
    }
}
