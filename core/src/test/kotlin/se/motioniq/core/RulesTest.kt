package se.motioniq.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

class SessionTest {
    @Test
    fun `acceptans 05 smart timeout foljer taket`() {
        val s = Session(0, 30, smart = true)
        val deadlines = listOf(25, 40, 55, 70, 85).map {
            assertTrue(s.active(it * 1000L, deliberateUse = true))
            s.deadline
        }
        assertEquals(listOf(45_000L, 60_000L, 75_000L, 90_000L, 90_000L), deadlines)
        assertFalse("utgången session återupplivas aldrig", s.active(90_000, deliberateUse = true))
        assertFalse(s.addTime(90_000))
    }

    @Test
    fun `avsiktlig anvandning utan smart timeout forlanger inte`() {
        val s = Session(0, 30, smart = false)
        assertTrue(s.active(29_000, deliberateUse = true))
        assertFalse(s.active(30_000, deliberateUse = true))
        assertFalse(s.addTime(30_000))
    }

    @Test
    fun `avsiktlig anvandning med mer an 5 s kvar forlanger inte`() {
        val s = Session(0, 30, smart = true)
        assertTrue(s.active(24_999, deliberateUse = true))
        assertEquals(30_000L, s.deadline)
    }

    @Test
    fun `manuell forlangning foljer taket`() {
        val s = Session(0, 5, smart = false)
        assertTrue(s.addTime(1000))
        assertEquals(15_000L, s.deadline)
        assertFalse(s.addTime(2000))
    }

    @Test
    fun `taket ar aldrig over 60 minuter`() {
        val s = Session(0, 3600, smart = false)
        assertEquals(3_600_000L, s.cap)
        assertFalse(s.addTime(1000))
    }
}

class TimeoutInputTest {
    @Test
    fun `acceptans 04 endast 5 till 3600 sekunder`() {
        assertEquals(
            listOf(null, 5, 37, 3600, null),
            listOf("0" to "0", "0" to "5", "" to "37", "60" to "", "60" to "1").map { TimeoutInput.parse(it.first, it.second) },
        )
    }

    @Test
    fun `skrap ger fel i stallet for krasch`() {
        listOf("-1" to "30", "a" to "1", "1.5" to "0", "999999999999" to "0", "99999" to "99999").forEach {
            assertNull(it.toString(), TimeoutInput.parse(it.first, it.second))
        }
        assertEquals(90, TimeoutInput.parse(" 0 ", "90"))
    }
}

class StatsTest {
    private val stockholm = ZoneId.of("Europe/Stockholm")

    private fun at(text: String): Long = ZonedDateTime.parse("$text[Europe/Stockholm]").toInstant().toEpochMilli()

    private fun row(id: String, start: String, ms: Long?, mode: LightMode = LightMode.FLASHLIGHT) = SessionRecord(
        id = id,
        startUtcMs = at(start),
        zoneId = stockholm.id,
        mode = mode,
        source = if (mode == LightMode.CANDLE) StartSource.BUTTON else StartSource.SHAKE,
        timeoutSeconds = 30,
        durationMs = ms,
        endReason = if (ms == null) EndReason.INTERRUPTED else EndReason.TIMEOUT,
    )

    @Test
    fun `acceptans 09 tva sessioner varav en over midnatt`() {
        val rows = listOf(
            row("a", "2026-12-13T12:00:00+01:00", 10_000),
            row("b", "2026-12-13T23:59:40+01:00", 30_000),
        )
        val today = LocalDate.of(2026, 12, 14)
        val week = StatsCalculator.compute(rows, today, StatsPeriod.WEEK)
        assertEquals(Totals(count = 2, litMs = 40_000, meanMs = 20_000), week.totals)
        assertEquals(DayStats(today.minusDays(1), 2, 30_000), week.days[5])
        assertEquals(DayStats(today, 0, 10_000), week.days[6])

        val only = StatsCalculator.compute(rows, today, StatsPeriod.TODAY)
        assertEquals("antal räknas vid start, tid på rätt dygn", Totals(0, 10_000, null), only.totals)
    }

    @Test
    fun `avbrutna sessioner raknas men drar inte ned medel`() {
        val today = LocalDate.of(2026, 12, 14)
        val rows = listOf(
            row("a", "2026-12-14T10:00:00+01:00", 20_000),
            row("b", "2026-12-14T11:00:00+01:00", null),
            row("c", "2026-12-14T12:00:00+01:00", 60_000, LightMode.CANDLE),
        )
        val s = StatsCalculator.compute(rows, today, StatsPeriod.TODAY)
        assertEquals(Totals(3, 80_000, 40_000), s.totals)
        assertEquals(Totals(2, 20_000, 20_000), s.perMode[LightMode.FLASHLIGHT])
        assertEquals(Totals(1, 60_000, 60_000), s.perMode[LightMode.CANDLE])
        assertEquals(1, s.unknownDuration)
        assertEquals(2, s.shakeCount)
        assertEquals(1, s.buttonCount)
        assertEquals(mapOf(EndReason.TIMEOUT to 2, EndReason.INTERRUPTED to 1), s.endReasons)
    }

