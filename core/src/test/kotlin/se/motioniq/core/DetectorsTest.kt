package se.motioniq.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val STILL = 9.81
private const val PEAK = 24.0

class GestureDetectorTest {
    /** Number of gestures when the peaks are at the given times in a 1 s run. Ported from Smoke.kt. */
    private fun trace(peaks: Set<Int>, pocket: Boolean = false, step: Int = 20, end: Int = 1000): Int {
        val g = GestureDetector()
        return (0..end step step).count {
            g.sample(it.toLong(), 0.0, 0.0, if (it in peaks) PEAK else STILL, pocket) is Gesture.DoubleShake
        }
    }

    @Test
    fun `one peak gives no gesture`() = assertEquals(0, trace(setOf(100)))

    @Test
    fun `two peaks give one gesture and the cooldown stops the next`() =
        assertEquals(1, trace(setOf(100, 300, 500, 700)))

    @Test
    fun `pocket guard blocks`() = assertEquals(0, trace(setOf(100, 300), pocket = true))

    /** Times of long shakes with the sensor covered, unless [covered] says otherwise. */
    private fun long(peaks: List<Int>, end: Int = 6000, covered: (Int) -> Boolean = { true }): List<Gesture.LongShake> {
        val g = GestureDetector()
        return (0..end step 10).mapNotNull {
            g.sample(it.toLong(), 0.0, 0.0, if (it in peaks) PEAK else STILL, covered(it)) as? Gesture.LongShake
        }
    }

    @Test
    fun `covered sensor requires four peaks in a row`() {
        assertEquals(emptyList<Gesture>(), long(listOf(2000, 2300, 2600)))
        assertEquals(listOf(Gesture.LongShake(2000, 2900)), long(listOf(2000, 2300, 2600, 2900)))
        assertEquals("more peaks do not repeat it", 1, long((2000..5000 step 300).toList()).size)
    }

    @Test
    fun `four covered peaks follow the same spacing as a double shake`() {
        assertEquals(1, long(listOf(2000, 2130, 2260, 2390)).size)
        assertEquals(1, long(listOf(2000, 2650, 3300, 3950)).size)
        assertEquals("too slow", 0, long(listOf(2000, 2300, 2600, 3260)).size)
        assertEquals("a bounce is not counted", 0, long(listOf(2000, 2100, 2300, 2400, 2600)).size)
    }

    @Test
    fun `a long shake must begin from calm`() {
        assertEquals("nothing is known before the first sample", 0, long(listOf(1400, 1700, 2000, 2300)).size)
        assertEquals("1490 ms", 0, long(listOf(2000, 3490, 3790, 4090, 4390)).size)
        assertEquals("1500 ms", 1, long(listOf(2000, 3500, 3800, 4100, 4400)).size)
    }

    @Test
    fun `with the sensor free a long shake is never reported`() {
        assertEquals(0, long(listOf(2000, 2300, 2600, 2900)) { false }.size)
        assertEquals("covered after a double shake", 0, long(listOf(2000, 2300, 2600, 2900)) { it > 2400 }.size)
    }

    @Test
    fun `peaks far apart give no gesture`() = assertEquals(0, trace(setOf(100, 800)))

    @Test
    fun `acceptance 01 only 130 to 650 ms is accepted`() {
        val results = listOf(129, 130, 650, 651).associateWith { gap -> trace(setOf(100, 100 + gap), step = 1) }
        assertEquals(mapOf(129 to 0, 130 to 1, 650 to 1, 651 to 0), results)
    }

    @Test
    fun `acceptance 01 new gesture within 1200 ms is ignored but accepted later`() {
        // The second peak at 300 locks until 1500.
        assertEquals(1, trace(setOf(100, 300, 1100, 1300), step = 10, end = 3000))
        assertEquals(2, trace(setOf(100, 300, 1600, 1800), step = 10, end = 3000))
    }

    @Test
    fun `the peak times come with the event`() {
        val g = GestureDetector()
        val shakes = (0..1000 step 20).mapNotNull {
            g.sample(it.toLong(), 0.0, 0.0, if (it == 100 || it == 360) PEAK else STILL, false) as? Gesture.DoubleShake
        }
        assertEquals(listOf(Gesture.DoubleShake(100, 360)), shakes)
    }

