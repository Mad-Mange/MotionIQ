package se.motioniq.app

import android.Manifest
import android.content.Context
import android.content.pm.ActivityInfo
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import se.motioniq.app.ui.MainActivity
import se.motioniq.core.AppSettings
import se.motioniq.core.EndReason
import se.motioniq.core.LightMode
import se.motioniq.core.LightState
import se.motioniq.core.StartSource

/** Runs the real app with the real camera service, DataStore and Room on a device or emulator. */
@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule(order = 0)
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        *listOfNotNull(
            Manifest.permission.CAMERA,
            Manifest.permission.POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= 33 },
        ).toTypedArray(),
    )

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val container = context.container
    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun reset() {
        configure(AppSettings(introSeen = true))
        container.deleteProfiles()
        container.sessions.deleteAll()
        await("empty history") { container.sessions.records.first().isEmpty() }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() {
        main { container.controller.stopMonitoring() }
        scenario.close()
        MonitorService.stop(context)
    }

    private fun configure(settings: AppSettings) {
        container.updateSettings { settings }
        await("settings") { container.settings.first { it == settings } != null }
    }

    private fun <T> main(block: () -> T): T {
        var result: T? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun await(what: String, check: suspend () -> Boolean) = runBlocking {
        val end = System.currentTimeMillis() + 8_000
        while (!check()) {
            assertTrue("waited in vain for $what", System.currentTimeMillis() < end)
            Thread.sleep(50)
        }
    }

    private val light get() = container.controller.state.value.light
    private fun awaitOn() = await("light on, now $light") { light is LightState.On }
    private fun awaitOff() = await("light off, now $light") { light == LightState.Off }
    /** Reads the app's own texts, so that the tests work in every language. */
    private fun text(id: Int, vararg args: Any): String = context.getString(id, *args)

    private fun click(text: String) =
        compose.onNode(hasText(text) and hasClickAction()).performClick()

    @Test
    fun buttonTurnsTheLightOnAndOff() {
        assumeTrue(container.torch.present)
        var hardware = false
        val callback = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                hardware = enabled
            }
        }
        val manager = context.getSystemService(CameraManager::class.java)
        manager.registerTorchCallback(callback, Handler(Looper.getMainLooper()))
        try {
            compose.onNodeWithTag("light", useUnmergedTree = true).performClick()
            awaitOn()
            await("hardware on") { hardware }
            assertTrue(container.awake.isHeld)
            compose.onNodeWithText(text(R.string.turn_off)).assertIsDisplayed().performClick()
            awaitOff()
            await("hardware off") { !hardware }
            assertFalse(container.awake.isHeld)
        } finally {
            manager.unregisterTorchCallback(callback)
        }
        val row = runBlocking {
            withTimeout(5_000) { container.sessions.records.first { it.size == 1 && it[0].endReason != null } }.single()
        }
        assertEquals(EndReason.BUTTON, row.endReason)
        assertEquals(StartSource.BUTTON, row.source)
    }

    @Test
    fun rotationDoesNotRestartTheTimer() {
        assumeTrue(container.torch.present)
        compose.onNodeWithTag("light", useUnmergedTree = true).performClick()
        awaitOn()
        val before = light as LightState.On
        scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitForIdle()
        scenario.recreate()
        compose.onNodeWithText(text(R.string.turn_off)).assertIsDisplayed()
        assertEquals(before, light)
        scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    @Test
    fun leavingTheAppTurnsOffTheLight() {
        assumeTrue(container.torch.present)
        compose.onNodeWithTag("light", useUnmergedTree = true).performClick()
        awaitOn()
        scenario.moveToState(Lifecycle.State.CREATED)
        awaitOff()
        assertFalse(container.awake.isHeld)
    }

    @Test
    fun customTimeIsValidatedAndSaved() {
        click(text(R.string.timeout_custom))
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement("60")
        fields[1].performTextReplacement("1")
        compose.onNodeWithText(text(R.string.timeout_error)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.save)).assertIsNotEnabled()
        fields[0].performTextReplacement("0")
        fields[1].performTextReplacement("37")
        click(text(R.string.save))
        await("saved time") { container.settings.value?.timeoutSeconds == 37 }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text(R.string.timeout_custom_value, text(R.string.duration_seconds, 37))).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text(R.string.timeout_custom_value, text(R.string.duration_seconds, 37))).assertIsSelected()
    }

    @Test
    fun candleControlsTheScreenAndRestoresIt() {
        configure(AppSettings(introSeen = true, mode = LightMode.CANDLE))
        compose.waitForIdle()
        main { container.controller.toggle() }
        awaitOn()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(500)
        assertTrue(windowFlag())
        assertTrue(brightness() in 0.05f..1f)
        assertFalse("no camera", container.awake.isHeld)
        compose.onNodeWithText(text(R.string.turn_off)).performClick()
        awaitOff()
        compose.mainClock.autoAdvance = true
        await("restored screen") { !windowFlag() }
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE, brightness())
    }

    @Test
    fun leavingTheAppTurnsOffTheCandleEvenInBackgroundMode() {
        configure(AppSettings(introSeen = true, mode = LightMode.CANDLE, shakeEnabled = true, background = true))
        await("background mode") { container.controller.state.value.backgroundRunning }
        main { container.controller.toggle() }
        awaitOn()
        scenario.moveToState(Lifecycle.State.CREATED)
        awaitOff()
        assertFalse(windowFlag())
    }

    @Test
    fun backgroundModeKeepsTheLightAndStopsCompletely() {
        assumeTrue(container.torch.present)
        configure(AppSettings(introSeen = true, shakeEnabled = true, background = true))
        await("background mode") { container.controller.state.value.backgroundRunning }
        compose.onNodeWithTag("light", useUnmergedTree = true).performClick()
        awaitOn()
        scenario.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(700)
        assertTrue("the light should stay on", light is LightState.On)

        context.startService(
            android.content.Intent(context, MonitorService::class.java).setAction(MonitorService.ACTION_STOP),
        )
        awaitOff()
        await("stopped service") { !container.controller.state.value.backgroundRunning }
        await("switched off in settings") { container.settings.value?.background == false }
        assertFalse(container.awake.isHeld)
    }

    @Test
    fun shakeControlRunsInTheBackgroundByDefaultAndCanBeSwitchedOff() {
        configure(AppSettings(introSeen = true, shakeEnabled = true))
        await("background mode") { container.controller.state.value.backgroundRunning }
        scenario.moveToState(Lifecycle.State.CREATED)
        Thread.sleep(700)
        assertTrue("keeps running without the app", container.controller.state.value.backgroundRunning)
        scenario.moveToState(Lifecycle.State.RESUMED)
        configure(AppSettings(introSeen = true, shakeEnabled = true, background = false))
        await("background mode off") { !container.controller.state.value.backgroundRunning }
    }

    @Test
    fun tabsAreReachableAndStatisticsCanBeDeleted() {
        click(text(R.string.nav_stats))
        compose.onNodeWithText(text(R.string.stats_empty_title)).assertIsDisplayed()
        main {
            container.controller.updateSettings(AppSettings(introSeen = true, mode = LightMode.CANDLE))
            container.controller.toggle()
            container.controller.turnOff()
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text(R.string.stats_count)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text(R.string.stats_delete)).performScrollTo().performClick()
        click(text(R.string.delete))
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text(R.string.stats_empty_title)).fetchSemanticsNodes().isNotEmpty()
        }
        click(text(R.string.nav_train))
        compose.onNodeWithText(text(R.string.train_title)).assertIsDisplayed()
        click(text(R.string.nav_settings))
        compose.onNodeWithText(text(R.string.settings_gestures)).assertIsDisplayed()
        click(text(R.string.nav_home))
        compose.onNodeWithText(text(R.string.shake_off)).assertIsDisplayed()
    }

    @Test
    fun introductionCanBeSkipped() {
        configure(AppSettings())
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text(R.string.intro_try)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text(R.string.intro_skip)).performScrollTo().performClick()
        await("introduction done") { container.settings.value?.introSeen == true }
        assertFalse("shake control is off until it is switched on", container.settings.value!!.shakeEnabled)
    }

    private fun windowFlag(): Boolean {
        var on = false
        scenario.onActivity {
            on = it.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        }
        return on
    }

    private fun brightness(): Float {
        var value = 0f
        scenario.onActivity { value = it.window.attributes.screenBrightness }
        return value
    }
}
