package se.motioniq.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@OptIn(ExperimentalCoroutinesApi::class)
class MotionControllerTest {
    private class FakeTorch(private val scope: CoroutineScope) : TorchPort {
        override var present = true
        var lit = false
        var confirms = true
        var refusesOff = false
        var failNext = false
        var listener: ((TorchSignal) -> Unit)? = null
        val commands = mutableListOf<Boolean>()

        override fun start(listener: (TorchSignal) -> Unit) {
            this.listener = listener
            recheck()
        }

        override fun set(on: Boolean, requestId: Long) {
            commands += on
            scope.launch {
                delay(40)
                when {
                    failNext -> {
                        failNext = false
                        listener?.invoke(TorchSignal.Failed(requestId, busy = true))
                    }
                    !on && refusesOff -> Unit
                    confirms && lit != on -> external(on)
                    confirms -> Unit
                }
            }
        }

        override fun recheck() {
            scope.launch { listener?.invoke(TorchSignal.Mode(lit)) }
        }

        override fun stop() {
            listener = null
        }

        /** Status changes outside the app, for example from the system panel. */
        fun external(on: Boolean) {
            lit = on
            listener?.invoke(TorchSignal.Mode(on))
        }
    }

    private class FakeMotion : MotionPort {
        override var hasAccelerometer = true
        override var hasWakeUpAccelerometer = true
        override var hasProximity = true
        var request: MotionRequest? = null
        var onSample: ((MotionSample) -> Unit)? = null
        var onProximity: ((Boolean) -> Unit)? = null
        var covered: Boolean? = false

        override fun apply(request: MotionRequest, onSample: (MotionSample) -> Unit, onProximity: (Boolean) -> Unit) {
            val fresh = this.request?.proximity != true && request.proximity
            this.request = request
            this.onSample = onSample
            this.onProximity = onProximity
            if (fresh) covered?.let(onProximity)
        }

        override fun stop() {
            request = null
            onSample = null
            onProximity = null
        }
    }

    private class FakeLog : SessionLog {
        val started = mutableListOf<SessionStart>()
        val ended = mutableListOf<Triple<String, Long, EndReason>>()
        val extended = mutableListOf<Pair<Int, Int>>()
        override fun started(start: SessionStart) {
            started += start
        }

        override fun extended(id: String, autoExtensions: Int, manualExtensions: Int) {
            extended += autoExtensions to manualExtensions
        }

        override fun ended(id: String, durationMs: Long, reason: EndReason, autoExtensions: Int, manualExtensions: Int) {
            ended += Triple(id, durationMs, reason)
        }
    }

    private class Rig(val test: TestScope, settings: AppSettings) {
        val torch = FakeTorch(test.backgroundScope)
        val motion = FakeMotion()
        val log = FakeLog()
        var vibrations = 0
        var awakeFor: Long? = null
        var permission = true
        val shadow = mutableListOf<Boolean>()
        private var ids = 0
        private val clock = object : Clock {
            override fun elapsed() = BOOT + test.currentTime
            override fun wallMillis() = 1_700_000_000_000 + test.currentTime
            override fun zoneId() = "Europe/Stockholm"
        }
        val controller = MotionController(
            scope = test.backgroundScope,
            clock = clock,
            torch = torch,
            motion = motion,
            log = log,
            haptics = { vibrations++ },
            awake = object : AwakeGuard {
                override fun hold(maxMs: Long) {
                    awakeFor = maxMs
                }

                override fun release() {
                    awakeFor = null
                }
            },
            camera = { permission },
            newId = { "s${++ids}" },
            onShadow = { shadow += it },
        )

        init {
            controller.updateSettings(settings)
            controller.setForeground(true)
            test.runCurrent()
        }

        val light get() = controller.state.value.light
        val on get() = light as LightState.On
        val monitor get() = controller.state.value.monitor

