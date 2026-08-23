package com.quantumos.comms.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.ButtonEmphasis
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumButton
import com.quantumos.comms.CommsViewModel
import com.quantumos.comms.link.WebTerminalStatus
import com.quantumos.core.QrBurst

/*
 * FIELD TERMINAL — the panel that hands out the link.
 *
 * THE TWO TRANSPORTS COMPOSE HERE, which is the nice part. QR burst was built to push a transmission
 * to someone with only a camera; the same encoder now hands out the terminal's URL. The recipient
 * points the camera they already have at the unit, their phone offers to open the link, and they are
 * in a two-way conversation without installing anything. Neither piece was designed for the other
 * and they fit exactly, because both answer the same question.
 *
 * THE PAIRING CODE IS SHOWN IN THE CLEAR, deliberately. It is in the URL the QR encodes, so the
 * Operator never types it -- but a QR that will not scan is a dead end, and a code that can be read
 * aloud is the way out of that. It is regenerated on every start, so showing it costs nothing beyond
 * the session it belongs to.
 */
@Composable
fun WebTerminalPanel(
    viewModel: CommsViewModel,
    bright: Color,
    dim: Color,
) {
    val web by viewModel.webTerminalState.collectAsState()

    // The server follows this panel's life. A field tool must not leave a port listening on a café
    // network after the Operator has moved on -- the same rule the BLE net is held to, with a wider
    // audience if it were broken.
    DisposableEffect(Unit) { onDispose { viewModel.stopWebTerminal() } }

    Column(
        Modifier
            .fillMaxWidth()
            .background(bright.copy(alpha = 0.06f))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (web.status) {
                    WebTerminalStatus.RUNNING -> "FIELD TERMINAL SERVING"
                    WebTerminalStatus.STOPPED -> "FIELD TERMINAL STOPPED"
                    WebTerminalStatus.NO_NETWORK -> "NO LOCAL NETWORK"
                    WebTerminalStatus.FAILED -> "FIELD TERMINAL FAILED"
                },
                color = when (web.status) {
                    WebTerminalStatus.RUNNING -> bright
                    WebTerminalStatus.STOPPED -> dim
                    else -> Phosphor.Warn
                },
                fontFamily = Fonts.ChakraPetch,
                fontSize = 12.sp,
            )
            Spacer(Modifier.weight(1f))
            if (web.status == WebTerminalStatus.RUNNING) {
                Text(
                    "${web.visitors} READING",
                    color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 10.sp,
                )
            }
        }

        web.detail?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = Phosphor.Warn, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp)
        }

        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (web.status == WebTerminalStatus.RUNNING) {
                QuantumButton(
                    "STOP SERVING", bright, dim, Fonts.ChakraPetch,
                    emphasis = ButtonEmphasis.SECONDARY, fontSize = 11.sp,
                ) { viewModel.stopWebTerminal() }
            } else {
                QuantumButton(
                    "SERVE TERMINAL", bright, dim, Fonts.ChakraPetch,
                    bracketed = true, fontSize = 11.sp,
                ) { viewModel.startWebTerminal() }
            }
        }

        if (web.status == WebTerminalStatus.RUNNING && web.url != null) {
            val url = web.url!!
            Spacer(Modifier.height(10.dp))
            Text(
                "SCAN TO OPEN — NO APP REQUIRED",
                color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
            )
            Spacer(Modifier.height(6.dp))

            // Encoded once per URL rather than on every recomposition: a QR encode is Reed-Solomon
            // over the whole payload and this panel recomposes on every poll.
            val frame = remember(url) { runCatching { QrBurst.encode(url) }.getOrNull() }
            if (frame != null) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    QrCodeBlock(frame = frame, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                }
            } else {
                Text(
                    "QR UNAVAILABLE — USE THE ADDRESS BELOW",
                    color = Phosphor.Warn, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
                )
            }

            Spacer(Modifier.height(8.dp))
            // The address in full, because a QR that will not scan must not be the only way in.
            Text(url, color = bright, fontFamily = Fonts.ChakraPetch, fontSize = 10.sp)
            web.pairingCode?.let {
                Spacer(Modifier.height(2.dp))
                Text(
                    "PAIRING CODE: $it — NEW EVERY TIME THE TERMINAL STARTS",
                    color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
                )
            }

            Spacer(Modifier.height(8.dp))
            /*
             * The honest warning, and it is the important line on this panel.
             *
             * This is plain HTTP on whatever network the unit happens to be on. Anyone else on that
             * network can read the traffic, and a café's Wi-Fi is not a trusted network. The pairing
             * code stops a stranger OPENING the page; it does not encrypt anything, and saying
             * otherwise would be the most consequential lie in the OS.
             */
            Text(
                "NOT ENCRYPTED — ANYONE ON THIS NETWORK MAY READ THIS TRAFFIC. USE CIPHER.",
                color = Phosphor.Warn, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
            )
        }
    }

    Box(Modifier.fillMaxWidth().height(1.dp).background(dim.copy(alpha = 0.3f)))
}
