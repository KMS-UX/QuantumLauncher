package com.quantumos.radio.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Glyph
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumIcon
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.rotate
import kotlinx.coroutines.delay

/*
 * RADIO's own local "vitals" quick-actions console -- the same shape as the standalone app's
 * VitalityDropdownConsole/AtomMark (ported per the explicit port list), reduced per the Core Apps
 * Fix-Pass: the "BEACON FLAG" button was a decorative no-op (`onClick = { /* Simulated Beacon Alert */ }`)
 * with no real launcher-level Beacon hook reachable from a docked library module -- removed rather
 * than faked, per fix-pass rule "make dead-looking taps real or remove them." Stealth toggle and
 * phosphor cycle are both real, wired to RadioViewModel / the local hue state in RadioActivity.
 *
 * All ad hoc hex literals from the standalone app (amber `#FFB000` for the "STEALTH RECON" readiness
 * word, amber for the lock icon) are gone -- every color here derives from the caller's active
 * `color`/`colorDim`, never a second hardcoded hue (house style: "never hardcode hues per-screen").
 */

@Composable
fun AtomMark(
    color: Color,
    isExpanded: Boolean,
    modifier: Modifier = Modifier
) {
    // Fold 6 round 4 (Director): "the atom icon on the vitality panel button does not align with
    // that on the launcher main screen -- swap."
    //
    // It did not align because it was not the same mark. This was a bespoke Canvas atom ported
    // wholesale from the standalone radio app -- a filled nucleus plus two 45/-45 ovals -- while
    // HOME's Vitality pull draws the shared house `Glyph.Atom`. Two hand-drawn atoms for one brand
    // mark. The local drawing is deleted; this now calls the same single-source glyph HOME does,
    // so it retints from the active hue through exactly one code path.
    //
    // The motion is matched too: the launcher's mark is a STEPPED spin (four discrete quarter-turn
    // clicks on open, then static), which is the house language. This used a bouncy-damped
    // animateFloatAsState -- interpolated motion, the thing the style rules out.
    var spin by remember { mutableStateOf(0f) }
    LaunchedEffect(isExpanded) {
        if (isExpanded) {
            for (a in listOf(90f, 180f, 270f, 360f)) { spin = a; delay(45) }
            spin = 0f
        }
    }
    QuantumIcon(
        Glyph.Atom,
        tint = color,
        modifier = modifier.rotate(spin),
        size = 22.dp,
    )
}

@Composable
fun VitalityDropdownConsole(
    reception: Int,
    color: Color,
    colorDim: Color,
    stealthMode: Boolean,
    onClose: () -> Unit,
    onStealthToggle: () -> Unit,
    onCycleTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .background(Phosphor.Crt.copy(alpha = 0.95f))
            .border(BorderStroke(1.5.dp, color), CutCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
            .padding(16.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "VITALITY MONITOR [OPERATOR LINK]",
                    color = color,
                    fontFamily = Fonts.ChakraPetch,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                // Plain clickable icon: IconButton wraps its content in Material's 48dp target
                // box with a ripple, which is a different control language from the rest of the OS.
                QuantumIcon(
                    Glyph.Close, tint = color, size = 16.dp,
                    modifier = Modifier.clickable { onClose() }.padding(4.dp),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(color.copy(alpha = 0.3f))
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Readiness headline -- both states colored from the active hue, no second hardcoded hue.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "UNIT READINESS:",
                    color = colorDim,
                    fontFamily = Fonts.ChakraPetch,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (stealthMode) "STEALTH RECON" else "NOMINAL SECURE",
                    color = color,
                    fontFamily = Fonts.ChakraPetch,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Bar gauges. RECEIVER CAPTURE is real (driven by the tuner). POWER RESERVES / CORE
            // TEMPERATURE are illustrative placeholders (RADIO has no wired path to the launcher's
            // real Vitality telemetry from a docked library module) -- unchanged from the standalone
            // app's own behavior, not something this pass introduced or was asked to fix.
            VitalityGaugeRow(label = "RECEIVER CAPTURE", value = reception, color = color)
            Spacer(modifier = Modifier.height(8.dp))
            VitalityGaugeRow(label = "POWER RESERVES", value = 92, color = color)
            Spacer(modifier = Modifier.height(8.dp))
            VitalityGaugeRow(label = "CORE TEMPERATURE (37°C)", value = 68, color = color)

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .border(BorderStroke(1.dp, color), CutCornerShape(4.dp))
                        .background(
                            if (stealthMode) color.copy(alpha = 0.25f) else Color.Transparent,
                            CutCornerShape(4.dp),
                        )
                        .clickable { onStealthToggle() }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QuantumIcon(Glyph.Stealth, tint = color, size = 16.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (stealthMode) "ACTIVE STEALTH" else "STEALTH MODE",
                            color = color,
                            fontSize = 10.sp,
                            fontFamily = Fonts.ChakraPetch
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .border(BorderStroke(1.dp, color), CutCornerShape(4.dp))
                        .clickable { onCycleTheme() }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QuantumIcon(Glyph.Phosphor, tint = color, size = 16.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("CYCLE PHOSPHOR", color = color, fontSize = 10.sp, fontFamily = Fonts.ChakraPetch)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(BorderStroke(1.dp, color), CutCornerShape(4.dp))
                    .background(color.copy(alpha = 0.15f), CutCornerShape(4.dp))
                    .clickable { onClose() }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "STOW CONSOLE",
                    color = color,
                    fontSize = 11.sp,
                    fontFamily = Fonts.ChakraPetch,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
fun VitalityGaugeRow(
    label: String,
    value: Int,
    color: Color
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, color = color.copy(alpha = 0.5f), fontFamily = Fonts.ChakraPetch, fontSize = 9.sp)
            Text(text = "$value%", color = color, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp)
        }
        Spacer(modifier = Modifier.height(2.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .background(Color.Black.copy(alpha = 0.5f))
                .border(1.dp, color.copy(alpha = 0.2f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(value / 100f)
                    .background(color)
            )
        }
    }
}