        fun feed(ms: Long, x: Double = 0.0, y: Double = 0.0, z: Double = GRAVITY, lagMs: Long = 0) {
            repeat((ms / 20).toInt()) {
                test.advanceTimeBy(20)
                test.runCurrent()
                motion.onSample?.invoke(MotionSample(clock.elapsed() - lagMs, x, y, z))
                test.runCurrent()
            }
        }

        fun tilt(ms: Long, degrees: Double) =
            feed(ms, y = GRAVITY * sin(degrees * PI / 180), z = GRAVITY * cos(degrees * PI / 180))

        fun shake(lagMs: Long = 0) {
            feed(300, lagMs = lagMs)
            feed(20, z = 24.0, lagMs = lagMs)
            feed(200, lagMs = lagMs)
            feed(20, z = 24.0, lagMs = lagMs)
            feed(100, lagMs = lagMs)
        }

        fun pass(ms: Long) {
            test.advanceTimeBy(ms)
            test.runCurrent()
        }

        fun lightUp() {
            controller.toggle()
            pass(50)
            assertTrue("should be on but is $light", light is LightState.On)
        }
    }

    private val shaking = AppSettings(shakeEnabled = true)

    private fun rig(settings: AppSettings = shaking, body: suspend Rig.() -> Unit) = runTest {
        Rig(this, settings).body()
    }

    // --- Manual light and timer ---

    @Test
    fun `the button turns on and off and the session counts once`() = rig(AppSettings()) {
        controller.toggle()
        assertEquals(LightState.TurningOn(LightMode.FLASHLIGHT), light)
        pass(50)
        assertEquals(30_000L, on.deadline - on.startedAt)
        pass(10_000)
        controller.toggle()
        pass(50)
        assertEquals(LightState.Off, light)
        assertFalse(torch.lit)
        assertEquals(1, log.started.size)
        assertEquals(1, log.ended.size)
        assertEquals(EndReason.BUTTON, log.ended.single().third)
        assertEquals(10_000.0, log.ended.single().second.toDouble(), 100.0)
    }

    @Test
    fun `the timer turns off at the deadline`() = rig(AppSettings()) {
        lightUp()
        pass(29_800)
        assertTrue(torch.lit)
        pass(300)
        assertFalse(torch.lit)
        assertEquals(EndReason.TIMEOUT, log.ended.single().third)
    }

    @Test
    fun `acceptance 06 old job does not turn off a new session`() = rig(AppSettings()) {
        lightUp()
        pass(20_000)
        controller.toggle()
        pass(50)
        lightUp()
        pass(15_000)
        assertTrue("the old deadline has passed", torch.lit)
        assertEquals("s2", on.sessionId)
    }

    @Test
    fun `acceptance 06 rotation keeps the session`() = rig(AppSettings()) {
        lightUp()
        val before = on
        controller.setForeground(true)
        assertEquals(before, on)
    }

    @Test
    fun `manual extension up to the cap`() = rig(AppSettings(timeoutSeconds = 5)) {
        lightUp()
        controller.addTime()
        assertEquals(15_000L, on.deadline - on.startedAt)
        assertFalse(on.canExtend)
        controller.addTime()
        assertEquals(listOf(0 to 1), log.extended)
        pass(14_900)
        assertTrue(torch.lit)
        pass(200)
        assertFalse(torch.lit)
    }

    @Test
    fun `new settings apply the next time it turns on`() = rig(AppSettings()) {
        lightUp()
        controller.updateSettings(AppSettings(timeoutSeconds = 60))
        assertEquals(30_000L, on.deadline - on.startedAt)
        controller.toggle()
        pass(50)
        lightUp()
        assertEquals(60_000L, on.deadline - on.startedAt)
    }

    @Test
    fun `the processor is only kept awake during the session with a cap`() = rig(AppSettings()) {
        assertNull(awakeFor)
        lightUp()
        assertEquals(100_000.0, awakeFor!!.toDouble(), 100.0)
        controller.toggle()
        pass(50)
        assertNull(awakeFor)
    }

    // --- Hardware errors ---

