package com.quantumos.comms.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.ButtonEmphasis
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Glyph
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumButton
import com.quantumos.appshell.QuantumIcon
import com.quantumos.appshell.QuantumTextField
import com.quantumos.comms.CommsViewModel
import com.quantumos.comms.link.FieldNetStatus
import com.quantumos.comms.ui.components.LivePulseDot

/*
 * FIELD NET — the strip above the transmission thread on the one channel that carries real traffic.
 *
 * WHY IT LOOKS LIKE A STATUS PANEL AND NOT A CONNECT BUTTON. Everything that can go wrong with a BLE
 * net goes wrong SILENTLY: a permission not granted makes the scan return without scanning, a
 * powered-down radio makes the scanner null, an emulator has no advertiser. From outside, all three
 * are "nothing happened". Phase 32's rule was that an absent source is a state to report, and this
 * is the surface where that rule earns the most — so the strip's whole job is to say which of those
 * it is, and what the Operator can do about it.
 *
 * The one control that changes with the state is deliberate: there is no point offering OPEN NET to
 * an Operator whose radio is off, so that state offers the thing that would actually help instead.
 */
@Composable
fun FieldNetStrip(
    viewModel: CommsViewModel,
    bright: Color,
    dim: Color,
) {
    val context = LocalContext.current
    val net by viewModel.fieldNetState.collectAsState()
    var editingCallsign by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf(viewModel.callsign) }
    // The radio's own account of itself, refreshed only when asked. Null until first requested, so
    // an Operator who never opens it costs nothing.
    var report by remember { mutableStateOf<String?>(null) }

    val clearanceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) viewModel.openFieldNet() else viewModel.surveyFieldNet()
    }

    // Survey on arrival, never auto-open. Opening starts advertising, and a field tool must not
    // begin broadcasting the Operator's presence merely because they opened a screen -- that is an
    // act, and it stays an act.
    LaunchedEffect(Unit) { viewModel.surveyFieldNet() }

    // The net isn't tied to this strip. It stays up while the Operator reads CIPHER or LOG or turns
    // the unit, and CommsActivity closes it when COMMS leaves the screen.

    Column(
        Modifier
            .fillMaxWidth()
            .background(bright.copy(alpha = 0.06f))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            QuantumIcon(Glyph.CommsChannel, tint = statusTint(net.status, bright, dim), size = 12.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                statusLine(net.status),
                color = statusTint(net.status, bright, dim),
                fontFamily = Fonts.ChakraPetch,
                fontSize = 12.sp,
            )
            Spacer(Modifier.weight(1f))
            // The unit's own identity, always visible: on a net of callsigns, not knowing your own
            // is the first thing an Operator would ask.
            Text(
                if (editingCallsign) "[ CANCEL ]" else "[ ${net.callsign} ]",
                color = dim,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 11.sp,
                modifier = Modifier
                    .clickable {
                        draft = viewModel.callsign
                        editingCallsign = !editingCallsign
                    }
                    .padding(4.dp),
            )
        }

        // Why the net is not up, in one terse line. Never blank when something is wrong.
        net.detail?.let {
            Spacer(Modifier.height(4.dp))
            Text(
                it,
                color = when (net.status) {
                    FieldNetStatus.ON_NET, FieldNetStatus.STOWED -> dim
                    else -> Phosphor.Warn
                },
                fontFamily = Fonts.ChakraPetch,
                fontSize = 9.sp,
            )
        }

        if (editingCallsign) {
            Spacer(Modifier.height(8.dp))
            QuantumTextField(
                value = draft,
                onValueChange = { draft = it },
                color = bright, dimColor = dim, font = Fonts.ChakraPetch,
                label = "UNIT CALLSIGN",
                placeholder = "HQ-6",
            )
            Spacer(Modifier.height(6.dp))
            QuantumButton(
                "SET CALLSIGN", bright, dim, Fonts.ChakraPetch, bracketed = true, fontSize = 11.sp,
            ) {
                viewModel.setCallsign(draft)
                editingCallsign = false
            }
            // Says what will happen rather than letting the Operator discover it: a linked unit read
            // the callsign when it linked, and learns the new one from the next message.
            Spacer(Modifier.height(4.dp))
            Text(
                "LINKED UNITS SEE IT WITH YOUR NEXT MESSAGE",
                color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
            )
        }

        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when (net.status) {
                FieldNetStatus.NO_CLEARANCE -> QuantumButton(
                    "GRANT CLEARANCE", bright, dim, Fonts.ChakraPetch, bracketed = true, fontSize = 11.sp,
                ) { clearanceLauncher.launch(viewModel.fieldNetPermissions()) }

                FieldNetStatus.RADIO_OFF -> QuantumButton(
                    "RECHECK RADIO", bright, dim, Fonts.ChakraPetch, fontSize = 11.sp,
                ) { viewModel.surveyFieldNet() }

                // No control at all. There is no radio to switch on, and offering a button that
                // cannot work is worse than offering none.
                FieldNetStatus.NO_RADIO -> Unit

                FieldNetStatus.STOWED -> QuantumButton(
                    "OPEN NET", bright, dim, Fonts.ChakraPetch, bracketed = true, fontSize = 11.sp,
                ) {
                    if (viewModel.fieldNetHasClearance()) viewModel.openFieldNet()
                    else clearanceLauncher.launch(viewModel.fieldNetPermissions())
                }

                FieldNetStatus.ON_NET, FieldNetStatus.LISTEN_ONLY -> QuantumButton(
                    "STOW NET", bright, dim, Fonts.ChakraPetch,
                    emphasis = ButtonEmphasis.SECONDARY, fontSize = 11.sp,
                ) { viewModel.closeFieldNet() }
            }

            if (net.status == FieldNetStatus.ON_NET || net.status == FieldNetStatus.LISTEN_ONLY) {
                Text(
                    "${net.linkedCount} LINKED / ${net.peers.size} SEEN" +
                        if (net.listening > 0) " / ${net.listening} LISTENING" else "",
                    color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 10.sp,
                )
            }
        }

        /*
         * DIAGNOSTICS, added after the first hardware outing returned "I opened the net and nothing
         * happened". Half a dozen different conditions produce that sentence and the panel could not
         * tell them apart -- no advertiser, service not registered, no peer in range, or a peer tool
         * that was never able to scan in the first place.
         *
         * Two controls, and the split between them is the point:
         *   RADIO REPORT  -- what this radio can do and what is currently attached to it.
         *   SELF TEST     -- pushes a real chunked transmission through the real protocol with no
         *                    radio involved. If its line lands in the log, everything except the
         *                    BLE stack and the far end is proven, and the fault is outside us.
         */
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuantumButton(
                "RADIO REPORT", bright, dim, Fonts.ChakraPetch,
                emphasis = ButtonEmphasis.SECONDARY, fontSize = 10.sp,
            ) { report = viewModel.fieldNetReport() }
            QuantumButton(
                "SELF TEST", bright, dim, Fonts.ChakraPetch,
                emphasis = ButtonEmphasis.SECONDARY, fontSize = 10.sp,
            ) { viewModel.fieldNetLoopback() }
        }
        report?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp)
        }

        // The peer roster. Absent peers are dropped rather than greyed, so every row here is a unit
        // the radio can currently see.
        if (net.peers.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            net.peers.forEach { peer ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LivePulseDot(pulseTrigger = if (peer.linked) 1 else 0, color = bright)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        peer.callsign,
                        color = if (peer.linked) bright else dim,
                        fontFamily = Fonts.ChakraPetch,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (peer.linked) "LINKED" else "ACQUIRING",
                        color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    // Discrete bars, not a percentage. RADIO's reception meter went to steps last
                    // round for exactly this reason: RSSI is noisy, and a number states a precision
                    // the measurement does not have.
                    Text(
                        signalBars(peer.rssi),
                        color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 11.sp,
                    )
                }
            }
        } else if (net.listening == 0 &&
            (net.status == FieldNetStatus.ON_NET || net.status == FieldNetStatus.LISTEN_ONLY)
        ) {
            Spacer(Modifier.height(8.dp))
            Text(
                "NO UNITS IN RANGE",
                color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 10.sp,
            )
        }
    }

    Box(Modifier.fillMaxWidth().height(1.dp).background(dim.copy(alpha = 0.3f)))
}

