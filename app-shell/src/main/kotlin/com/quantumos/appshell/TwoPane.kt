package com.quantumos.appshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.quantumos.core.HingeSpan
import com.quantumos.core.PaneMode
import com.quantumos.core.PaneSplit
import com.quantumos.core.paneSplit

/*
 * The Compose side of two-pane reflow. All the arithmetic is in `:core/PaneReflow.kt`; this file is
 * the adapter and the container, and it is deliberately small.
 *
 * WHY IT IS SHARED RATHER THAN PER-MODULE. `HouseControls.kt` was built last round to stop the same
 * button being hand-rolled a seventh time, and the payoff arrived inside the same session: hinge
 * awareness for every modal became a three-line change. Three surfaces want panes (QUARK, FILES,
 * COMMS) and the reasons they want them are identical, so the vocabulary is written down once here
 * before the first of them is built, not extracted after the third.
 *
 * THE DIRECTOR'S CALL, ENCODED: **reflow, not uniform scale.** The extra space is used, and the
 * proportions are allowed to differ from the cover screen. So the panes take real dp off the split
 * and the content inside each simply lays out for the room it has; nothing is scaled to preserve a
 * phone's proportions on a 7.6" display.
 *
 * THE SPLIT OF RESPONSIBILITY, WHICH IS THE PART WORTH READING. There are two different questions
 * here and they want different information:
 *
 *   1. *Should this surface be two panes at all?* That is about the SCREEN and the crease across it,
 *      it must be answered before either branch is composed, and it is `rememberPaneSplit`.
 *   2. *Where exactly does the boundary go?* That is about THIS CONTAINER. QUARK's content starts at
 *      the window origin; FILES's starts inside the App Shell's padded content area. Feeding a
 *      window-coordinate crease straight into a container that starts 16dp in puts the boundary 16dp
 *      beside the fold — which is precisely the failure this whole file exists to prevent, arriving
 *      by the back door. So [TwoPane] measures its own origin and corrects for it.
 */

/**
 * The pane split for the current window, respecting a separating hinge when there is one.
 *
 * Reads `LocalConfiguration` for the viewport, the same source `rememberChromeMetrics` uses, and
 * takes the crease from [rememberFoldState]. The two coordinate spaces are not guaranteed to agree
 * to the pixel — Configuration reports the screen, `WindowInfoTracker` reports the window — which is
 * exactly why `paneSplit` clamps rather than trusting the numbers.
 */
@Composable
fun rememberPaneSplit(fold: FoldState): PaneSplit {
    val cfg = LocalConfiguration.current
    val w = cfg.screenWidthDp.toFloat()
    val h = cfg.screenHeightDp.toFloat()
    return remember(w, h, fold) {
        val hinge = fold.hinge?.takeIf { fold.isSeparating }?.let {
            HingeSpan(
                startDp = it.start.value,
                endDp = it.end.value,
                vertical = fold.posture == FoldPosture.BOOK,
            )
        }
        paneSplit(w, h, hinge)
    }
}

/**
 * Lay [primary] and [secondary] out either side of [split].
 *
 * Nothing is drawn in the gutter. Where the gutter is a crease that is the point; where it is a
 * computed gap, a divider there would be the first drawn frame in an OS whose screen treatment is
 * "content fades to black at the edges", so it stays empty in both cases.
 *
 * Safe to place anywhere in the tree: on a crease the boundary is corrected by this container's own
 * window offset, and on a computed split the panes are even halves of the container rather than of
 * the screen. A caller inside the App Shell needs to do nothing special.
 *
 * Call this only when `split.isDual`. Surfaces branch on that themselves, because a single-pane
 * layout is not a degenerate two-pane one — QUARK single-pane is an overlay, FILES single-pane is
 * list-then-detail navigation. The SINGLE branch here is an even split that hides nothing rather
 * than a crash, and should not be reached.
 */