    @Test
    fun `acceptance 08 turned off from system panel and duplicate callbacks`() = rig(AppSettings()) {
        lightUp()
        torch.external(true)
        torch.external(false)
        torch.external(false)
        assertEquals(LightState.Off, light)
        assertEquals(1, log.started.size)
        assertEquals(listOf(EndReason.EXTERNAL), log.ended.map { it.third })
    }

    @Test
    fun `acceptance 08 camera is opened`() = rig(AppSettings()) {
        lightUp()
        torch.lit = false
        torch.listener!!(TorchSignal.Unavailable)
        torch.listener!!(TorchSignal.Unavailable)
        assertEquals(listOf(EndReason.CAMERA_UNAVAILABLE), log.ended.map { it.third })
        controller.toggle()
        assertEquals(LightState.Failed(LightProblem.CAMERA_BUSY, maybeLit = false), light)
        assertEquals("failed starts are not counted", 1, log.started.size)
        torch.external(false)
        lightUp()
    }

    @Test
    fun `failed start does not count and can be retried`() = rig(AppSettings()) {
        torch.failNext = true
        controller.toggle()
        pass(50)
        assertEquals(LightState.Failed(LightProblem.CAMERA_BUSY, maybeLit = false), light)
        assertTrue(log.started.isEmpty())
        lightUp()
        assertEquals(1, log.started.size)
    }

    @Test
    fun `missing confirmation gives an error and a turn off command`() = rig(AppSettings()) {
        torch.confirms = false
        controller.toggle()
        pass(3_200)
        assertEquals(LightState.Failed(LightProblem.NOT_CONFIRMED, maybeLit = false), light)
        assertEquals(listOf(true, false), torch.commands)
        assertTrue(log.started.isEmpty())
    }

    @Test
    fun `a missed callback is rescued by the recheck`() = rig(AppSettings()) {
        torch.confirms = false
        controller.toggle()
        torch.lit = true
        pass(1_600)
        assertTrue(light is LightState.On)
    }

    @Test
    fun `failed turn off retries and then warns`() = rig(AppSettings()) {
        lightUp()
        torch.refusesOff = true
        controller.toggle()
        pass(5_000)
        assertEquals(LightState.Failed(LightProblem.TURN_OFF_FAILED, maybeLit = true), light)
        assertEquals(3, torch.commands.count { !it })
        assertTrue("the session is not over until the light is off", log.ended.isEmpty())
        torch.refusesOff = false
        controller.toggle()
        pass(50)
        assertEquals(LightState.Off, light)
        assertEquals(1, log.ended.size)
    }

    @Test
    fun `turning off while turning on wins`() = rig(AppSettings()) {
        controller.toggle()
        controller.toggle()
        pass(100)
        assertFalse(torch.lit)
        assertEquals(LightState.Off, light)
        assertTrue(log.started.isEmpty())
    }

    @Test
    fun `external light is not taken over but the button can turn it off`() = rig {
        torch.external(true)
        assertTrue(controller.state.value.externalTorch)
        shake()
        assertEquals(LightState.Off, light)
        assertTrue(torch.lit)
        pass(60_000)
        assertTrue("no timer on someone else's light", torch.lit)
        controller.toggle()
        pass(50)
        assertFalse(torch.lit)
        assertFalse(controller.state.value.externalTorch)
        assertTrue(log.started.isEmpty())
    }

    @Test
    fun `missing permission or flash gives an error without a session`() = rig(AppSettings()) {
        permission = false
        controller.toggle()
        assertEquals(LightState.Failed(LightProblem.NO_PERMISSION, maybeLit = false), light)
        permission = true
        torch.present = false
        controller.toggle()
        assertEquals(LightState.Failed(LightProblem.NO_FLASH, maybeLit = false), light)
        controller.dismissProblem()
        assertEquals(LightState.Off, light)
        assertTrue(torch.commands.isEmpty())
    }

    // --- Gestures ---

