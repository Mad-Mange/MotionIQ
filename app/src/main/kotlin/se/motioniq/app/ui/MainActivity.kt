package se.motioniq.app.ui

import android.graphics.Color
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import se.motioniq.app.MonitorService
import se.motioniq.app.R
import se.motioniq.app.container
import se.motioniq.core.LightMode
import se.motioniq.core.LightState

class MainActivity : ComponentActivity() {
    private val factory by lazy { MainViewModel.factory(container) }
    private val model: MainViewModel by viewModels { factory }
    private val train: TrainViewModel by viewModels { factory }
    private val stats: StatsViewModel by viewModels { factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent { MotionIqTheme { AppRoot(model, train, stats) } }

        // Also runs while the activity is stopped, so that the screen is restored immediately on lock.
        lifecycleScope.launch {
            combine(model.control, model.candle) { control, candle ->
                if (control.light.isCandle) candle.brightness else null
            }.distinctUntilChanged().collect(::applyCandleWindow)
        }
        // Follows the switches while the app is visible. RestartReceiver takes care of reboots.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.settings.map { s -> s != null && container.wantsBackground(s) }.distinctUntilChanged().collect { wanted ->
                    if (wanted) MonitorService.start(this@MainActivity) else MonitorService.stop(this@MainActivity)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.controller.setForeground(true)
    }

    override fun onResume() {
        super.onResume()
        // The permission may have changed in the phone's settings.
        container.controller.refreshCapabilities()
    }

    override fun onStop() {
        super.onStop()
        // On rotation the session continues as if nothing had happened.
        if (!isChangingConfigurations) {
            val screenOff = !getSystemService(PowerManager::class.java).isInteractive
            container.controller.setForeground(false, screenOff)
        }
    }

    /** Null restores the screen. Brightness and keep-awake are only changed while the candle burns. */
    private fun applyCandleWindow(brightness: Float?) {
        // The system bars stay. Hiding them shows a system dialog over the Turn off button the first time.
        window.attributes = window.attributes.apply {
            screenBrightness = when (brightness) {
                null -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                else -> 0.05f + 0.95f * brightness
            }
        }
        if (brightness == null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

val LightState.isCandle: Boolean get() = this is LightState.On && mode == LightMode.CANDLE

private const val MAX_NAV_FONT_SCALE = 1.15f

enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    HOME(R.string.nav_home, R.drawable.ic_home),
    TRAIN(R.string.nav_train, R.drawable.ic_train),
    STATS(R.string.nav_stats, R.drawable.ic_stats),
    SETTINGS(R.string.nav_settings, R.drawable.ic_settings),
}

@Composable
fun AppRoot(model: MainViewModel, train: TrainViewModel, stats: StatsViewModel) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val control by model.control.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val gate = rememberCameraGate(model::cameraGranted)
    val askNotice = rememberNotificationGate()

    Surface(Modifier.fillMaxSize(), color = Palette.Background) {
        val current = settings ?: return@Surface
        val enableShake = {
            val enable = { model.update { it.copy(shakeEnabled = true, introSeen = true) } }
            val withNotice = { if (current.background) askNotice(enable) else enable() }
            if (current.mode == LightMode.FLASHLIGHT && model.hasFlash) gate(withNotice) else withNotice()
        }
        when {
            control.light.isCandle -> {
                val candle by model.candle.collectAsStateWithLifecycle()
                CandleScreen(candle, control.light as LightState.On, model::setCandle, model::turnOff, model::addTime)
            }
            !current.introSeen -> IntroScreen(
                train = train,
                hasAccelerometer = model.hasAccelerometer,
                onEnable = enableShake,
                onCalibrate = {
                    tab = Tab.TRAIN
                    model.update { it.copy(introSeen = true) }
                },
                onSkip = { model.update { it.copy(introSeen = true) } },
            )
            else -> {
                BackHandler(enabled = tab != Tab.HOME) { tab = Tab.HOME }
                Scaffold(
                    containerColor = Palette.Background,
                    bottomBar = {
                        Column {
                            if (control.light.lit || control.externalTorch) {
                                OffBar(control.light, model::turnOff, model::addTime)
                            }
                            Navigation(tab) { tab = it }
                        }
                    },
                ) { padding ->
                    Box(Modifier.padding(padding)) {
                        when (tab) {
                            Tab.HOME -> HomeScreen(model, current, control, gate, enableShake)
                            Tab.TRAIN -> TrainScreen(train, current)
                            Tab.STATS -> StatsScreen(stats)
                            Tab.SETTINGS -> SettingsScreen(model, current, control, gate, askNotice, enableShake) {
                                tab = Tab.TRAIN
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Present on every tab for as long as something is lit. */
@Composable
private fun OffBar(light: LightState, onOff: () -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = onOff,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Palette.Text, contentColor = Palette.Background),
        ) {
            Icon(painterResource(R.drawable.ic_power), contentDescription = null)
            Text(stringResource(R.string.turn_off), Modifier.padding(start = 8.dp))
        }
        if (light is LightState.On && light.canExtend) {
            val label = stringResource(R.string.plus_15_description)
            OutlinedButton(
                onClick = onAdd,
                modifier = Modifier.heightIn(min = 56.dp).semantics { contentDescription = label },
            ) { Text(stringResource(R.string.plus_15)) }
        }
    }
}

@Composable
private fun Navigation(selected: Tab, onSelect: (Tab) -> Unit) {
    // Four labels do not fit side by side at 200% text. They are therefore kept close to normal size.
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_NAV_FONT_SCALE)),
    ) {
        NavigationBar(containerColor = Palette.Surface) {
            Tab.entries.forEach { tab ->
                NavigationBarItem(
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                    label = {
                        Text(stringResource(tab.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Palette.Background,
                        indicatorColor = Palette.Mint,
                        selectedTextColor = Palette.Text,
                        unselectedIconColor = Palette.Muted,
                        unselectedTextColor = Palette.Muted,
                    ),
                )
            }
        }
    }
}