    @Test
    fun `face down requires 800 ms and ignores the pocket guard`() {
        val g = GestureDetector()
        for (t in 0..800 step 20) {
            val event = g.sample(t.toLong(), 0.0, 0.0, -STILL, pocket = true)
            assertEquals("at $t ms", t == 800, event == Gesture.FaceDown)
        }
    }

    @Test
    fun `a gap in sampling resets`() {
        val g = GestureDetector()
        assertEquals(Gesture.None, g.sample(0, 0.0, 0.0, STILL, false))
        assertEquals(Gesture.None, g.sample(100, 0.0, 0.0, PEAK, false))
        assertEquals(Gesture.None, g.sample(120, 0.0, 0.0, STILL, false))
        assertEquals(Gesture.None, g.sample(400, 0.0, 0.0, PEAK, false))
    }

    @Test
    fun `old or repeated timestamp is ignored`() {
        val g = GestureDetector()
        g.sample(100, 0.0, 0.0, STILL, false)
        assertEquals(Gesture.None, g.sample(100, 0.0, 0.0, PEAK, false))
        assertEquals(Gesture.None, g.sample(50, 0.0, 0.0, PEAK, false))
    }

    @Test
    fun `sensitivity controls the threshold`() {
        fun count(s: Sensitivity): Int {
            val g = GestureDetector(s.threshold)
            return (0..1000 step 20).count {
                // 10 m/s² above gravity
                g.sample(it.toLong(), 0.0, 0.0, if (it == 100 || it == 300) 19.81 else STILL, false) is Gesture.DoubleShake
            }
        }
        assertEquals(1, count(Sensitivity.HIGH))
        assertEquals(0, count(Sensitivity.NORMAL))
        assertEquals(0, count(Sensitivity.LOW))
    }
}

class PersonalShakeTest {
    private val pos = doubleArrayOf(.8, .5, .5, .3)
    private val neg = doubleArrayOf(.2, .2, .1, .1)

    @Test
    fun `accepts own gesture and rejects everyday movement`() {
        val model = PersonalShake(List(5) { pos }, List(5) { neg })
        assertTrue(model.accepts(pos))
        assertFalse(model.accepts(neg))
    }

    @Test
    fun `cannot tell equal classes apart and then rejects`() =
        assertFalse(PersonalShake(List(5) { pos }, List(5) { pos }).accepts(pos))

    @Test
    fun `rejects what is far from both`() =
        assertFalse(PersonalShake(List(5) { pos }, List(5) { neg }).accepts(doubleArrayOf(1.0, 1.0, 1.0, 1.0)))

    @Test(expected = IllegalArgumentException::class)
    fun `requires five examples per class`() {
        PersonalShake(List(4) { pos }, List(5) { neg })
    }

    @Test(expected = IllegalArgumentException::class)
    fun `requires finite values`() {
        PersonalShake(List(5) { doubleArrayOf(.1, Double.NaN, .1, .1) }, List(5) { neg })
    }
}

class ShakeFeaturesTest {
    private fun recording(peaks: Set<Int>, step: Int = 20, end: Int = 1600) =
        (0..end step step).map { MotionSample(it.toLong(), 0.0, 0.0, if (it in peaks) PEAK else STILL) }

    @Test
    fun `the vector is computed and clamped by the formula`() {
        val window = listOf(
            MotionSample(0, 0.0, 0.0, STILL),
            MotionSample(20, 0.0, 0.0, STILL + 12.0),
            MotionSample(40, 0.0, 0.0, STILL),
            MotionSample(60, 0.0, 0.0, STILL),
        )
        assertArrayEquals(doubleArrayOf(0.4, 0.5, 0.2, 0.25), ShakeFeatures.of(window, 130), 1e-9)
        val extreme = listOf(MotionSample(0, 0.0, 0.0, 500.0))
        assertArrayEquals(doubleArrayOf(1.0, 1.0, 1.0, 1.0), ShakeFeatures.of(extreme, 5000), 1e-9)
    }

    @Test
    fun `the same recording gives the same vector in calibration and live use`() {
        val samples = recording(setOf(1200, 1400))
        val recorder = ShakeRecorder(Sensitivity.NORMAL)
        val trained = samples.mapNotNull { recorder.sample(it) as? ShakeRecorder.Event.Shake }.single().vector

        val detector = GestureDetector()
        val window = MotionWindow()
        val live = samples.mapNotNull {
            window.add(it)
            (detector.sample(it.t, it.x, it.y, it.z, false) as? Gesture.DoubleShake)?.let(window::features)
        }.single()

        assertNotNull(trained)
        assertArrayEquals(trained, live, 0.0)
        assertEquals(200.0 / 650.0, live[2], 1e-9)
    }