@Composable
fun TwoPane(
    split: PaneSplit,
    modifier: Modifier = Modifier,
    primary: @Composable () -> Unit,
    secondary: @Composable () -> Unit,
) {
    val density = LocalDensity.current

    // This container's own top-left in window coordinates. Zero for a full-bleed surface, and the
    // App Shell's content inset for a docked module. Measured rather than passed in, so no call site
    // has to know how deep it sits or keep a number in step with the chrome's padding.
    var originDp by remember(split) { mutableFloatStateOf(0f) }

    // On a crease, `primaryDp` is an absolute window coordinate and has to be brought into this
    // container's frame. On a computed split it is already a size, and subtracting anything from it
    // would shrink the first pane by however far in the container starts.
    val primaryLocal = if (split.onCrease) {
        (split.primaryDp - originDp).coerceAtLeast(0f)
    } else {
        split.primaryDp
    }

    val measure = Modifier.onGloballyPositioned { coords ->
        val b = coords.boundsInWindow()
        with(density) {
            originDp = if (split.mode == PaneMode.STACKED) b.top.toDp().value else b.left.toDp().value
        }
    }

    when (split.mode) {
        PaneMode.SIDE_BY_SIDE -> Row(modifier.fillMaxSize().then(measure)) {
            if (split.onCrease) {
                Box(Modifier.width(primaryLocal.dp).fillMaxHeight()) { primary() }
                Spacer(Modifier.width(split.gutterDp.dp).fillMaxHeight())
                // `weight` for the far pane rather than its measured width: it absorbs any dp of
                // disagreement between the window and the screen so the pair exactly fills the row.
                Box(Modifier.weight(1f).fillMaxHeight()) { secondary() }
            } else {
                // Even halves OF THIS CONTAINER. Weights, not the computed dp, for the same reason.
                Box(Modifier.weight(1f).fillMaxHeight()) { primary() }
                Spacer(Modifier.width(split.gutterDp.dp).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight()) { secondary() }
            }
        }

        PaneMode.STACKED -> Column(modifier.fillMaxSize().then(measure)) {
            if (split.onCrease) {
                Box(Modifier.height(primaryLocal.dp).fillMaxWidth()) { primary() }
                Spacer(Modifier.height(split.gutterDp.dp).fillMaxWidth())
                Box(Modifier.weight(1f).fillMaxWidth()) { secondary() }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth()) { primary() }
                Spacer(Modifier.height(split.gutterDp.dp).fillMaxWidth())
                Box(Modifier.weight(1f).fillMaxWidth()) { secondary() }
            }
        }

        PaneMode.SINGLE -> Column(modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) { primary() }
            Box(Modifier.weight(1f).fillMaxWidth()) { secondary() }
        }
    }
}

/*
 * The same split, expressed as modifiers, for surfaces that are an overlay rather than a Row.
 *
 * QUARK is the reason these exist. Her single-pane layout is a full-bleed projection with the
 * conversation drawn OVER her — a Box with layered children, not a list beside a detail — and that
 * layout is what passed on hardware. Rebuilding it as a Row to gain panes would have thrown away
 * the tested arrangement to reuse a container; confining each layer to its pane keeps one layout
 * with two configurations instead of two layouts.
 *
 * UNLIKE [TwoPane], THESE DO NOT SELF-CORRECT. They apply the split as raw padding, so they are
 * correct only on content that starts at the window origin — which is what a full-bleed surface is,
 * and is the only place they are used. Anything living inside the App Shell's content area wants
 * [TwoPane], which measures.
 *
 * Both are a no-op on a SINGLE split, so a call site can apply them unconditionally.
 */

/** Confine this content to the primary (avatar / list) pane. Full-bleed surfaces only. */
fun Modifier.primaryPane(split: PaneSplit): Modifier = when (split.mode) {
    PaneMode.SINGLE -> this
    PaneMode.SIDE_BY_SIDE -> this.padding(end = (split.gutterDp + split.secondaryDp).dp)
    PaneMode.STACKED -> this.padding(bottom = (split.gutterDp + split.secondaryDp).dp)
}

/** Confine this content to the secondary (conversation / detail) pane. Full-bleed surfaces only. */
fun Modifier.secondaryPane(split: PaneSplit): Modifier = when (split.mode) {
    PaneMode.SINGLE -> this
    PaneMode.SIDE_BY_SIDE -> this.padding(start = (split.primaryDp + split.gutterDp).dp)
    PaneMode.STACKED -> this.padding(top = (split.primaryDp + split.gutterDp).dp)
}