    @Test
    fun `perioder begransar och totalt tar med allt`() {
        val today = LocalDate.of(2026, 12, 14)
        val rows = listOf(
            row("ny", "2026-12-14T01:00:00+01:00", 1000),
            row("sex", "2026-12-08T01:00:00+01:00", 1000),
            row("sju", "2026-12-07T01:00:00+01:00", 1000),
            row("tjugonio", "2026-11-15T01:00:00+01:00", 1000),
            row("gammal", "2025-01-01T01:00:00+01:00", 1000),
        )
        val counts = StatsPeriod.entries.map { StatsCalculator.compute(rows, today, it).totals.count }
        assertEquals(listOf(1, 2, 4, 5), counts)
    }

    @Test
    fun `dygn med 25 timmar delas ratt`() {
        // Vintertid börjar 2026-10-25, dygnet är 25 timmar.
        val start = at("2026-10-25T00:00:00+02:00")
        val split = StatsCalculator.splitByDay(start, 26 * 3_600_000L, stockholm)
        assertEquals(
            mapOf(LocalDate.of(2026, 10, 25) to 25 * 3_600_000L, LocalDate.of(2026, 10, 26) to 3_600_000L),
            split,
        )
    }

    @Test
    fun `tom historik och okand tidszon kraschar inte`() {
        val today = LocalDate.of(2026, 12, 14)
        assertEquals(Totals(0, 0, null), StatsCalculator.compute(emptyList(), today, StatsPeriod.ALL).totals)
        val odd = row("x", "2026-12-14T10:00:00+01:00", 1000).copy(zoneId = "Mars/Olympus")
        assertEquals(1, StatsCalculator.compute(listOf(odd), today, StatsPeriod.ALL).totals.count)
    }
}

class CandleFlameTest {
    @Test
    fun `stilla ljus ror sig inte`() {
        assertEquals(FlameFrame.STILL, CandleFlame.at(12_345, 1f, still = true))
        assertEquals(FlameFrame.STILL, CandleFlame.at(12_345, 0f, still = false))
    }

    @Test
    fun `flimret ar svagt och langsamt`() {
        var previous = CandleFlame.at(0, 1f, false)
        for (t in 10L..120_000L step 10L) {
            val f = CandleFlame.at(t, 1f, false)
            assertTrue(f.glow in (1f - CandleFlame.MAX_DIM - 0.001f)..1.001f)
            assertTrue(abs(f.spread - 1f) <= CandleFlame.MAX_SPREAD + 0.001f)
            // Högst 60 procentenheter per sekund även vid fullt flimmer.
            assertTrue("hopp vid $t", abs(f.glow - previous.glow) < 0.006f)
            previous = f
        }
    }
}

class ProfileTest {
    private val pos = List(5) { doubleArrayOf(.8, .5, .5, .3) }
    private val neg = List(5) { doubleArrayOf(.2, .2, .1, .1) }
    private val profile = ShakeProfile(pos, neg, Sensitivity.NORMAL, 50)
    private val settings = AppSettings()

    @Test
    fun `textformatet bevarar profilen`() {
        val odd = ShakeProfile(pos + listOf(doubleArrayOf(1.0 / 3, 0.0, 1.0, 2.0 / 3)), neg, Sensitivity.HIGH, 25)
        val back = ProfileCodec.decode(ProfileCodec.encode(odd))!!
        assertEquals(Sensitivity.HIGH, back.sensitivity)
        assertEquals(25, back.sampleRateHz)
        back.positive.zip(odd.positive).forEach { (a, b) -> assertArrayEquals(b, a, 0.0) }
        back.negative.zip(odd.negative).forEach { (a, b) -> assertArrayEquals(b, a, 0.0) }
    }

    @Test
    fun `trasig eller gammal profil forkastas`() {
        val good = ProfileCodec.encode(profile)
        listOf("", "skräp", good.dropLast(3) + "x", good.replaceFirst("1;", "99;"), good.replace("0.8", "NaN"), "1;1;NORMAL;50;;")
            .forEach { assertNull(it, ProfileCodec.decode(it)) }
        assertNotNull(ProfileCodec.decode(good))
    }

    @Test
    fun `kandidaten styr inget forran den aktiveras`() {
        val book = ProfileBook().calibrated(profile)
        assertNull(book.governing(settings))
        assertSame(profile, book.shadowed(settings))
        val active = book.activateCandidate()
        assertSame(profile, active.governing(settings))
        assertNull(active.shadowed(settings))
    }

