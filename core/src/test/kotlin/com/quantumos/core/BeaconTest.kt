package com.quantumos.core

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A torch that does as it's told and confirms at once. */
internal class ObedientTorch(private val engine: QuantumStateEngine) : TorchDriver {
    override fun light() = engine.beacon.torchReported(TorchReading.ON)
    override fun douse() = engine.beacon.torchReported(TorchReading.OFF)
}

/** A torch that only writes its orders down; the test plays Android. */
private class SilentTorch : TorchDriver {
    val orders = mutableListOf<BeaconCommand>()
    override fun light() { orders += BeaconCommand.LIGHT }
    override fun douse() { orders += BeaconCommand.DOUSE }
}

class BeaconTest {

    private val torch = SilentTorch()

    private fun TestScope.unit(): QuantumStateEngine =
        QuantumStateEngine(this, BootPace.SNAPPY).also {
            it.beacon.attach(torch)
            it.beacon.torchReported(TorchReading.OFF)
        }

    private val QuantumStateEngine.status get() = masterState.value.environment.beacon
    private val QuantumStateEngine.lines get() = conversationLog.value.map { it.line }

    @Test
    fun activeOnlyOnceAndroidConfirms() = runTest {
        val e = unit()
        e.askBeacon()
        assertEquals(BeaconStatus.LIGHTING, e.status)
        assertFalse(e.masterState.value.environment.isBeaconActive)
        e.beacon.torchReported(TorchReading.ON)
        assertEquals(BeaconStatus.ON, e.status)
        advanceUntilIdle()
        assertEquals(BeaconStatus.ON, e.status, "the timer must not outlive the answer")
    }

    @Test
    fun noAnswerIsAFaultAndTheLampIsOrderedOff() = runTest {
        val e = unit()
        e.askBeacon(); advanceUntilIdle()
        assertEquals(BeaconStatus.FAULT, e.status)
        assertEquals(listOf(BeaconCommand.LIGHT, BeaconCommand.DOUSE), torch.orders)
        e.askBeacon()
        e.beacon.torchReported(TorchReading.ON)
        assertEquals(BeaconStatus.ON, e.status, "the next press tries again")
    }

    @Test
    fun cameraTakesTheTorch_andItComesBackByItself() = runTest {
        val e = unit()
        e.askBeacon(); e.beacon.torchReported(TorchReading.ON)
        // Some units report OFF before "unavailable".
        e.beacon.torchReported(TorchReading.OFF)
        e.beacon.torchReported(TorchReading.TAKEN)
        assertEquals(BeaconStatus.TAKEN, e.status)
        advanceUntilIdle()
        assertEquals(BeaconStatus.TAKEN, e.status)
        e.beacon.torchReported(TorchReading.OFF)      // camera closed
        e.beacon.torchReported(TorchReading.ON)
        assertEquals(BeaconStatus.ON, e.status)
        assertEquals(listOf(BeaconCommand.LIGHT, BeaconCommand.LIGHT), torch.orders)
    }

    @Test
    fun anotherLensPutsItOutWithoutSayingUnavailable() = runTest {
        val e = unit()
        e.askBeacon(); e.beacon.torchReported(TorchReading.ON)
        e.beacon.torchReported(TorchReading.OFF)
        e.beacon.cameraReported(busy = true)
        advanceUntilIdle()
        assertEquals(BeaconStatus.TAKEN, e.status)
        e.beacon.cameraReported(busy = false)
        assertEquals(BeaconCommand.LIGHT, torch.orders.last())
    }

    @Test
    fun switchedOffWhileTheCameraHasIt_staysDark() = runTest {
        val e = unit()
        e.beacon.torchReported(TorchReading.TAKEN)
        e.askBeacon()
        assertEquals(BeaconStatus.TAKEN, e.status)
        e.askBeacon()
        assertEquals(BeaconStatus.DARK, e.status)
        e.beacon.torchReported(TorchReading.OFF); advanceUntilIdle()
        assertTrue(torch.orders.isEmpty())
    }