private fun statusLine(s: FieldNetStatus) = when (s) {
    FieldNetStatus.STOWED -> "FIELD NET STOWED"
    FieldNetStatus.NO_RADIO -> "NO RADIO"
    FieldNetStatus.RADIO_OFF -> "RADIO POWERED DOWN"
    FieldNetStatus.NO_CLEARANCE -> "CLEARANCE REQUIRED"
    FieldNetStatus.LISTEN_ONLY -> "FIELD NET LISTENING"
    FieldNetStatus.ON_NET -> "FIELD NET OPEN"
}

private fun statusTint(s: FieldNetStatus, bright: Color, dim: Color) = when (s) {
    FieldNetStatus.ON_NET -> bright
    FieldNetStatus.LISTEN_ONLY -> bright
    FieldNetStatus.STOWED -> dim
    // --warn is for alerts and access-denied only, and a blocked net is exactly access denied.
    FieldNetStatus.NO_RADIO, FieldNetStatus.RADIO_OFF, FieldNetStatus.NO_CLEARANCE -> Phosphor.Warn
}

/**
 * Four discrete steps, from the usable range of BLE RSSI.
 *
 * Deliberately not a percentage: RSSI swings 10dB from a hand moving, and a meter reading "73%"
 * lies with more precision than the measurement has. Same call, and the same reasoning, as RADIO's
 * reception meter last round.
 */
private fun signalBars(rssi: Int): String {
    val steps = when {
        rssi >= -55 -> 4
        rssi >= -70 -> 3
        rssi >= -85 -> 2
        else -> 1
    }
    return "▮".repeat(steps) + "▯".repeat(4 - steps)
}
