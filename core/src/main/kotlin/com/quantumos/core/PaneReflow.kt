package com.quantumos.core

/*
 * Two-pane reflow — where the split goes, and whether there should be one at all.
 *
 * WHY THIS IS HERE AND NOT IN A COMPOSABLE. Every adaptive decision this project has made so far
 * lived inside the surface that needed it: `ChromeMetrics` reads `LocalConfiguration` and buckets
 * type sizes, `avoidHinge` measures itself and slides. Both are right for what they do and neither
 * is testable without a device. The pane split is different in kind — it is arithmetic over four
 * numbers, it has real edge cases (a crease too close to one edge to pane against), and getting it
 * wrong puts a control in the fold. So it is pure logic, in core, with tests, and the Compose side
 * is a thin adapter (`:app-shell/TwoPane.kt`).
 *
 * THE ONE RULE THAT SHAPES ALL OF IT: **when there is a separating hinge, the split IS the hinge.**
 * Never a fraction that happens to be near it. A 50/50 split of the Fold 6's inner display lands
 * within a few dp of the crease and looks correct in a screenshot, but the gutter is the physical
 * gap, and content either side of a *computed* divider still crosses it. So a vertical hinge gives
 * its own start/end as the pane bounds, and a computed split is used ONLY where there is no hinge to
 * respect.
 *
 * AND THE COROLLARY: if the hinge is too close to one edge for both panes to be usable, the answer
 * is SINGLE, not "split somewhere else". Splitting off-crease would be the one thing this exists to
 * prevent. Single-pane surfaces already have `avoidHinge` for that case.
 */

/** Where a separating fold crosses the window, in dp from the top-left. */
data class HingeSpan(
    val startDp: Float,
    val endDp: Float,
    /** True for a vertical crease (panes side by side), false for a horizontal one (stacked). */
    val vertical: Boolean,
)

enum class PaneMode {
    /** One surface. The existing single-pane layout is used unchanged. */
    SINGLE,

    /** Two panes across the width — the book grip, and any genuinely wide display. */
    SIDE_BY_SIDE,

    /** Two panes down the height — the unit stood up on a surface, tabletop posture. */
    STACKED,
}

/**
 * The measured split. [primaryDp] and [secondaryDp] are along the split axis: width for
 * [PaneMode.SIDE_BY_SIDE], height for [PaneMode.STACKED]. [gutterDp] is the physical crease where
 * there is one, and a drawn breathing gap where there is not — either way nothing is laid out in it.
 */
data class PaneSplit(
    val mode: PaneMode,
    val primaryDp: Float,
    val gutterDp: Float,
    val secondaryDp: Float,
    /**
     * True when the boundary is a physical crease, false when it is a computed half.
     *
     * This is the difference between "put the divider at 380dp" and "put the divider in the middle",
     * and it decides how a container places it. A crease is at a fixed place in the WINDOW, so a
     * container that does not start at the window origin -- anything inside the App Shell's padded
     * content area -- has to subtract its own offset or the boundary lands beside the fold instead
     * of on it. A computed half is a fraction of the CONTAINER and wants no such correction; half of
     * the screen is the wrong answer for a container that is not the whole screen.
     */
    val onCrease: Boolean,
) {
    val isDual: Boolean get() = mode != PaneMode.SINGLE
}

/**
 * Smallest pane that can still hold a conversation, a rail and a text entry without wrapping into
 * nonsense. Below this a "two-pane" layout is two unusable columns, which is worse than one good one.
 */
const val MIN_PANE_DP = 320f

/** The same question for a stacked pane, which needs height rather than width. */
const val MIN_STACK_DP = 260f

/**
 * Width at which a hingeless display is wide enough to pane. Set so both halves clear [MIN_PANE_DP]
 * with the gutter taken out — deliberately NOT the chrome's 600dp break, because that break answers
 * "is this bigger than a phone" and this one answers "will two columns fit". A 600dp tablet in
 * portrait is comfortably not a phone and still only has 292dp per column.
 */
const val WIDE_BREAK_DP = 720f

/** Gutter used when there is no crease to be the gutter. Matches the chrome's compact h-padding. */
const val COMPUTED_GUTTER_DP = 16f

/**
 * Decide the pane layout for a surface of [widthDp] x [heightDp], with [hinge] if the platform
 * reports a separating one.
 *
 * Returns [PaneMode.SINGLE] for every phone, every folded cover screen, and any fold whose crease
 * sits too near an edge to pane against — i.e. the ordinary case is untouched, which is the same
 * discipline the hinge work was held to.
 */
fun paneSplit(widthDp: Float, heightDp: Float, hinge: HingeSpan? = null): PaneSplit {
    val single = PaneSplit(PaneMode.SINGLE, widthDp, 0f, 0f, onCrease = false)
    if (widthDp <= 0f || heightDp <= 0f) return single

    if (hinge != null) {
        val axis = if (hinge.vertical) widthDp else heightDp
        val floor = if (hinge.vertical) MIN_PANE_DP else MIN_STACK_DP

        val primary = hinge.startDp.coerceIn(0f, axis)
        val gutter = (hinge.endDp - hinge.startDp).coerceAtLeast(0f)
        val secondary = axis - primary - gutter

        // Both panes have to be worth having. If they are not, fall to SINGLE rather than splitting
        // somewhere the crease is not — see the corollary at the top of this file.
        return if (primary >= floor && secondary >= floor) {
            PaneSplit(
                mode = if (hinge.vertical) PaneMode.SIDE_BY_SIDE else PaneMode.STACKED,
                primaryDp = primary,
                gutterDp = gutter,
                secondaryDp = secondary,
                onCrease = true,
            )
        } else {
            single
        }
    }

    // No crease. Only width earns a split: stacking a tall phone would be a redesign of the
    // single-pane layout, not a reflow of it, and that layout has passed on hardware as it is.
    if (widthDp < WIDE_BREAK_DP) return single

    val half = (widthDp - COMPUTED_GUTTER_DP) / 2f
    if (half < MIN_PANE_DP) return single
    return PaneSplit(PaneMode.SIDE_BY_SIDE, half, COMPUTED_GUTTER_DP, half, onCrease = false)
}
