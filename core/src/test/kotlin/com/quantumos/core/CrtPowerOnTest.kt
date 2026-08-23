package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CrtPowerOnTest {

    private fun glow(p: Float) = CrtPowerOn.glowAt(p)

    @Test
    fun `the beat starts and ends dark`() {
        // Both ends matter. The old sequence ended by ASSIGNING zero when the boot lifecycle moved
        // on, so a slow step could cut the wash off mid-brightness -- a hard edge exactly where the
        // Director asked for gentleness. Reaching zero by construction is what removes that cut.
        assertEquals(0f, glow(0f), 0.0001f)
        assertEquals(0f, glow(1f), 0.0001f)
    }

    @Test
    fun `it peaks at the strike and never exceeds the cap`() {
        assertEquals(CrtPowerOn.PEAK_ALPHA, glow(CrtPowerOn.RISE), 0.0001f)
        // A full-strength wash over the whole display is what made the old one read as a flash.
        for (i in 0..100) {
            val g = glow(i / 100f)
            assertTrue(g <= CrtPowerOn.PEAK_ALPHA + 0.0001f, "glow $g at ${i / 100f} exceeds the cap")
            assertTrue(g >= 0f, "glow $g at ${i / 100f} is negative")
        }
    }

    @Test
    fun `it rises monotonically and then falls monotonically`() {
        // The asymmetry IS the effect: fast up, slow down. A curve that wobbled would read as a
        // flicker, which this OS uses to mean something else entirely.
        var previous = -1f
        var p = 0f
        while (p <= CrtPowerOn.RISE) {
            val g = glow(p)
            assertTrue(g >= previous, "not rising at $p")
            previous = g
            p += 0.01f
        }
        previous = Float.MAX_VALUE
        p = CrtPowerOn.RISE
        while (p <= 1f) {
            val g = glow(p)
            assertTrue(g <= previous + 0.0001f, "not falling at $p")
            previous = g
            p += 0.01f
        }
    }

    @Test
    fun `the decay is longer than the strike`() {
        // "A projector's emitter reaching power is an event; falling back to idle is not." The same
        // sentence governs a picture tube, and it is the whole reason the curve is not symmetric.
        assertTrue(CrtPowerOn.RISE < 0.5f, "the rise must be the short half")

        // Half-brightness on the way down should sit well past the midpoint of the whole beat.
        var halfDown = 1f
        var p = CrtPowerOn.RISE
        while (p <= 1f) {
            if (glow(p) <= CrtPowerOn.PEAK_ALPHA / 2f) { halfDown = p; break }
            p += 0.005f
        }
        assertTrue(halfDown > 0.5f, "the wash falls to half by $halfDown, too early to read as decay")
    }

    @Test
    fun `it is gentler than the sequence it replaced`() {
        // The old boot ran alpha 1.0, 0.7, 0.4, 0.15, 0 in five 45ms jumps. Two things were wrong
        // with it and both are asserted: it hit full intensity, and it moved in visible steps.
        assertTrue(CrtPowerOn.PEAK_ALPHA < 1f, "the old sequence hit full phosphor")

        // No two adjacent samples across a 600ms beat sampled at 60fps may jump as far as the old
        // sequence's smallest step (0.15). Smoothness is the requirement, so it is measured.
        val frames = 36                       // 600ms at 60fps
        var worst = 0f
        for (i in 1..frames) {
            val jump = kotlin.math.abs(glow(i / frames.toFloat()) - glow((i - 1) / frames.toFloat()))
            if (jump > worst) worst = jump
        }
        assertTrue(worst < 0.15f, "largest per-frame jump is $worst; the old sequence's was 0.15")
    }

    @Test
    fun `progress outside the beat is clamped rather than extrapolated`() {
        assertEquals(0f, glow(-1f), 0.0001f)
        assertEquals(0f, glow(2f), 0.0001f)
    }
}
