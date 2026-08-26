package com.quantumos.appshell

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/*
 * THE LIT PANEL — the one surface in this OS that has to be read by a MACHINE rather than by the
 * Operator, and therefore the one surface the CRT treatment must not touch.
 *
 * Found on the Fold 6 at Checkpoint beta. QR BURST held up to a stock iPhone camera would not scan.
 * The same code, photographed and displayed on a laptop screen, scanned first time from the Fold's
 * own camera -- so the module grid, the encoder, the quiet zone and the payload were all correct.
 * What differed was the GLASS: everything drawn inside `QuantumOSLayoutShell` goes through
 * `crtShader()`, and the burst was no exception.
 *
 * What that shader does to a QR code, term by term:
 *
 *   * **Scanlines.** `0.88 + 0.12 * sin(y * 2.094)` is a 3-PIXEL-PERIOD brightness ripple. A burst
 *     module is a handful of pixels across, so every module is crossed by dark bands and no two
 *     modules have the same measured luminance. A decoder's binarizer is doing exactly one job --
 *     deciding light from dark -- and this is noise laid directly on top of that decision.
 *   * **The CRT falloff.** `clamp(1.0 - dot(c,c) * 1.15, 0.28, 1.0)` takes the white ground down to
 *     roughly 57% at the corners of a full-width code. Three of a QR's four finder patterns live in
 *     those corners, and finder patterns are what a camera locks onto FIRST. Dim them and there is
 *     nothing to lock onto.
 *
 * Neither is a bug in the shader. The shader is doing precisely what the house style asks. The bug
 * was applying it to a surface whose whole purpose is to be machine-read -- the same reasoning
 * `QrBurstView` already recorded for drawing the code dark-on-light rather than phosphor-on-black,
 * arriving one layer up and unnoticed because it lives in a different file.
 *
 * So the burst declares itself a LIT PANEL: for as long as it is on screen the CRT treatment is
 * suspended and the display is driven to full brightness. The fiction holds -- the unit is
 * projecting a lit panel, and a lit panel is not behind the tube.
 *
 * Deliberately a process-wide runtime rather than a CompositionLocal: the shader is applied ABOVE
 * the burst in the tree (`QuantumOSLayoutShell` wraps the module's whole content), and a local only
 * travels downward. This is the same seam and the same reason as `PhosphorHueRuntime`.
 */
object CrtSuppression {

    // A DEPTH COUNT, not a boolean. Two lit surfaces could overlap -- a burst raised over a terminal
    // panel -- and a boolean would let the first one to close switch the tube back on underneath the
    // second.
    private var depth by mutableIntStateOf(0)

    /** Read from `crtShader()`; Compose snapshot state so a change recomposes the shell in place. */
    val suppressed: Boolean get() = depth > 0

    fun engage() { depth += 1 }

    fun release() { depth = (depth - 1).coerceAtLeast(0) }
}

/**
 * Declare the current surface a lit panel: CRT treatment off, display at full brightness, for
 * exactly as long as this composable is in the tree.
 *
 * Brightness is a WINDOW attribute and is restored on dispose, so it never leaks into the rest of
 * the OS -- a field tool that quietly pinned the backlight at maximum would be a battery defect
 * wearing a feature's clothes.
 */
@Composable
fun LitPanel() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        CrtSuppression.engage()
        val activity = context.findActivity()
        val window = activity?.window
        val previous = window?.attributes?.screenBrightness
        window?.let { w ->
            w.attributes = w.attributes.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
            }
        }
        onDispose {
            CrtSuppression.release()
            if (window != null && previous != null) {
                window.attributes = window.attributes.apply { screenBrightness = previous }
            }
        }
    }
}