    @Test
    fun `double shake turns on and the next turns off`() = rig {
        shake()
        assertTrue(light is LightState.On)
        assertEquals(StartSource.SHAKE, log.started.single().source)
        feed(1_500)
        shake()
        assertEquals(LightState.Off, light)
        assertEquals(EndReason.SHAKE, log.ended.single().third)
    }

    @Test
    fun `shake control is off at first and the sensors are idle`() = rig(AppSettings()) {
        assertNull(motion.request)
        assertFalse(monitor.enabled)
    }

    @Test
    fun `acceptance 02 covered or unknown proximity sensor blocks turning on`() = rig {
        motion.onProximity!!(true)
        shake()
        assertEquals(LightState.Off, light)
        motion.onProximity!!(false)
        feed(500)
        shake()
        assertTrue(light is LightState.On)
    }

    private fun Rig.shakeFour() {
        feed(1_600)
        repeat(4) {
            feed(20, z = 24.0)
            feed(280)
        }
    }

    @Test
    fun `acceptance 02 four shakes turn on with the case closed and two turn off`() = rig {
        motion.onProximity!!(true)
        shakeFour()
        assertTrue(light is LightState.On)
        assertEquals(StartSource.SHAKE, log.started.single().source)
        feed(1_500)
        shake()
        assertEquals(LightState.Off, light)
    }

    @Test
    fun `four shakes to turn off with the case closed do not turn it on again`() = rig {
        lightUp()
        motion.onProximity!!(true)
        feed(1_600)
        repeat(4) {
            feed(20, z = 24.0)
            feed(620)
        }
        assertEquals(LightState.Off, light)
        assertEquals(1, log.started.size)
    }

    @Test
    fun `running with the phone in a pocket turns on at most once and only briefly`() = rig {
        motion.onProximity!!(true)
        feed(2_000)
        var litMs = 0L
        // One minute at 170 steps per minute, harder than the threshold on every step.
        repeat(170) {
            feed(20, z = 24.0)
            feed(340)
            if (light.lit) litMs += 360
        }
        assertTrue("starts: ${log.started.size}", log.started.size <= 1)
        assertTrue("lit for $litMs ms", litMs < 3_000)
        assertEquals(LightState.Off, light)
    }

    @Test
    fun `the profile does not judge four shakes with the case closed`() = rig {
        controller.updateProfiles(ProfileBook().calibrated(profile(other, likeShake)).activateCandidate())
        motion.onProximity!!(true)
        shakeFour()
        assertTrue(light is LightState.On)
        assertFalse("there is no double shake to mark", controller.state.value.canReportFalseShake)
    }

    @Test
    fun `unknown proximity sensor blocks and shows as a limitation`() = runTest {
        val r = Rig(this, AppSettings())
        r.motion.covered = null
        r.controller.updateSettings(shaking)
        assertEquals(setOf(MonitorLimit.WAITING_FOR_PROXIMITY), r.monitor.limits)
        r.shake()
        assertEquals(LightState.Off, r.light)
    }

    @Test
    fun `pocket guard never stops turning off`() = rig {
        shake()
        feed(1_500)
        motion.onProximity!!(true)
        shake()
        assertEquals(LightState.Off, light)
    }

    @Test
    fun `acceptance 03 only 800 ms steady face down turns off even when covered`() = rig {
        shake()
        motion.onProximity!!(true)
        feed(600, z = -GRAVITY)
        assertTrue(light is LightState.On)
        feed(300)
        feed(900, z = -GRAVITY)
        assertEquals(LightState.Off, light)
        assertEquals(EndReason.FLIP, log.ended.single().third)
    }

    @Test
    fun `turned on face down it only turns off after the phone was lifted`() = rig(AppSettings()) {
        lightUp()
        feed(3_000, z = -GRAVITY)
        assertTrue(light is LightState.On)
        feed(200)
        feed(900, z = -GRAVITY)
        assertEquals(LightState.Off, light)
    }

    @Test
    fun `flip to off can be disabled`() = rig(shaking.copy(flipToOff = false)) {
        shake()
        feed(2_000, z = -GRAVITY)
        assertTrue(light is LightState.On)
    }

