package com.quantumos.appshell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.map

/*
 * Hinge awareness.
 *
 * WHY THIS EXISTS. Every adaptive pass this project has done so far answered "how big is the
 * viewport" and none of them answered "is there a crease down the middle of it". Phase 26 (C2) fixed
 * the avatar's framing OVERFLOW on the inner display and was scoped to exactly that; round 4's
 * `ChromeMetrics` scales type and padding off measured width. Both are correct and neither helps
 * with the actual fold: on the Fold 6's inner display QUARK is centred, which puts her face across
 * the hinge.
 *
 * That could not be solved by measuring, which is why it waited. A hinge is not a size 窶・it is a
 * position, and only the platform knows where it is. `androidx.window` is therefore the first new
 * dependency this project has taken in several rounds, added deliberately AFTER the adaptive chrome
 * passed on hardware rather than alongside it, so that if something regresses there is exactly one
 * candidate.
 *
 * DESIGN NOTES
 *
 * - **Postures, not raw features.** Call sites should not be reading `FoldingFeature.State` and
 *   `Orientation` and deciding what they mean; that is how nine modules ended up with nine opinions
 *   about the phosphor hue. The interpretation happens once, here.
 *
 * - **`isSeparating` is the question that matters**, not "is it folded". A fold that is FLAT but
 *   still reports a hinge (Fold 6 fully open) does NOT separate the display into panes and content
 *   should ignore it. A HALF_OPENED fold does. `FoldingFeature.isSeparating` is the platform's own
 *   answer and is used rather than re-derived.
 *
 * - **Degrades to FLAT, always.** On a phone, a tablet, an emulator with no hinge, or if the tracker
 *   throws, every call site sees `FoldPosture.FLAT` and a null hinge and behaves exactly as it does
 *   today. This is the same discipline as the AGSL shader's non-shader fallback: the new capability
 *   must never be load-bearing for the ordinary case.
 *
 * - **Lifecycle-scoped.** `WindowInfoTracker` emits while the Activity is at least STARTED; the flow
 *   is collected under `repeatOnLifecycle` so a backgrounded module is not kept awake by it. Zero
 *   idle cost when nothing is folding 窶・the flow simply does not emit.
 */

enum class FoldPosture {
    /** No hinge, or a hinge that is not separating the display. Treat the surface as one pane. */
    FLAT,

    /** Vertical hinge, half-open 窶・the "book" grip. Panes are side by side. */
    BOOK,

    /** Horizontal hinge, half-open 窶・the unit stood up on a surface. Panes are stacked. */
    TABLETOP,
}

/**
 * Where the hinge is, in dp, measured from the top-left of the window.
 *
 * Only meaningful when [posture] is not FLAT. For BOOK, [start] / [end] are x coordinates; for
 * TABLETOP they are y. A zero-width hinge (a seamless crease rather than a physical gap) is normal
 * and reports [start] == [end].
 */
data class HingeBounds(val start: Dp, val end: Dp)

data class FoldState(
    val posture: FoldPosture = FoldPosture.FLAT,
    val hinge: HingeBounds? = null,
) {
    val isSeparating: Boolean get() = posture != FoldPosture.FLAT && hinge != null
}

/**
 * Observe the current fold posture. Returns [FoldPosture.FLAT] on anything without a separating
 * hinge, which is every device this OS has run on except the Fold 6 half-open.
 */
@Composable
fun rememberFoldState(): State<FoldState> {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = remember(context) { context.findActivity() }

    if (activity == null) {
        // No Activity in scope (a preview, or a non-Activity context). Nothing to track.
        return remember { mutableStateOf(FoldState()) }
    }

    return produceState(initialValue = FoldState(), activity, lifecycleOwner, density) {
        runCatching {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(activity)
                    .windowLayoutInfo(activity)
                    .map { info ->
                        val fold = info.displayFeatures
                            .filterIsInstance<FoldingFeature>()
                            // Only a SEPARATING feature splits the surface into panes. A fully-open
                            // Fold 6 still reports its hinge; laying content out around it there
                            // would carve up a display the Operator is seeing as one screen.
                            .firstOrNull { it.isSeparating }
                            ?: return@map FoldState()

                        val vertical = fold.orientation == FoldingFeature.Orientation.VERTICAL
                        val b = fold.bounds
                        with(density) {
                            FoldState(
                                posture = if (vertical) FoldPosture.BOOK else FoldPosture.TABLETOP,
                                hinge = if (vertical) {
                                    HingeBounds(b.left.toDp(), b.right.toDp())
                                } else {
                                    HingeBounds(b.top.toDp(), b.bottom.toDp())
                                },
                            )
                        }
                    }
                    .collect { value = it }
            }
        }
        // Any failure leaves `value` at the FLAT default: hinge awareness is an enhancement and must
        // never be the reason a surface fails to lay out.
    }
}

/*
 * Keep this composable's content out of the hinge.
 *
 * Applied to something that would otherwise sit centred in the window, it slides the content into
 * the LARGER of the two panes rather than shrinking it. That is the right call for QUARK
 * specifically: she is a fixed-aspect projection plate, so narrowing her pane would scale her down,
 * whereas moving her keeps her at full size and merely off-centre 窶・and the housing she sits in is
 * already asymmetric by design.
 *
 * A no-op when the fold is not separating, which is the ordinary case on every device.
 */
@Composable
fun Modifier.avoidHinge(fold: FoldState): Modifier {
    if (!fold.isSeparating) return this
    val hinge = fold.hinge ?: return this

    var offsetDp by remember(fold) { mutableStateOf(0.dp) }
    val density = LocalDensity.current

    return this
        .onGloballyPositioned { coords ->
            val bounds = coords.boundsInWindow()
            with(density) {
                val windowStart: Dp
                val windowEnd: Dp
                val centre: Dp
                if (fold.posture == FoldPosture.BOOK) {
                    windowStart = bounds.left.toDp() - offsetDp
                    windowEnd = bounds.right.toDp() - offsetDp
                    centre = (windowStart + windowEnd) / 2f
                } else {
                    windowStart = bounds.top.toDp() - offsetDp
                    windowEnd = bounds.bottom.toDp() - offsetDp
                    centre = (windowStart + windowEnd) / 2f
                }

                // Only act if the content actually straddles the crease.
                val straddles = windowStart < hinge.end && windowEnd > hinge.start
                offsetDp = if (!straddles) {
                    0.dp
                } else {
                    // Push into whichever pane has more room for the centre of the content.
                    val roomBefore = hinge.start - windowStart
                    val roomAfter = windowEnd - hinge.end
                    if (roomAfter >= roomBefore) hinge.end - windowStart else hinge.start - windowEnd
                }
            }
        }
        .then(
            if (fold.posture == FoldPosture.BOOK) {
                Modifier.absoluteOffsetDp(x = offsetDp)
            } else {
                Modifier.absoluteOffsetDp(y = offsetDp)
            }
        )
}

// Small wrapper so the two branches above read symmetrically.
private fun Modifier.absoluteOffsetDp(x: Dp = 0.dp, y: Dp = 0.dp): Modifier =
    this.then(Modifier.absoluteOffset(x = x, y = y))

/*
 * Shared with LitPanel.kt, which needs the hosting Activity to drive the backlight for a burst.
 * Internal rather than private: one walk of the ContextWrapper chain for the module, not two.
 */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
