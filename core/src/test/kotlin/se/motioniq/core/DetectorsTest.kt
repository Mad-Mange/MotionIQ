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
    /** Antal gester när topparna ligger på givna tider i ett 1 s långt pass. Portat från Smoke.kt. */
    private fun trace(peaks: Set<Int>, pocket: Boolean = false, step: Int = 20, end: Int = 1000): Int {
        val g = GestureDetector()
        return (0..end step step).count {
            g.sample(it.toLong(), 0.0, 0.0, if (it in peaks) PEAK else STILL, pocket) is Gesture.DoubleShake
        }
    }

    @Test
    fun `en topp ger ingen gest`() = assertEquals(0, trace(setOf(100)))

    @Test
    fun `tva toppar ger en gest och sparrtiden stoppar nasta`() =
        assertEquals(1, trace(setOf(100, 300, 500, 700)))

    @Test
    fun `fickskydd blockerar`() = assertEquals(0, trace(setOf(100, 300), pocket = true))

    @Test
    fun `toppar langt isar ger ingen gest`() = assertEquals(0, trace(setOf(100, 800)))

    @Test
    fun `acceptans 01 endast 130 till 650 ms godtas`() {
        val results = listOf(129, 130, 650, 651).associateWith { gap -> trace(setOf(100, 100 + gap), step = 1) }
        assertEquals(mapOf(129 to 0, 130 to 1, 650 to 1, 651 to 0), results)
    }

    @Test
    fun `acceptans 01 ny gest inom 1200 ms ignoreras men godtas efterat`() {
        // Andra toppen vid 300 låser till 1500.
        assertEquals(1, trace(setOf(100, 300, 1100, 1300), step = 10, end = 3000))
        assertEquals(2, trace(setOf(100, 300, 1600, 1800), step = 10, end = 3000))
    }

    @Test
    fun `topparnas tider foljer med handelsen`() {
        val g = GestureDetector()
        val shakes = (0..1000 step 20).mapNotNull {
            g.sample(it.toLong(), 0.0, 0.0, if (it == 100 || it == 360) PEAK else STILL, false) as? Gesture.DoubleShake
        }
        assertEquals(listOf(Gesture.DoubleShake(100, 360)), shakes)
    }

    @Test
    fun `skarm nedat kraver 800 ms och paverkas inte av fickskydd`() {
        val g = GestureDetector()
        for (t in 0..800 step 20) {
            val event = g.sample(t.toLong(), 0.0, 0.0, -STILL, pocket = true)
            assertEquals("vid $t ms", t == 800, event == Gesture.FaceDown)
        }
    }

    @Test
    fun `lucka i provtagningen nollstaller`() {
        val g = GestureDetector()
        assertEquals(Gesture.None, g.sample(0, 0.0, 0.0, STILL, false))
        assertEquals(Gesture.None, g.sample(100, 0.0, 0.0, PEAK, false))
        assertEquals(Gesture.None, g.sample(120, 0.0, 0.0, STILL, false))
        assertEquals(Gesture.None, g.sample(400, 0.0, 0.0, PEAK, false))
    }

    @Test
    fun `gammal eller upprepad tidsstampel ignoreras`() {
        val g = GestureDetector()
        g.sample(100, 0.0, 0.0, STILL, false)
        assertEquals(Gesture.None, g.sample(100, 0.0, 0.0, PEAK, false))
        assertEquals(Gesture.None, g.sample(50, 0.0, 0.0, PEAK, false))
    }

    @Test
    fun `kansligheten styr troskeln`() {
        fun count(s: Sensitivity): Int {
            val g = GestureDetector(s.threshold)
            return (0..1000 step 20).count {
                // 10 m/s² över gravitationen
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
    fun `godtar egen gest och nekar vardagsrorelse`() {
        val model = PersonalShake(List(5) { pos }, List(5) { neg })
        assertTrue(model.accepts(pos))
        assertFalse(model.accepts(neg))
    }

    @Test
    fun `kan inte skilja lika klasser och nekar da`() =
        assertFalse(PersonalShake(List(5) { pos }, List(5) { pos }).accepts(pos))

    @Test
    fun `nekar det som ligger langt fran bada`() =
        assertFalse(PersonalShake(List(5) { pos }, List(5) { neg }).accepts(doubleArrayOf(1.0, 1.0, 1.0, 1.0)))

    @Test(expected = IllegalArgumentException::class)
    fun `kraver fem exempel per klass`() {
        PersonalShake(List(4) { pos }, List(5) { neg })
    }

    @Test(expected = IllegalArgumentException::class)
    fun `kraver andliga varden`() {
        PersonalShake(List(5) { doubleArrayOf(.1, Double.NaN, .1, .1) }, List(5) { neg })
    }
}

class ShakeFeaturesTest {
    private fun recording(peaks: Set<Int>, step: Int = 20, end: Int = 1600) =
        (0..end step step).map { MotionSample(it.toLong(), 0.0, 0.0, if (it in peaks) PEAK else STILL) }

    @Test
    fun `vektorn raknas och begransas enligt formeln`() {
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
    fun `samma inspelning ger samma vektor i kalibrering och drift`() {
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
    fun `fonstret slutar vid andra toppen`() {
        val window = MotionWindow()
        recording(setOf(1200, 1400)).forEach(window::add)
        val v = window.features(Gesture.DoubleShake(1200, 1400))!!
        // 400..1400 ms med 20 ms steg är 51 prov, varav två starka.
        assertEquals(2.0 / 51.0, v[3], 1e-9)
    }

    @Test
    fun `ofullstandiga fonster forkastas`() {
        val short = MotionWindow()
        recording(setOf(500, 700), end = 700).forEach(short::add)
        assertNull("för kort uppvärmning", short.features(Gesture.DoubleShake(500, 700)))

        val sparse = MotionWindow()
        recording(emptySet(), step = 100).forEach(sparse::add)
        assertNull("färre än 20 prov", sparse.features(1600))

        val gap = MotionWindow()
        recording(emptySet()).filter { it.t !in 1000..1220 }.forEach(gap::add)
        assertNull("lucka över 200 ms", gap.features(1600))
    }

    @Test
    fun `slutmarkering utan kandidat har intervall noll`() {
        val window = MotionWindow()
        recording(emptySet()).forEach(window::add)
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.0, 0.0), window.features(1600), 1e-9)
    }

    @Test
    fun `25 Hz racker for ett komplett fonster`() {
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
    fun `ny lutning efter stabilt grepp raknas en gang`() {
        assertEquals(0, hold(1100, 0.0))
        assertEquals(0, hold(380, 30.0))
        assertEquals(1, hold(200, 30.0))
        assertEquals(0, hold(3000, 30.0))
    }

    @Test
    fun `mindre an 25 grader racker inte`() {
        hold(1100, 0.0)
        assertEquals(0, hold(3000, 23.0))
    }

    @Test
    fun `kraver en sekunds stabilt grepp fore`() {
        hold(800, 0.0)
        assertEquals(0, hold(900, 40.0))
    }

    @Test
    fun `referensen nollstalls efter godkand rorelse`() {
        hold(1100, 0.0)
        assertEquals(1, hold(600, 40.0))
        // Tillbaka direkt, utan ny sekund av stabilt grepp.
        assertEquals(0, hold(600, 0.0))
        hold(800, 0.0)
        assertEquals(1, hold(600, 40.0))
    }

    @Test
    fun `steg skakning och skarm nedat ignoreras`() {
        var hits = 0
        // Gång: 2 Hz med 3 m/s² och en långsamt vandrande lutning på upp till 40 grader.
        repeat(600) {
            t += 20
            val bounce = STILL + 3.0 * sin(2 * PI * 2 * t / 1000.0)
            val angle = 40 * sin(2 * PI * 0.2 * t / 1000.0) * PI / 180
            if (detector.sample(MotionSample(t, 0.0, bounce * sin(angle), bounce * cos(angle)), Proximity.FREE)) hits++
        }
        assertEquals("gång", 0, hits)

        hold(1100, 0.0)
        hold(40, 0.0, extra = 14.0)
        assertEquals("skakning före", 0, hold(600, 40.0))

        hold(1100, 0.0)
        assertEquals("skärm nedåt", 0, hold(2000, 180.0))
    }

    @Test
    fun `tackt eller okand narhetssensor stoppar`() {
        hold(1100, 0.0)
        assertEquals(0, hold(600, 40.0, Proximity.COVERED))
        hold(1100, 0.0, Proximity.UNKNOWN)
        assertEquals(0, hold(600, 40.0, Proximity.UNKNOWN))
        hold(1100, 0.0, Proximity.MISSING)
        assertEquals(1, hold(600, 40.0, Proximity.MISSING))
    }
}
