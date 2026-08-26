package com.quantumos.comms.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.ButtonEmphasis
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.LitPanel
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumButton
import com.quantumos.core.FieldTransmission
import com.quantumos.core.QrBurst
import com.quantumos.core.QrFrame

/*
 * QR BURST — a transmission held up to be read.
 *
 * THE ONE PLACE THIS OS DELIBERATELY BREAKS ITS OWN PALETTE, and the reason is worth stating plainly
 * because it will look wrong to anyone who knows the house style.
 *
 * **The code is drawn as dark modules on a light ground, not phosphor on CRT black.** Inverted QR
 * codes — light modules on dark — are legal in the specification and are read reliably by dedicated
 * scanner apps. They are NOT read reliably by the stock iOS camera, which is precisely and only the
 * audience this feature exists for: someone with nothing installed. A phosphor-green burst would be
 * beautiful, on-style, and would fail the single requirement it was built to meet.
 *
 * So the CODE is standard and the SURFACE around it is house: CRT ground, phosphor chrome,
 * registration marks, terse status copy. The light field is a lit panel the unit is projecting,
 * which is a better fiction than a broken feature.
 *
 * ONE-WAY, AND SAID SO. The far end can read a code with the camera they already have; they cannot
 * generate one back without software, which is the whole thing being avoided. That is on screen
 * rather than left for the Operator to discover mid-conversation.
 */
@Composable
fun QrBurstView(
    callsign: String,
    text: String,
    bright: Color,
    dim: Color,
    onDismiss: () -> Unit,
) {
    // Encoding is not free and the payload does not change while the surface is up.
    val frames = remember(callsign, text) {
        runCatching { QrBurst.plan(FieldTransmission(callsign, text)) }.getOrDefault(emptyList())
    }
    var index by remember(frames) { mutableIntStateOf(0) }

    /*
     * A LIT PANEL, not a CRT surface (Fold 6, Checkpoint beta).
     *
     * The Director held a burst up to a stock iPhone camera and it would not scan; the same code
     * photographed and shown on a laptop screen scanned first time. The encoder was never the
     * problem -- the shell's CRT shader was being applied to a surface whose entire job is to be
     * machine-read. `LitPanel()` lifts the tube and drives the backlight to full for exactly as long
     * as this surface is up, and puts both back on dismiss. Full reasoning in LitPanel.kt.
     *
     * This is the same decision as drawing the code dark-on-light, one layer up: where the house
     * style and the requirement conflict on THIS surface, the requirement wins and the loss is
     * written down.
     */
    LitPanel()

    Box(
        Modifier
            .fillMaxSize()
            // Swallows taps so nothing behind stays operable, same as the house dialog.
            .clickable(indication = null, interactionSource = null) { }
            .background(Phosphor.Crt),
        contentAlignment = Alignment.Center,
    ) {
        if (frames.isEmpty()) {
            // Reported rather than shown as an empty frame. An encoder that refused the payload is a
            // real state and the Operator should not be left holding up a blank panel.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "BURST FAILED — PAYLOAD COULD NOT BE ENCODED",
                    color = Phosphor.Warn, fontFamily = Fonts.ChakraPetch, fontSize = 11.sp,
                )
                Spacer(Modifier.height(12.dp))
                QuantumButton("CLOSE", bright, dim, Fonts.ChakraPetch, bracketed = true) { onDismiss() }
            }
            return@Box
        }

        val frame = frames[index.coerceIn(0, frames.lastIndex)]

        Column(
            Modifier.fillMaxSize().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "QR BURST",
                    color = bright, fontFamily = Fonts.ChakraPetch, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "[ CLOSE ]",
                    color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 11.sp,
                    modifier = Modifier.clickable { onDismiss() }.padding(4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "HOLD UP TO THE RECIPIENT'S CAMERA — NO APP REQUIRED",
                color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
            )

            Spacer(Modifier.height(16.dp))

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                QrCodeBlock(frame = frame, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
            }

            Spacer(Modifier.height(12.dp))

            if (frames.size > 1) {
                /*
                 * A multi-code burst is READ IN ORDER by a human pointing a camera, so the controls
                 * are manual rather than a timed carousel. An auto-advancing code is unreadable: the
                 * recipient has no way to say "wait" and no idea whether they missed one.
                 */
                Text(
                    "FRAME ${frame.index} OF ${frame.total} — SCAN EACH IN ORDER",
                    color = bright, fontFamily = Fonts.ChakraPetch, fontSize = 11.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuantumButton(
                        "PREV", bright, dim, Fonts.ChakraPetch,
                        emphasis = ButtonEmphasis.SECONDARY, fontSize = 11.sp,
                        enabled = index > 0,
                    ) { index-- }
                    QuantumButton(
                        "NEXT", bright, dim, Fonts.ChakraPetch,
                        bracketed = true, fontSize = 11.sp,
                        enabled = index < frames.lastIndex,
                    ) { index++ }
                }
                Spacer(Modifier.height(8.dp))
            }

            // The property, stated rather than discovered. There is no reply path here at all.
            Text(
                "ONE WAY — THE RECIPIENT CANNOT TRANSMIT BACK BY CAMERA",
                color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
            )
        }
    }
}

/**
 * The code itself.
 *
 * Drawn as vector squares from the module grid rather than scaled from a bitmap: a QR is a grid of
 * hard-edged squares, and any smoothing across a module boundary is exactly what stops a camera
 * resolving it. Module size is floored to whole pixels for the same reason — a fractional module
 * grid leaves seams that a scanner reads as noise.
 */
@Composable
internal fun QrCodeBlock(frame: QrFrame, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val quiet = 4                                   // modules; the format requires one
            val cells = frame.size + quiet * 2
            val module = kotlin.math.floor(minOf(size.width, size.height) / cells)
            if (module < 1f) return@Canvas                  // nothing legible fits; draw nothing

            val side = module * cells
            val originX = (size.width - side) / 2f
            val originY = (size.height - side) / 2f

            // The lit panel, quiet zone included. Pure white rather than a phosphor tint: contrast
            // ratio is what a scanner measures, and tinting the ground costs exactly the thing the
            // code needs most.
            drawRect(
                color = Color.White,
                topLeft = Offset(originX, originY),
                size = Size(side, side),
            )

            for (y in 0 until frame.size) {
                for (x in 0 until frame.size) {
                    if (!frame.isDark(x, y)) continue
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(
                            originX + (x + quiet) * module,
                            originY + (y + quiet) * module,
                        ),
                        size = Size(module, module),
                    )
                }
            }
        }
    }
}
