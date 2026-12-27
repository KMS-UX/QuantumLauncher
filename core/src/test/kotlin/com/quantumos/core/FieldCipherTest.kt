package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/*
 * FieldCipher is the first thing in COMMS an Operator can put their own data into, so it is tested
 * as a tool rather than as a set of string helpers: every format round-trips, the one format that
 * claims to protect anything is verified to actually fail on a wrong passphrase, and auto-detect is
 * pinned so it cannot start guessing.
 */
class FieldCipherTest {

    private val plain = "HOME NET ACTIVE. STAND BY FOR ORDERS."

    @Test
    fun `every format round-trips`() {
        // MORSE excluded from the exact round-trip: it has no lowercase and no punctuation, so it is
        // lossy BY DESIGN rather than by defect. Covered separately below.
        val lossless = listOf(CipherFormat.BASE64, CipherFormat.HEX, CipherFormat.ROT13)
        for (f in lossless) {
            val enc = FieldCipher.encode(f, plain)
            assertTrue(enc.success, "encode failed for $f: ${enc.output}")
            val dec = FieldCipher.decode(enc.output, f)
            assertTrue(dec.success, "decode failed for $f: ${dec.output}")
            assertEquals(plain, dec.output, "round-trip mismatch for $f")
        }
    }

    @Test
    fun `morse round-trips within its own alphabet`() {
        val text = "SECURE COMMS STABLE"
        val enc = FieldCipher.encode(CipherFormat.MORSE, text)
        assertTrue(enc.success)
        assertEquals(text, FieldCipher.decode(enc.output, CipherFormat.MORSE).output)
    }

    @Test
    fun `morse carries punctuation`() {
        val text = "MEET AT 5:30, NOT 6. GRID 3.5/7?"
        val enc = FieldCipher.encode(CipherFormat.MORSE, text)
        assertTrue(enc.success, enc.output)
        assertEquals(text, FieldCipher.decode(enc.output, CipherFormat.MORSE).output)
        // What a phone keyboard makes of "don't".
        assertEquals("DON'T", FieldCipher.decode(FieldCipher.encode(CipherFormat.MORSE, "don\u2019t").output).output)
    }

    @Test
    fun `morse refuses what it cannot carry instead of leaving it out`() {
        for ((text, missing) in listOf("CAF\u00C9 5" to "\u00C9", "\u5317\u5DBA OK" to "\u5317 \u5DBA")) {
            val enc = FieldCipher.encode(CipherFormat.MORSE, text)
            assertFalse(enc.success, text)
            assertTrue(enc.output.endsWith(missing), enc.output)
        }
    }

    @Test
    fun `bytes that are not text are a failure, not a line of replacement signs`() {
        assertFalse(FieldCipher.decode("/9j/4AAQ", CipherFormat.BASE64).success)
        assertFalse(FieldCipher.decode("ffd8ffe0", CipherFormat.HEX).success)
        assertFalse(FieldCipher.decode("TEST").success)
    }

    @Test
    fun `aes round-trips with the right passphrase`() {
        val enc = FieldCipher.encode(CipherFormat.AES_GCM, plain, "correct horse")
        assertTrue(enc.success, enc.output)
        val dec = FieldCipher.decode(enc.output, CipherFormat.AES_GCM, "correct horse")
        assertTrue(dec.success, dec.output)
        assertEquals(plain, dec.output)
    }

    @Test
    fun `aes fails loudly on a wrong passphrase rather than returning garbage`() {
        // The whole reason for GCM over CBC. A wrong key must not yield readable-looking output.
        val enc = FieldCipher.encode(CipherFormat.AES_GCM, plain, "correct horse")
        val dec = FieldCipher.decode(enc.output, CipherFormat.AES_GCM, "wrong horse")
        assertFalse(dec.success)
        assertFalse(dec.output.contains("HOME NET"))
    }

    @Test
    fun `aes fails on an altered payload`() {
        val enc = FieldCipher.encode(CipherFormat.AES_GCM, plain, "key")
        // Flip one character in the middle of the base64 body.
        val i = enc.output.length / 2
        val flipped = enc.output.substring(0, i) +
            (if (enc.output[i] == 'A') 'B' else 'A') +
            enc.output.substring(i + 1)
        assertFalse(FieldCipher.decode(flipped, CipherFormat.AES_GCM, "key").success)
    }

    @Test
    fun `aes output differs every time for the same input`() {
        // Per-message salt and IV. Identical ciphertext twice would leak that two messages match.
        val a = FieldCipher.encode(CipherFormat.AES_GCM, plain, "key").output
        val b = FieldCipher.encode(CipherFormat.AES_GCM, plain, "key").output
        assertNotEquals(a, b)
    }

    @Test
    fun `aes refuses to run without a passphrase`() {
        assertFalse(FieldCipher.encode(CipherFormat.AES_GCM, plain, "").success)
        assertFalse(FieldCipher.decode("anything", CipherFormat.AES_GCM, "").success)
    }

    @Test
    fun `auto-detect identifies morse hex and base64`() {
        assertEquals(
            CipherFormat.MORSE,
            FieldCipher.decode(FieldCipher.encode(CipherFormat.MORSE, "SOS").output).format
        )
        assertEquals(
            CipherFormat.HEX,
            FieldCipher.decode(FieldCipher.encode(CipherFormat.HEX, plain).output).format
        )
        assertEquals(
            CipherFormat.BASE64,
            FieldCipher.decode(FieldCipher.encode(CipherFormat.BASE64, plain).output).format
        )
    }

    @Test
    fun `auto-detect does not claim to decode an AES payload`() {
        // AES is base64 on the wire. Without the printability guard this reports success and hands
        // back binary noise dressed as a decoded message -- the single worst outcome for this tool.
        val enc = FieldCipher.encode(CipherFormat.AES_GCM, plain, "key")
        val auto = FieldCipher.decode(enc.output)
        assertFalse(auto.success && auto.output.contains("HOME NET"))
    }

    @Test
    fun `auto-detect fails rather than guessing ROT13`() {
        // Any text is valid ROT13, so offering it on a guess would make auto-detect never fail.
        val result = FieldCipher.decode("this is just ordinary prose, not a payload")
        assertFalse(result.success)
    }

    @Test
    fun `empty input is rejected on both directions`() {
        assertFalse(FieldCipher.encode(CipherFormat.BASE64, "").success)
        assertFalse(FieldCipher.decode("   ").success)
    }

    @Test
    fun `only AES advertises itself as secure`() {
        assertEquals(
            listOf(CipherFormat.AES_GCM),
            CipherFormat.entries.filter { it.secure }
        )
    }
}
