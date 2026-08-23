package com.quantumos.comms.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.ButtonEmphasis
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumButton
import com.quantumos.comms.satellite.TrackerState
import com.quantumos.core.SatellitePass
import com.quantumos.core.TleSet
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * The satellite panel — real overhead passes, replacing QSAT-ALPHA / BETA / GAMMA.
 *
 * Every state here is a real state of the world and says which one it is. The one that matters most
 * is STALE: past a week, orbital elements have drifted enough that a pass time can be minutes out,
 * and for someone standing outside looking up that is the difference between seeing it and not. So
 * this REFUSES to predict rather than drawing times that are quietly wrong — the Director's call,
 * and the same rule as QUARK's MODEL: NOT IMPORTED and RADIO's NO ROUTE TO TRANSMITTER.
 */
@Composable
fun SatelliteSection(
    state: TrackerState,
    bright: Color,
    dim: Color,
    onAcquire: () -> Unit,
    onPredict: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val font = Fonts.ChakraPetch

    Column(
        modifier
            .fillMaxWidth()
            .border(1.dp, dim.copy(alpha = 0.4f), CutCornerShape(4.dp))
            .padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("ORBITAL TRACK", color = dim, fontFamily = font, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            Text(
                when (state) {
                    is TrackerState.Ready -> "ELEMENTS ${fmtAge(state.ageDays)} OLD"
                    is TrackerState.Stale -> "ELEMENTS ${fmtAge(state.ageDays)} OLD"
                    TrackerState.Fetching -> "ACQUIRING"
                    TrackerState.Idle -> "NO ELEMENTS"
                    is TrackerState.Unavailable -> "UNAVAILABLE"
                },
                color = if (state is TrackerState.Stale) Phosphor.Warn else dim,
                fontFamily = font, fontSize = 9.sp,
            )
        }
        Spacer(Modifier.height(8.dp))

        when (state) {
            TrackerState.Idle -> Note(
                "NO ORBITAL ELEMENTS ON THIS UNIT. ACQUIRE TO BEGIN TRACKING.", dim, font
            )

            TrackerState.Fetching -> Note("ACQUIRING ELEMENTS — PLEASE STANDBY", bright, font)

            is TrackerState.Unavailable -> Note(state.reason, Phosphor.Warn, font)

            is TrackerState.Stale -> {
                /*
                 * The refusal, stated plainly and with its reason. Showing the passes anyway with a
                 * small warning was the alternative and is worse: the number would still be read as
                 * a time to be somewhere.
                 */
                Note(
                    "ELEMENTS ARE ${fmtAge(state.ageDays)} OLD — BEYOND " +
                        "${TleSet.MAX_AGE_DAYS.toInt()} DAYS THE PREDICTION DRIFTS BY MINUTES. " +
                        "NO PASS TIMES WILL BE SHOWN UNTIL THEY ARE REFRESHED.",
                    Phosphor.Warn, font
                )
            }

            is TrackerState.Ready -> {
                if (state.passes.isEmpty()) {
                    Note(
                        "NO PASSES ABOVE 10° IN THE NEXT 24 HOURS FOR THIS POSITION.",
                        dim, font
                    )
                } else {
                    state.passes.take(8).forEach { PassRow(it, bright, dim, font) }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuantumButton(
                "ACQUIRE ELEMENTS", bright, dim, font,
                fontSize = 10.sp,
                enabled = state !is TrackerState.Fetching,
                modifier = Modifier.weight(1f),
            ) { onAcquire() }
            QuantumButton(
                "RECOMPUTE", bright, dim, font,
                emphasis = ButtonEmphasis.SECONDARY,
                fontSize = 10.sp,
                enabled = state !is TrackerState.Fetching,
                modifier = Modifier.weight(1f),
            ) { onPredict() }
        }
    }
}

@Composable
private fun PassRow(
    pass: SatellitePass,
    bright: Color,
    dim: Color,
    font: androidx.compose.ui.text.font.FontFamily,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                pass.name.uppercase(), color = bright, fontFamily = font,
                fontSize = 12.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
            // Peak elevation is the figure that decides whether a pass is worth going outside for,
            // so it sits beside the name rather than buried in the detail line.
            Text(
                "${pass.peakElevationDeg.toInt()}° PEAK",
                color = if (pass.peakElevationDeg >= 40) bright else dim,
                fontFamily = font, fontSize = 10.sp,
            )
        }
        Text(
            "${clock(pass.startEpochMs)} → ${clock(pass.endEpochMs)}  ·  " +
                "${pass.durationSeconds / 60}m ${pass.durationSeconds % 60}s",
            color = dim, fontFamily = font, fontSize = 10.sp,
        )
    }
}

@Composable
private fun Note(text: String, tint: Color, font: androidx.compose.ui.text.font.FontFamily) {
    Text(text, color = tint, fontFamily = font, fontSize = 10.sp)
}

private val CLOCK = SimpleDateFormat("HH:mm:ss", Locale.US)
private fun clock(ms: Long): String = CLOCK.format(Date(ms))

private fun fmtAge(days: Double): String = when {
    days < 1.0 -> "${(days * 24).toInt()}H"
    else -> "${days.toInt()}D"
}