    @Test
    fun `annan kanslighet eller provtagning stanger av profilen`() {
        val book = ProfileBook().calibrated(profile).activateCandidate()
        assertNull(book.governing(settings.copy(sensitivity = Sensitivity.HIGH)))
        assertNull(book.governing(settings.copy(sampleRateHz = 25)))
        assertNull(book.usePersonal(false).governing(settings))
    }

    @Test
    fun `markt fel hamnar i kandidaten och kan angras`() {
        val active = ProfileBook().calibrated(profile).activateCandidate()
        val wrong = doubleArrayOf(.7, .5, .4, .3)
        val marked = active.rejected(wrong)
        assertSame(profile, marked.governing(settings))
        assertEquals(6, marked.candidate!!.negative.size)

        val switched = marked.activateCandidate()
        assertEquals(6, switched.active!!.negative.size)
        val undone = switched.undo()
        assertSame(profile, undone.active)
        assertFalse(undone.canUndo)
    }

    @Test
    fun `skugglaget raknar bada reglerna`() {
        val book = ProfileBook().calibrated(profile).counted(true).counted(false)
        assertEquals(ShadowCount(baseline = 2, model = 1), book.shadow)
    }
}

class TrainerTest {
    private val trainer = Trainer(Sensitivity.NORMAL, 50)
    private var t = 0L

    private fun feed(ms: Long, z: Double = GRAVITY) {
        val end = t + ms
        while (t < end) {
            t += 20
            trainer.onSample(MotionSample(t, 0.0, 0.0, z))
        }
    }

    private fun shake(peak: Double = 24.0) {
        feed(1400)
        feed(20, peak)
        feed(200)
        feed(20, peak)
        feed(200)
    }

    private fun calibrate() {
        trainer.startCalibration()
        repeat(5) { shake() }
        repeat(5) {
            trainer.beginRecording()
            feed(1400)
            trainer.endRecording()
        }
    }

    @Test
    fun `fem skakningar och fem vardagsrorelser ger en profil`() {
        trainer.startCalibration()
        shake()
        assertEquals(1, trainer.state.done)
        repeat(4) { shake() }
        assertEquals(TrainerPhase.EVERYDAY, trainer.state.phase)
        assertNull(trainer.profile)

        // Ett svårt exempel: grunddetektorn reagerar och avslutar själv inspelningen.
        trainer.beginRecording()
        shake(peak = 21.5)
        assertEquals(1, trainer.state.hardExamples)
        repeat(4) {
            trainer.beginRecording()
            feed(1400)
            trainer.endRecording()
        }
        assertEquals(TrainerPhase.CALIBRATED, trainer.state.phase)
        assertTrue(trainer.profile!!.isUsable)
    }

    @Test
    fun `svag signal och ensam topp ger begripligt svar`() {
        trainer.startCalibration()
        feed(1400)
        feed(20, 16.0)
        feed(1000)
        assertEquals(TrainerHint.TOO_WEAK, trainer.state.hint)
        feed(20, 24.0)
        feed(1000)
        assertEquals(TrainerHint.NOT_TWO_PEAKS, trainer.state.hint)
        assertEquals(0, trainer.state.done)
    }

    @Test
    fun `for kort inspelning forkastas`() {
        trainer.startCalibration()
        feed(100)
        feed(20, 24.0)
        feed(200)
        feed(20, 24.0)
        assertEquals(TrainerHint.INCOMPLETE, trainer.state.hint)
        assertEquals(0, trainer.state.done)
    }

    @Test
    fun `provet visar verkliga antal och rekommenderar personligt lage`() {
        calibrate()
        trainer.startTest(trainer.profile!!)
        repeat(5) {
            trainer.beginRecording()
            shake()
        }
        assertEquals(TrainerPhase.TEST_EVERYDAY, trainer.state.phase)
        repeat(5) {
            trainer.beginRecording()
            feed(1400)
            trainer.endRecording()
        }
        assertEquals(TrainerPhase.RESULT, trainer.state.phase)
        assertEquals(Evaluation(baselineHits = 5, modelHits = 5), trainer.state.evaluation)
        assertFalse(trainer.state.evaluation.recommendStandard)
    }

    @Test
    fun `uteblivna gester raknas som missar och ger standardlage`() {
        calibrate()
        trainer.startTest(trainer.profile!!)
        repeat(3) {
            trainer.beginRecording()
            shake()
        }
        repeat(2) {
            trainer.beginRecording()
            feed(5200)
            assertFalse(trainer.state.recording)
        }
        assertEquals(3, trainer.state.evaluation.modelHits)
        assertTrue(trainer.state.evaluation.recommendStandard)
    }

    @Test
    fun `rekommendationen foljer gransvardena`() {
        assertFalse(Evaluation(5, 4, 1, 1).recommendStandard)
        assertTrue(Evaluation(5, 3, 0, 0).recommendStandard)
        assertTrue(Evaluation(5, 5, 0, 1).recommendStandard)
    }
}
