package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * The LOG register's parser.
 *
 * The lines under test are REAL ones, copied from the engine's own `logEvent` call sites, because
 * the whole point of a parser over a schema change is that it has to cope with what forty hand-
 * written call sites actually emit rather than with what a convention says they should.
 */
class LogRegisterTest {

    @Test
    fun `a conventional line yields all three fields`() {
        val r = LogRegister.parse("[1750000000000] SYSTEM: Initiating cold-boot sequence.")
        assertEquals(1750000000000L, r.timeMs)
        assertEquals("SYSTEM", r.subsystem)
        assertEquals("Initiating cold-boot sequence.", r.message)
    }

    @Test
    fun `the real call sites all parse`() {
        // Lifted verbatim from QuantumStateEngine.
        val lines = listOf(
            "[1] SYSTEM: Launcher entry ready.",
            "[2] CONFIG: Boot pace -> SNAPPY",
            "[3] NAV_CH: Channel -> [STATUS]",
            "[4] ENV: Phosphor line shifted -> AMBER",
            "[5] QUARK: Intelligence framework online.",
            "[6] ENV: Stealth ENGAGED — emission dimmed",
        )
        val parsed = LogRegister.parseAll(lines)
        assertTrue(parsed.all { it.timeMs != null }, "every line has a stamp")
        assertTrue(parsed.all { it.subsystem != null }, "every line has a tag")
        assertEquals(
            listOf("SYSTEM", "CONFIG", "NAV_CH", "ENV", "QUARK"),
            LogRegister.subsystemsIn(parsed),
        )
    }

    @Test
    fun `prose containing a colon is not mistaken for a tag`() {
        // COMMS emits this shape. Treating everything before the first colon as a subsystem would
        // invent a tag of `Transmission uplinked on COMMAND` and eat half the message with it.
        val r = LogRegister.parse("[7] Transmission uplinked on COMMAND: \"hold position\"")
        assertNull(r.subsystem)
        assertEquals("Transmission uplinked on COMMAND: \"hold position\"", r.message)
        assertEquals(7L, r.timeMs)
    }

    @Test
    fun `a bracketed word that is not a stamp is left alone`() {
        // Losing the first word of a line because it happened to be bracketed would be a silent
        // corruption of the one surface an Operator reads to find out what happened.
        val r = LogRegister.parse("[INTERCEPT] payload decoded")
        assertNull(r.timeMs)
        assertEquals("[INTERCEPT] payload decoded", r.message)
    }

    @Test
    fun `an unconventional line survives intact`() {
        val r = LogRegister.parse("no stamp, no tag, still a real event")
        assertNull(r.timeMs)
        assertNull(r.subsystem)
        assertEquals("no stamp, no tag, still a real event", r.message)
    }

    @Test
    fun `an untagged line is never filtered away`() {
        // A filter that can hide the irregular line is a filter that can hide the one that matters.
        val untagged = LogRegister.parse("something unusual happened")
        assertTrue(LogRegister.matches(untagged, "ENV"))
        assertTrue(LogRegister.matches(untagged, null))

        val env = LogRegister.parse("[1] ENV: Beacon DARK")
        assertTrue(LogRegister.matches(env, "ENV"))
        assertTrue(!LogRegister.matches(env, "QUARK"))
        assertTrue(LogRegister.matches(env, null))
    }

    @Test
    fun `an empty message is not fabricated into one`() {
        val r = LogRegister.parse("[9] SYSTEM:")
        assertEquals("SYSTEM", r.subsystem)
        assertEquals("", r.message)
    }

    @Test
    fun `the raw line is always kept`() {
        val raw = "[3] NAV_CH: Channel -> [APPS]"
        assertEquals(raw, LogRegister.parse(raw).raw)
    }

    @Test
    fun `a missing stamp yields no clock rather than a fabricated one`() {
        // Rendering "00:00:00" for a line that carried no time would state something the data does
        // not support -- the same class of mistake as a reception meter reading 73%.
        assertNull(LogRegister.clock(null))
        assertEquals("01:00:00", LogRegister.clock(3_600_000L))
        assertEquals("00:00:01", LogRegister.clock(1_000L))
    }

    @Test
    fun `the clock wraps at a day rather than counting hours forever`() {
        val twoDaysAndAnHour = (2 * 24 + 1) * 3_600_000L
        assertEquals("01:00:00", LogRegister.clock(twoDaysAndAnHour))
    }

    @Test
    fun `a long lowercase prefix cannot masquerade as a subsystem`() {
        val r = LogRegister.parse("[1] developing: film processed")
        assertNull(r.subsystem, "lower-case prefixes are prose, not tags")
    }
}
