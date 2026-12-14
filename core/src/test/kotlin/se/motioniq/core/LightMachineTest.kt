package se.motioniq.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightMachineTest {
    private var ids = 0
    private val machine = LightMachine { "s${++ids}" }

    private fun turnOn(mode: LightMode, now: Long) =
        machine.handle(LightEvent.TurnOn(mode, StartSource.SHAKE, 30, smart = true, now))

    private fun flashlightOn() {
        turnOn(LightMode.FLASHLIGHT, 0)
        machine.handle(LightEvent.TorchReported(true, 0))
    }

    @Test
    fun `utgangen tid vinner over samtidig gest och gesten forbrukas`() {
        flashlightOn()
        val effects = machine.handle(LightEvent.TurnOff(EndReason.SHAKE, 30_000))
        assertEquals(LightState.TurningOff(LightMode.FLASHLIGHT, EndReason.TIMEOUT), machine.state)
        assertEquals("ett enda släckkommando", 1, effects.count { it is LightEffect.SetTorch })
    }

    @Test
    fun `tandning i samma ogonblick som stearinljuset gar ut tander inte igen`() {
        turnOn(LightMode.CANDLE, 0)
        val effects = turnOn(LightMode.CANDLE, 30_000)
        assertEquals(LightState.Off, machine.state)
        assertEquals(EndReason.TIMEOUT, effects.filterIsInstance<LightEffect.SessionEnded>().single().reason)
        assertTrue(effects.none { it is LightEffect.SessionStarted })
    }

    @Test
    fun `forlangning efter deadline ateruppar inte sessionen`() {
        flashlightOn()
        machine.handle(LightEvent.AddTime(30_000))
        assertEquals(LightState.TurningOff(LightMode.FLASHLIGHT, EndReason.TIMEOUT), machine.state)
    }

    @Test
    fun `timer som vaknar for tidigt laggs om och gammalt id ignoreras`() {
        flashlightOn()
        assertEquals(
            listOf(LightEffect.ScheduleDeadline("s1", 30_000)),
            machine.handle(LightEvent.Deadline("s1", 29_990)),
        )
        assertTrue(machine.handle(LightEvent.Deadline("gammal", 29_991)).isEmpty())
        assertTrue(machine.state is LightState.On)
    }

    @Test
    fun `besked fran hardvaran behandlas aven nar tiden gatt ut`() {
        flashlightOn()
        val effects = machine.handle(LightEvent.TorchReported(false, 30_000))
        assertEquals(LightState.Off, machine.state)
        assertEquals(1, effects.count { it is LightEffect.SessionEnded })
    }
}
