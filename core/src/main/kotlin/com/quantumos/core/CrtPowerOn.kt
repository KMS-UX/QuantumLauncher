package com.quantumos.core

/*
 * The cold-boot CRT power-on glow.
 *
 * WHAT THIS REPLACES. The boot splash opened with five hard steps — alpha 1.0, 0.7, 0.4, 0.15, 0 at
 * 45ms apiece — which is a full-intensity phosphor wash appearing and disappearing in five visible
 * jumps over 225ms. The Director's note was that it should be gentler and gradual, "like how the
 * QUARK materialising VFX is", and that is the right reference: a tube coming to power is a physical
 * event, and QUARK's scan-in is the one place this OS already models one properly.
 *
 * WHY THIS IS NOT A VIOLATION OF "STEPPED, NOT INTERPOLATED". The house rule governs STATE CHANGES —
 * a gauge moving, a panel opening, a posture settling. `QuarkMaterialise` already carries the
 * exception and states it: "stepped motion is the house rule for state changes; a single scan-in is
 * a move." A CRT raster reaching brightness is the same category. It is not the OS changing state,
 * it is hardware waking up, and hardware does not click into place.
 *
 * THE SHAPE IS DELIBERATELY THE SAME AS THE MATERIALISE'S: asymmetric, fast up and slow down,
 * smoothstepped at both ends. A projector's emitter reaching power is an event; falling back to idle
 * is not. The same sentence applies to a picture tube.
 *
 * NOT SHARED WITH `QuarkMaterialise` YET, and that is deliberate rather than an oversight. The two
 * use identical `ease`/`span` maths and unifying them is obviously right — but the avatar's
 * materialise is hardware-confirmed and FIELD NET is about to go into a proving pass, so this is the
 * wrong week to edit a working VFX path to save nine lines. Flagged for the cleanup it deserves.
 */
object CrtPowerOn {

    /**
     * Peak wash intensity.
     *
     * The old sequence hit **1.0** — a full-strength phosphor flood over the whole display, which is
     * what made it read as a flash rather than a power-on. Just over half is enough to feel the tube
     * strike without whiting out the ceremony behind it.
     */
    const val PEAK_ALPHA = 0.55f

    /**
     * Fraction of the beat spent rising.
     *
     * Short, because the strike is the event and the decay is the aftermath. Matches the materialise,
     * whose emitter reaches full in its first 12%.
     */
    const val RISE = 0.18f

    /**
     * Wash alpha at [progress] through the power-on beat, in `0f..PEAK_ALPHA`.
     *
     * Zero at both ends by construction. The old sequence ended by ASSIGNING zero when the boot
     * lifecycle moved on, so a slow device could cut the wash off mid-brightness; this reaches zero
     * on its own before the step ends, and there is nothing left to cut.
     */
    fun glowAt(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        val shaped = if (p < RISE) {
            ease(p / RISE)
        } else {
            1f - ease((p - RISE) / (1f - RISE))
        }
        return shaped * PEAK_ALPHA
    }

    /** Smoothstep. */
    private fun ease(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
}
