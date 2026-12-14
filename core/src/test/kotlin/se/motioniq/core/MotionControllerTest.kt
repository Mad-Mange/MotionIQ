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

        /** Status ändras utanför appen, till exempel via systempanelen. */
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
            assertTrue("ska vara tänd men är $light", light is LightState.On)
        }
    }

    private val shaking = AppSettings(shakeEnabled = true)

    private fun rig(settings: AppSettings = shaking, body: suspend Rig.() -> Unit) = runTest {
        Rig(this, settings).body()
    }

    // --- Manuell lampa och timer ---

    @Test
    fun `knappen tander och slacker och sessionen raknas en gang`() = rig(AppSettings()) {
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
    fun `timern slacker vid deadline`() = rig(AppSettings()) {
        lightUp()
        pass(29_800)
        assertTrue(torch.lit)
        pass(300)
        assertFalse(torch.lit)
        assertEquals(EndReason.TIMEOUT, log.ended.single().third)
    }

    @Test
    fun `acceptans 06 gammalt jobb slacker inte ny session`() = rig(AppSettings()) {
        lightUp()
        pass(20_000)
        controller.toggle()
        pass(50)
        lightUp()
        pass(15_000)
        assertTrue("gammal deadline har passerat", torch.lit)
        assertEquals("s2", on.sessionId)
    }

    @Test
    fun `acceptans 06 rotation behaller sessionen`() = rig(AppSettings()) {
        lightUp()
        val before = on
        controller.setForeground(true)
        assertEquals(before, on)
    }

    @Test
    fun `manuell forlangning upp till taket`() = rig(AppSettings(timeoutSeconds = 5)) {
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
    fun `nya installningar galler nasta tandning`() = rig(AppSettings()) {
        lightUp()
        controller.updateSettings(AppSettings(timeoutSeconds = 60))
        assertEquals(30_000L, on.deadline - on.startedAt)
        controller.toggle()
        pass(50)
        lightUp()
        assertEquals(60_000L, on.deadline - on.startedAt)
    }

    @Test
    fun `processorn halls vaken bara under sessionen och med tak`() = rig(AppSettings()) {
        assertNull(awakeFor)
        lightUp()
        assertEquals(100_000.0, awakeFor!!.toDouble(), 100.0)
        controller.toggle()
        pass(50)
        assertNull(awakeFor)
    }

    // --- Hårdvarufel ---

    @Test
    fun `acceptans 08 slackt via systempanel och dubbla callbacks`() = rig(AppSettings()) {
        lightUp()
        torch.external(true)
        torch.external(false)
        torch.external(false)
        assertEquals(LightState.Off, light)
        assertEquals(1, log.started.size)
        assertEquals(listOf(EndReason.EXTERNAL), log.ended.map { it.third })
    }

    @Test
    fun `acceptans 08 kameran oppnas`() = rig(AppSettings()) {
        lightUp()
        torch.lit = false
        torch.listener!!(TorchSignal.Unavailable)
        torch.listener!!(TorchSignal.Unavailable)
        assertEquals(listOf(EndReason.CAMERA_UNAVAILABLE), log.ended.map { it.third })
        controller.toggle()
        assertEquals(LightState.Failed(LightProblem.CAMERA_BUSY, maybeLit = false), light)
        assertEquals("misslyckade starter räknas inte", 1, log.started.size)
        torch.external(false)
        lightUp()
    }

    @Test
    fun `misslyckad start raknas inte och kan goras om`() = rig(AppSettings()) {
        torch.failNext = true
        controller.toggle()
        pass(50)
        assertEquals(LightState.Failed(LightProblem.CAMERA_BUSY, maybeLit = false), light)
        assertTrue(log.started.isEmpty())
        lightUp()
        assertEquals(1, log.started.size)
    }

    @Test
    fun `utebliven bekraftelse ger fel och slackkommando`() = rig(AppSettings()) {
        torch.confirms = false
        controller.toggle()
        pass(3_200)
        assertEquals(LightState.Failed(LightProblem.NOT_CONFIRMED, maybeLit = false), light)
        assertEquals(listOf(true, false), torch.commands)
        assertTrue(log.started.isEmpty())
    }

    @Test
    fun `missad callback raddas av omkontrollen`() = rig(AppSettings()) {
        torch.confirms = false
        controller.toggle()
        torch.lit = true
        pass(1_600)
        assertTrue(light is LightState.On)
    }

    @Test
    fun `misslyckad slackning forsoker igen och varnar sedan`() = rig(AppSettings()) {
        lightUp()
        torch.refusesOff = true
        controller.toggle()
        pass(5_000)
        assertEquals(LightState.Failed(LightProblem.TURN_OFF_FAILED, maybeLit = true), light)
        assertEquals(3, torch.commands.count { !it })
        assertTrue("sessionen är inte slut förrän lampan är släckt", log.ended.isEmpty())
        torch.refusesOff = false
        controller.toggle()
        pass(50)
        assertEquals(LightState.Off, light)
        assertEquals(1, log.ended.size)
    }

    @Test
    fun `slackning under tandning vinner`() = rig(AppSettings()) {
        controller.toggle()
        controller.toggle()
        pass(100)
        assertFalse(torch.lit)
        assertEquals(LightState.Off, light)
        assertTrue(log.started.isEmpty())
    }

    @Test
    fun `extern lampa tas inte over men gar att slacka med knappen`() = rig {
        torch.external(true)
        assertTrue(controller.state.value.externalTorch)
        shake()
        assertEquals(LightState.Off, light)
        assertTrue(torch.lit)
        pass(60_000)
        assertTrue("ingen timer på någon annans lampa", torch.lit)
        controller.toggle()
        pass(50)
        assertFalse(torch.lit)
        assertFalse(controller.state.value.externalTorch)
        assertTrue(log.started.isEmpty())
    }

    @Test
    fun `saknad behorighet eller blixt ger fel utan session`() = rig(AppSettings()) {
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

    // --- Gester ---

    @Test
    fun `dubbelskakning tander och nasta slacker`() = rig {
        shake()
        assertTrue(light is LightState.On)
        assertEquals(StartSource.SHAKE, log.started.single().source)
        feed(1_500)
        shake()
        assertEquals(LightState.Off, light)
        assertEquals(EndReason.SHAKE, log.ended.single().third)
    }

    @Test
    fun `skakstyrning ar av fran borjan och sensorerna ligger nere`() = rig(AppSettings()) {
        assertNull(motion.request)
        assertFalse(monitor.enabled)
    }

    @Test
    fun `acceptans 02 tackt eller okand narhetssensor blockerar tandning`() = rig {
        motion.onProximity!!(true)
        shake()
        assertEquals(LightState.Off, light)
        motion.onProximity!!(false)
        feed(500)
        shake()
        assertTrue(light is LightState.On)
    }

    @Test
    fun `okand narhetssensor blockerar och syns som begransning`() = runTest {
        val r = Rig(this, AppSettings())
        r.motion.covered = null
        r.controller.updateSettings(shaking)
        assertEquals(setOf(MonitorLimit.WAITING_FOR_PROXIMITY), r.monitor.limits)
        r.shake()
        assertEquals(LightState.Off, r.light)
    }

    @Test
    fun `fickskyddet stoppar aldrig slackning`() = rig {
        shake()
        feed(1_500)
        motion.onProximity!!(true)
        shake()
        assertEquals(LightState.Off, light)
    }

    @Test
    fun `acceptans 03 endast 800 ms stabilt nedat slacker aven med tackt sensor`() = rig {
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
    fun `tandning med skarmen nedat slacks forst efter att telefonen lyfts`() = rig(AppSettings()) {
        lightUp()
        feed(3_000, z = -GRAVITY)
        assertTrue(light is LightState.On)
        feed(200)
        feed(900, z = -GRAVITY)
        assertEquals(LightState.Off, light)
    }

    @Test
    fun `flip to off kan stangas av`() = rig(shaking.copy(flipToOff = false)) {
        shake()
        feed(2_000, z = -GRAVITY)
        assertTrue(light is LightState.On)
    }

    @Test
    fun `fordrojda handelser tander inte`() = rig {
        shake(lagMs = 1_200)
        assertEquals(LightState.Off, light)
    }

    @Test
    fun `gest som borjade medan ljuset lyste tander inte igen`() = rig(shaking.copy(timeoutSeconds = 5)) {
        lightUp()
        feed(4_700)
        feed(20, z = 24.0)
        // Timern hinner släcka mellan topparna.
        feed(460)
        feed(20, z = 24.0)
        feed(200)
        assertEquals(LightState.Off, light)
        assertEquals(1, log.started.size)
        assertEquals(EndReason.TIMEOUT, log.ended.single().third)
    }

    @Test
    fun `acceptans 05 lutning forlanger med sensorflode`() = rig(shaking.copy(smartTimeout = true)) {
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
        assertEquals("taket håller, först en ny gest tänder", 2, log.started.size)
    }

    @Test
    fun `vibration bara nar ljuset verkligen andrats`() = rig(AppSettings(vibrate = true)) {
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

    // --- Lägen, livscykel och bakgrund ---

    @Test
    fun `lagesbyte slacker men tander inte det andra`() = rig(AppSettings()) {
        lightUp()
        controller.updateSettings(AppSettings(mode = LightMode.CANDLE))
        pass(50)
        assertEquals(LightState.Off, light)
        assertEquals(EndReason.MODE_CHANGED, log.ended.single().third)
        controller.toggle()
        assertEquals(LightMode.CANDLE, on.mode)
        assertNull("stearinljus håller inte processorn vaken", awakeFor)
    }

    @Test
    fun `acceptans 07 stearinljus utan kamera stangs vid las`() = rig(AppSettings(mode = LightMode.CANDLE)) {
        permission = false
        controller.toggle()
        assertTrue(light is LightState.On)
        assertTrue(torch.commands.isEmpty())
        controller.setForeground(false, screenOff = true)
        assertEquals(LightState.Off, light)
        assertEquals(EndReason.SCREEN_OFF, log.ended.single().third)
    }

    @Test
    fun `lampan slacks nar appen lamnas utan bakgrundsstod och allt frigors`() = rig {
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
    fun `bakgrundslage behaller lampan och byter till vackande sensor`() = rig(shaking.copy(background = true)) {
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
    fun `acceptans 11 stoppad tjanst slacker och frigor`() = rig(shaking.copy(background = true)) {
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
    fun `i bakgrunden reagerar bara ficklampan`() =
        rig(shaking.copy(background = true, mode = LightMode.CANDLE)) {
            controller.setService(true)
            assertTrue(MonitorLimit.CANDLE_NEEDS_SCREEN in monitor.limits)
            controller.setForeground(false)
            assertNull(motion.request)
        }

    @Test
    fun `saknade sensorer visas arligt`() = runTest {
        val r = Rig(this, AppSettings())
        r.motion.hasProximity = false
        r.motion.hasWakeUpAccelerometer = false
        r.controller.updateSettings(shaking.copy(background = true))
        assertEquals(setOf(MonitorLimit.NO_PROXIMITY, MonitorLimit.NO_WAKE_UP_SENSOR), r.monitor.limits)
        r.shake()
        assertTrue("fungerar utan närhetssensor", r.light is LightState.On)
        r.controller.toggle()
        r.pass(50)
        r.motion.hasAccelerometer = false
        r.controller.refreshCapabilities()
        assertTrue(MonitorLimit.NO_ACCELEROMETER in r.monitor.limits)
        assertNull(r.motion.request)
        r.lightUp()
    }

    // --- Personlig profil ---

    private fun profile(positive: DoubleArray, negative: DoubleArray) =
        ShakeProfile(List(5) { positive }, List(5) { negative }, Sensitivity.NORMAL, 50)

    // Ungefär det fönster som shake() ger.
    private val likeShake = doubleArrayOf(.47, .23, .34, .04)
    private val other = doubleArrayOf(1.0, 1.0, 1.0, 1.0)
    private val calm = doubleArrayOf(0.0, 0.0, 0.0, 0.0)

    @Test
    fun `acceptans 10 profilen styr endast tandning`() = rig {
        controller.updateProfiles(ProfileBook().calibrated(profile(other, likeShake)).activateCandidate())
        feed(1_200)
        shake()
        assertEquals("nekad av profilen", LightState.Off, light)
        lightUp()
        feed(1_500)
        shake()
        assertEquals("släckning går alltid", LightState.Off, light)
        assertEquals(EndReason.SHAKE, log.ended.single().third)
    }

    @Test
    fun `personligt lage kraver uppvarmning`() = rig {
        controller.updateProfiles(ProfileBook().calibrated(profile(likeShake, calm)).activateCandidate())
        assertTrue(MonitorLimit.PERSONAL_WARM_UP in monitor.limits)
        shake()
        assertEquals("ofullständigt fönster förkastas", LightState.Off, light)
        feed(1_300)
        assertFalse(MonitorLimit.PERSONAL_WARM_UP in monitor.limits)
        shake()
        assertTrue(light is LightState.On)
    }

    @Test
    fun `skugglage jamfor men styr inte`() = rig {
        controller.updateProfiles(ProfileBook().calibrated(profile(other, likeShake)))
        feed(1_200)
        shake()
        assertTrue("grundregeln styr", light is LightState.On)
        assertEquals(listOf(false), shadow)
    }

    @Test
    fun `fel skakning kan markas en gang och slacker`() = rig {
        controller.updateProfiles(ProfileBook().calibrated(profile(likeShake, calm)).activateCandidate())
        feed(1_200)
        shake()
        assertTrue(controller.state.value.canReportFalseShake)
        assertNotNull(controller.takeFalseShake())
        pass(50)
        assertEquals(LightState.Off, light)
        assertNull(controller.takeFalseShake())
        lightUp()
        assertFalse("knapptändning kan inte märkas", controller.state.value.canReportFalseShake)
    }

    @Test
    fun `lampan tands inte under inspelning`() = rig {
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