    @Test
    fun putOutByHandElsewhere_isNotLitAgain() = runTest {
        val e = unit()
        e.askBeacon(); e.beacon.torchReported(TorchReading.ON)
        e.beacon.torchReported(TorchReading.OFF); advanceUntilIdle()
        assertEquals(BeaconStatus.DARK, e.status)
        assertEquals(listOf(BeaconCommand.LIGHT), torch.orders)
        assertTrue(e.systemLogs.value.any { "outside QuantumOS" in it })
    }

    @Test
    fun litByHandElsewhere_shows_andOnePressPutsItOut() = runTest {
        val e = unit()
        e.beacon.torchReported(TorchReading.ON)
        assertEquals(BeaconStatus.ON, e.status)
        e.askBeacon()
        assertEquals(listOf(BeaconCommand.DOUSE), torch.orders)
        assertEquals(BeaconStatus.ON, e.status, "still lit until Android says otherwise")
        e.beacon.torchReported(TorchReading.OFF)
        assertEquals(BeaconStatus.DARK, e.status)
    }

    @Test
    fun inUseWithoutACameraReport_triesAgain_thenGivesUp() = runTest {
        val e = unit()
        e.askBeacon()
        e.beacon.refused(inUse = true, detail = "CAMERA IN USE")
        assertEquals(BeaconStatus.TAKEN, e.status)
        advanceTimeBy(2001); runCurrent()
        assertEquals(listOf(BeaconCommand.LIGHT, BeaconCommand.LIGHT), torch.orders)
        repeat(5) { e.beacon.refused(true, "CAMERA IN USE"); advanceTimeBy(2001); runCurrent() }
        assertEquals(BeaconStatus.FAULT, e.status)
        assertEquals("CAMERA IN USE", e.masterState.value.environment.beaconFault)
    }

    @Test
    fun quarkSaysOnlyWhatIsConfirmed() = runTest {
        val e = unit()
        val parser = QuarkParser(e)
        parser.railLightBeacon(); runCurrent()
        assertTrue(e.lines.isEmpty(), "nothing to say before the lamp answers")
        e.beacon.torchReported(TorchReading.TAKEN); advanceUntilIdle()
        assertTrue("not lit" in e.lines.single(), e.lines.single())

        parser.parseInput("beacon off"); advanceUntilIdle()
        assertTrue("dark" in e.lines.last().lowercase() || "out" in e.lines.last(), e.lines.last())

        e.beacon.torchReported(TorchReading.OFF)
        parser.railLightBeacon(); e.beacon.noFlashFound(); advanceUntilIdle()
        assertTrue("no flash" in e.lines.last(), e.lines.last())
    }

    @Test
    fun noDriver_isAFault_notALight() = runTest {
        val e = QuantumStateEngine(this, BootPace.SNAPPY)
        e.askBeacon(); advanceUntilIdle()
        assertEquals(BeaconStatus.FAULT, e.status)
    }

    @Test
    fun stealthDropsOnlyWhenTheLampIsLit() = runTest {
        val e = unit()
        e.toggleStealthMode()
        e.askBeacon(); advanceUntilIdle()
        assertEquals(BeaconStatus.FAULT, e.status)
        assertTrue(e.masterState.value.environment.isStealthMode)
    }

    @Test
    fun stealthCallsOffALampThatWaitsForTheCamera() = runTest {
        val e = unit()
        e.askBeacon()
        e.beacon.torchReported(TorchReading.TAKEN)
        e.toggleStealthMode()
        e.beacon.torchReported(TorchReading.OFF); advanceUntilIdle()
        assertEquals(listOf(BeaconCommand.LIGHT), torch.orders, "it must not light in stealth")
        assertTrue(e.masterState.value.environment.isStealthMode)
    }
}