    @Test
    fun `delayed events do not turn on`() = rig {
        shake(lagMs = 1_200)
        assertEquals(LightState.Off, light)
    }

    @Test
    fun `gesture that began while lit does not turn on again`() = rig(shaking.copy(timeoutSeconds = 5)) {
        lightUp()
        feed(4_700)
        feed(20, z = 24.0)
        // The timer turns off in between the peaks.
        feed(460)
        feed(20, z = 24.0)
        feed(200)
        assertEquals(LightState.Off, light)
        assertEquals(1, log.started.size)
        assertEquals(EndReason.TIMEOUT, log.ended.single().third)
    }

    @Test
    fun `acceptance 05 tilt extends with a sensor stream`() = rig(shaking.copy(smartTimeout = true)) {
        lightUp()
        feed(24_800)
        var degrees = 0.0
        val deadlines = mutableListOf<Long>()
        repeat(5) {
            degrees = if (degrees == 0.0) 40.0 else 0.0
            tilt(800, degrees)
            deadlines += on.deadline - on.startedAt
            tilt(14_200, degrees)
        }
        assertEquals(listOf(45_000L, 60_000L, 75_000L, 90_000L, 90_000L), deadlines)
        assertEquals(LightState.Off, light)
        shake()
        assertEquals("the cap holds, only a new gesture turns on", 2, log.started.size)
    }

    @Test
    fun `vibration only when the light really changed`() = rig(AppSettings(vibrate = true)) {
        torch.failNext = true
        controller.toggle()
        pass(50)
        assertEquals(0, vibrations)
        lightUp()
        assertEquals(1, vibrations)
        controller.toggle()
        pass(50)
        assertEquals(2, vibrations)
    }

    // --- Modes, lifecycle and background ---

    @Test
    fun `mode change turns off but does not turn on the other`() = rig(AppSettings()) {
        lightUp()
        controller.updateSettings(AppSettings(mode = LightMode.CANDLE))
        pass(50)
        assertEquals(LightState.Off, light)
        assertEquals(EndReason.MODE_CHANGED, log.ended.single().third)
        controller.toggle()
        assertEquals(LightMode.CANDLE, on.mode)
        assertNull("the candle does not keep the processor awake", awakeFor)
    }

    @Test
    fun `acceptance 07 candle without camera closes on lock`() = rig(AppSettings(mode = LightMode.CANDLE)) {
        permission = false
        controller.toggle()
        assertTrue(light is LightState.On)
        assertTrue(torch.commands.isEmpty())
        controller.setForeground(false, screenOff = true)
        assertEquals(LightState.Off, light)
        assertEquals(EndReason.SCREEN_OFF, log.ended.single().third)
    }

    @Test
    fun `leaving the app without background turns off and releases everything`() = rig {
        shake()
        controller.setForeground(false)
        pass(100)
        assertFalse(torch.lit)
        assertEquals(EndReason.LEFT_APP, log.ended.single().third)
        assertNull(motion.request)
        assertNull(torch.listener)
        assertNull(awakeFor)
    }

    @Test
    fun `background mode keeps the light and switches to the wake-up sensor`() = rig(shaking.copy(background = true)) {
        controller.setService(true)
        shake()
        controller.setForeground(false, screenOff = true)
        assertTrue(light is LightState.On)
        assertEquals(MotionRequest(50, wakeUp = true, proximity = true, batchMs = 250), motion.request)
        feed(1_500)
        shake()
        assertEquals(LightState.Off, light)
    }

    @Test
    fun `acceptance 11 stopped service turns off and releases`() = rig(shaking.copy(background = true)) {
        controller.setService(true)
        controller.setForeground(false)
        shake()
        assertTrue(light is LightState.On)
        controller.stopMonitoring()
        pass(100)
        assertFalse(torch.lit)
        assertEquals(EndReason.SERVICE_STOPPED, log.ended.single().third)
        assertNull(motion.request)
        assertNull(torch.listener)
        assertNull(awakeFor)
    }