    @Test
    fun `the window ends at the second peak`() {
        val window = MotionWindow()
        recording(setOf(1200, 1400)).forEach(window::add)
        val v = window.features(Gesture.DoubleShake(1200, 1400))!!
        // 400..1400 ms in 20 ms steps is 51 samples, two of them strong.
        assertEquals(2.0 / 51.0, v[3], 1e-9)
    }

    @Test
    fun `incomplete windows are rejected`() {
        val short = MotionWindow()
        recording(setOf(500, 700), end = 700).forEach(short::add)
        assertNull("warm-up too short", short.features(Gesture.DoubleShake(500, 700)))

        val sparse = MotionWindow()
        recording(emptySet(), step = 100).forEach(sparse::add)
        assertNull("fewer than 20 samples", sparse.features(1600))

        val gap = MotionWindow()
        recording(emptySet()).filter { it.t !in 1000..1220 }.forEach(gap::add)
        assertNull("gap above 200 ms", gap.features(1600))
    }

    @Test
    fun `end mark without a candidate has interval zero`() {
        val window = MotionWindow()
        recording(emptySet()).forEach(window::add)
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.0, 0.0), window.features(1600), 1e-9)
    }

    @Test
    fun `25 Hz is enough for a complete window`() {
        val window = MotionWindow()
        recording(setOf(1200, 1400), step = 40).forEach(window::add)
        assertNotNull(window.features(Gesture.DoubleShake(1200, 1400)))
    }
}

class TiltDetectorTest {
    private val detector = TiltDetector()
    private var t = 0L

    private fun hold(ms: Long, degrees: Double, proximity: Proximity = Proximity.FREE, extra: Double = 0.0): Int {
        var hits = 0
        val end = t + ms
        while (t < end) {
            t += 20
            val g = STILL + extra
            val s = MotionSample(t, 0.0, g * sin(degrees * PI / 180), g * cos(degrees * PI / 180))
            if (detector.sample(s, proximity)) hits++
        }
        return hits
    }

    @Test
    fun `new tilt after steady grip counts once`() {
        assertEquals(0, hold(1100, 0.0))
        assertEquals(0, hold(380, 30.0))
        assertEquals(1, hold(200, 30.0))
        assertEquals(0, hold(3000, 30.0))
    }

    @Test
    fun `less than 25 degrees is not enough`() {
        hold(1100, 0.0)
        assertEquals(0, hold(3000, 23.0))
    }

    @Test
    fun `requires one second of steady grip first`() {
        hold(800, 0.0)
        assertEquals(0, hold(900, 40.0))
    }

    @Test
    fun `the reference resets after an accepted movement`() {
        hold(1100, 0.0)
        assertEquals(1, hold(600, 40.0))
        // Straight back, without another second of steady grip.
        assertEquals(0, hold(600, 0.0))
        hold(800, 0.0)
        assertEquals(1, hold(600, 40.0))
    }

    @Test
    fun `steps shaking and face down are ignored`() {
        var hits = 0
        // Walking: 2 Hz with 3 m/s² and a slowly drifting tilt of up to 40 degrees.
        repeat(600) {
            t += 20
            val bounce = STILL + 3.0 * sin(2 * PI * 2 * t / 1000.0)
            val angle = 40 * sin(2 * PI * 0.2 * t / 1000.0) * PI / 180
            if (detector.sample(MotionSample(t, 0.0, bounce * sin(angle), bounce * cos(angle)), Proximity.FREE)) hits++
        }
        assertEquals("walking", 0, hits)

        hold(1100, 0.0)
        hold(40, 0.0, extra = 14.0)
        assertEquals("shaking before", 0, hold(600, 40.0))

        hold(1100, 0.0)
        assertEquals("face down", 0, hold(2000, 180.0))
    }

    @Test
    fun `covered or unknown proximity sensor stops`() {
        hold(1100, 0.0)
        assertEquals(0, hold(600, 40.0, Proximity.COVERED))
        hold(1100, 0.0, Proximity.UNKNOWN)
        assertEquals(0, hold(600, 40.0, Proximity.UNKNOWN))
        hold(1100, 0.0, Proximity.MISSING)
        assertEquals(1, hold(600, 40.0, Proximity.MISSING))
    }
}
