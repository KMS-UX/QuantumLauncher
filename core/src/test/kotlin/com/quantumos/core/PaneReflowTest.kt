package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PaneReflowTest {

    // Measured on the unit under test. Cover screen ~ 904 x 2316 px @ 2.6 → these dp figures.
    private val coverW = 344f
    private val coverH = 882f

    // Inner display, portrait-ish and nearly square.
    private val innerW = 840f
    private val innerH = 900f

    @Test
    fun `the cover screen is one pane`() {
        assertEquals(PaneMode.SINGLE, paneSplit(coverW, coverH).mode)
    }

    @Test
    fun `an ordinary phone is one pane`() {
        assertEquals(PaneMode.SINGLE, paneSplit(411f, 891f).mode)
    }

    @Test
    fun `a fully open inner display panes on width alone`() {
        // No hinge reported as separating when the Fold is flat, so this is the computed split.
        val s = paneSplit(innerW, innerH)
        assertEquals(PaneMode.SIDE_BY_SIDE, s.mode)
        assertEquals(s.primaryDp, s.secondaryDp)
        assertEquals(innerW, s.primaryDp + s.gutterDp + s.secondaryDp)
    }

    @Test
    fun `the split IS the crease, not a fraction near it`() {
        // An asymmetric crease: if this returned two equal halves the divider would be off the fold.
        val hinge = HingeSpan(startDp = 380f, endDp = 396f, vertical = true)
        val s = paneSplit(innerW, innerH, hinge)
        assertEquals(PaneMode.SIDE_BY_SIDE, s.mode)
        assertEquals(380f, s.primaryDp)
        assertEquals(16f, s.gutterDp)
        assertEquals(444f, s.secondaryDp)
    }

    @Test
    fun `a seamless crease reports a zero gutter and still panes`() {
        val s = paneSplit(innerW, innerH, HingeSpan(420f, 420f, vertical = true))
        assertEquals(PaneMode.SIDE_BY_SIDE, s.mode)
        assertEquals(0f, s.gutterDp)
        assertEquals(420f, s.primaryDp)
        assertEquals(420f, s.secondaryDp)
    }

    @Test
    fun `a crease too near the edge falls back to one pane rather than splitting off-crease`() {
        // This is the whole reason the fallback exists. 300dp is under MIN_PANE_DP, and the tempting
        // wrong answer -- "too small, so split it evenly instead" -- puts the divider in open screen
        // and leaves content across the actual fold, which is what avoidHinge is for.
        val s = paneSplit(innerW, innerH, HingeSpan(300f, 316f, vertical = true))
        assertEquals(PaneMode.SINGLE, s.mode)
        assertFalse(s.isDual)
    }

    @Test
    fun `tabletop stacks on the horizontal crease`() {
        val s = paneSplit(innerW, innerH, HingeSpan(startDp = 440f, endDp = 456f, vertical = false))
        assertEquals(PaneMode.STACKED, s.mode)
        assertEquals(440f, s.primaryDp)
        assertEquals(444f, s.secondaryDp)
    }

    @Test
    fun `a stacked pane may be shorter than a side-by-side pane is wide`() {
        // 280dp is below MIN_PANE_DP and above MIN_STACK_DP. A short pane of full width still holds
        // a conversation; a narrow pane of full height does not. Same number, different question.
        val stacked = paneSplit(innerW, 900f, HingeSpan(280f, 280f, vertical = false))
        assertEquals(PaneMode.STACKED, stacked.mode)

        val side = paneSplit(900f, innerH, HingeSpan(280f, 280f, vertical = true))
        assertEquals(PaneMode.SINGLE, side.mode)
    }

    @Test
    fun `a wide but hingeless surface below the break stays single`() {
        // 700dp would give two 342dp columns, which clears MIN_PANE_DP -- and is still refused,
        // because the break is the decision and it is set with headroom on purpose.
        assertEquals(PaneMode.SINGLE, paneSplit(700f, 400f).mode)
        assertEquals(PaneMode.SIDE_BY_SIDE, paneSplit(WIDE_BREAK_DP, 400f).mode)
    }

    @Test
    fun `landscape on a large screen panes`() {
        val s = paneSplit(1000f, 420f)
        assertEquals(PaneMode.SIDE_BY_SIDE, s.mode)
        assertTrue(s.primaryDp >= MIN_PANE_DP)
    }

    @Test
    fun `panes always account for the whole axis`() {
        val cases = listOf(
            paneSplit(innerW, innerH),
            paneSplit(innerW, innerH, HingeSpan(380f, 396f, vertical = true)),
            paneSplit(innerW, innerH, HingeSpan(440f, 456f, vertical = false)),
        )
        for (s in cases) {
            val axis = if (s.mode == PaneMode.STACKED) innerH else innerW
            assertEquals(axis, s.primaryDp + s.gutterDp + s.secondaryDp, 0.001f)
        }
    }

    @Test
    fun `only a crease-anchored split claims to be on the crease`() {
        // A container that does not start at the window origin corrects for its own offset when
        // this is true, and must NOT when it is false -- half of the screen is the wrong answer for
        // a container that is not the whole screen. Getting the flag backwards is silent and looks
        // like a misaligned divider, so it is asserted rather than assumed.
        assertTrue(paneSplit(innerW, innerH, HingeSpan(380f, 396f, vertical = true)).onCrease)
        assertTrue(paneSplit(innerW, innerH, HingeSpan(440f, 456f, vertical = false)).onCrease)
        assertFalse(paneSplit(innerW, innerH).onCrease)
        assertFalse(paneSplit(coverW, coverH).onCrease)
        // A crease that was refused is not a crease-anchored split either.
        assertFalse(paneSplit(innerW, innerH, HingeSpan(300f, 316f, vertical = true)).onCrease)
    }

    @Test
    fun `a degenerate viewport is single rather than negative`() {
        assertEquals(PaneMode.SINGLE, paneSplit(0f, 0f).mode)
        assertEquals(PaneMode.SINGLE, paneSplit(-100f, 900f).mode)
    }

    @Test
    fun `a hinge reported outside the window cannot produce a negative pane`() {
        // Window coordinates and Configuration's screen dp are not guaranteed to agree to the pixel;
        // a crease reported past the edge must degrade, not produce a pane of negative width.
        val s = paneSplit(innerW, innerH, HingeSpan(880f, 896f, vertical = true))
        assertEquals(PaneMode.SINGLE, s.mode)
    }
}