    @Test
    fun `only the flashlight responds in the background`() =
        rig(shaking.copy(background = true, mode = LightMode.CANDLE)) {
            controller.setService(true)
            assertTrue(MonitorLimit.CANDLE_NEEDS_SCREEN in monitor.limits)
            controller.setForeground(false)
            assertNull(motion.request)
        }

    @Test
    fun `missing sensors are shown honestly`() = runTest {
        val r = Rig(this, AppSettings())
        r.motion.hasProximity = false
        r.motion.hasWakeUpAccelerometer = false
        r.controller.updateSettings(shaking.copy(background = true))
        assertEquals(setOf(MonitorLimit.NO_PROXIMITY, MonitorLimit.NO_WAKE_UP_SENSOR), r.monitor.limits)
        r.shake()
        assertTrue("works without a proximity sensor", r.light is LightState.On)
        r.controller.toggle()
        r.pass(50)
        r.motion.hasAccelerometer = false
        r.controller.refreshCapabilities()
        assertTrue(MonitorLimit.NO_ACCELEROMETER in r.monitor.limits)
        assertNull(r.motion.request)
        r.lightUp()
    }

    // --- Personal profile ---

    private fun profile(positive: DoubleArray, negative: DoubleArray) =
        ShakeProfile(List(5) { positive }, List(5) { negative }, Sensitivity.NORMAL, 50)

    // Roughly the window that shake() produces.
    private val likeShake = doubleArrayOf(.47, .23, .34, .04)
    private val other = doubleArrayOf(1.0, 1.0, 1.0, 1.0)
    private val calm = doubleArrayOf(0.0, 0.0, 0.0, 0.0)

    @Test
    fun `acceptance 10 the profile only controls turning on`() = rig {
        controller.updateProfiles(ProfileBook().calibrated(profile(other, likeShake)).activateCandidate())
        feed(1_200)
        shake()
        assertEquals("rejected by the profile", LightState.Off, light)
        lightUp()
        feed(1_500)
        shake()
        assertEquals("turning off always works", LightState.Off, light)
        assertEquals(EndReason.SHAKE, log.ended.single().third)
    }

    @Test
    fun `personal mode requires warm-up`() = rig {
        controller.updateProfiles(ProfileBook().calibrated(profile(likeShake, calm)).activateCandidate())
        assertTrue(MonitorLimit.PERSONAL_WARM_UP in monitor.limits)
        shake()
        assertEquals("an incomplete window is rejected", LightState.Off, light)
        feed(1_300)
        assertFalse(MonitorLimit.PERSONAL_WARM_UP in monitor.limits)
        shake()
        assertTrue(light is LightState.On)
    }

    @Test
    fun `shadow mode compares but does not control`() = rig {
        controller.updateProfiles(ProfileBook().calibrated(profile(other, likeShake)))
        feed(1_200)
        shake()
        assertTrue("the basic rule is in control", light is LightState.On)
        assertEquals(listOf(false), shadow)
    }

    @Test
    fun `a wrong shake can be marked once and turns off`() = rig {
        controller.updateProfiles(ProfileBook().calibrated(profile(likeShake, calm)).activateCandidate())
        feed(1_200)
        shake()
        assertTrue(controller.state.value.canReportFalseShake)
        assertNotNull(controller.takeFalseShake())
        pass(50)
        assertEquals(LightState.Off, light)
        assertNull(controller.takeFalseShake())
        lightUp()
        assertFalse("a button start cannot be marked", controller.state.value.canReportFalseShake)
    }

    @Test
    fun `the light does not turn on while recording`() = rig {
        lightUp()
        val seen = mutableListOf<MotionSample>()
        controller.beginCapture { seen += it }
        shake()
        assertEquals(LightState.Off, light)
        assertTrue(seen.isNotEmpty())
        assertEquals(1, log.started.size)
        controller.endCapture()
        shake()
        assertTrue(light is LightState.On)
    }

    private companion object {
        const val BOOT = 500_000L
    }
}
