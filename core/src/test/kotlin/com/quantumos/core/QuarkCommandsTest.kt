package com.quantumos.core

import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuarkCommandsTest {

    @Test
    fun plainOrdersAreRecognised() {
        mapOf(
            "light the beacon" to QuarkIntent.BEACON,
            "Turn the torch off, please" to QuarkIntent.BEACON,
            "stealth" to QuarkIntent.STEALTH,
            "go dark" to QuarkIntent.STEALTH,
            "go amber" to QuarkIntent.PHOSPHOR,
            "hey QUARK, lock it" to QuarkIntent.LOCK,
            "status report" to QuarkIntent.STATUS,
        ).forEach { (text, intent) -> assertEquals(intent, QuarkCommands.intentOf(text), text) }
    }

    @Test
    fun talkIsNotAnOrder() {
        listOf(
            "what is the speed of light?", "is the beacon on?", "don't light the beacon", "why is the sky green",
            "tell me about the lamp in the hall", "點亮 beacon", "", "hello",
        ).forEach { assertNull(QuarkCommands.intentOf(it), it) }
    }

    @Test
    fun directionIsReadFromTheWords() {
        assertEquals(true, QuarkCommands.direction("light the beacon"))
        assertEquals(false, QuarkCommands.direction("put the light out"))
        assertNull(QuarkCommands.direction("beacon"))
    }

    @Test
    fun offMeansOff_evenWhenItIsAlreadyOff() = runTest {
        val engine = QuantumStateEngine(this, BootPace.SNAPPY)
        engine.beacon.attach(ObedientTorch(engine))
        val parser = QuarkParser(engine)
        parser.parseInput("beacon off"); advanceUntilIdle()
        assertFalse(engine.masterState.value.environment.isBeaconActive)
        parser.parseInput("stealth off"); advanceUntilIdle()
        assertFalse(engine.masterState.value.environment.isStealthMode)
    }

    @Test
    fun wordsOfDangerAreNeverACommand() = runTest {
        val parser = QuarkParser(QuantumStateEngine(this, BootPace.SNAPPY))
        assertFalse(parser.isCommand("I want to die"))
        assertTrue(parser.isCommand("beacon on"))
    }

    @Test
    fun spokenLines_goOnPastTheLogsCap() = runTest {
        val engine = QuantumStateEngine(this, BootPace.SNAPPY)
        val parser = QuarkParser(engine)
        var last = 0L
        repeat(230) {
            parser.railSaySomething(); advanceUntilIdle()
            val next = SpokenLines.next(engine.conversationLog.value, last)
            assertEquals(engine.conversationLog.value.last(), next, "line $it")
            last = next!!.seq
        }
        assertEquals(200, engine.conversationLog.value.size)
        assertNull(SpokenLines.next(engine.conversationLog.value, last))
        parser.parseInput("I want to die"); parser.railSaySomething(); advanceUntilIdle()
        assertNull(SpokenLines.next(engine.conversationLog.value, last), "nothing is said over a crisis reply")
    }
}
