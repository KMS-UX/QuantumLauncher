package com.quantumos.comms.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.comms.CommsUiState
import com.quantumos.comms.LogClock
import com.quantumos.comms.LogType
import com.quantumos.comms.satellite.TrackerState

/*
 * Real satellite passes + the system event log.
 *
 * ROUND 8. This panel used to list `QSAT-ALPHA / BETA / GAMMA` with invented statuses and made-up
 * dB figures -- a static seeded snapshot dressed as telemetry. It now shows genuine overhead passes
 * for the ISS and the NOAA/Meteor weather birds, computed from real orbital elements and the
 * Operator's own position, and it says plainly when it cannot compute them.
 */
@Composable
fun LogScreen(
    state: CommsUiState,
    bright: Color,
    dim: Color,
    satState: TrackerState = TrackerState.Idle,
    onAcquireElements: () -> Unit = {},
    onPredict: () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        SatelliteSection(
            state = satState,
            bright = bright,
            dim = dim,
            onAcquire = onAcquireElements,
            onPredict = onPredict,
        )

        Spacer(Modifier.height(12.dp))

        Text("EVENT LOG", color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(state.systemLogs) { entry ->
                val color = when (entry.type) {
                    LogType.ERROR -> Phosphor.Warn // a real alert log line -- the one legitimate --warn use
                    LogType.WARNING -> bright.copy(alpha = 0.8f)
                    LogType.SECURE -> bright
                    LogType.INFO -> dim
                }
                Text(
                    text = "[${LogClock.stamp(entry.timeMs)}] ${entry.message}",
                    color = color,
                    fontFamily = Fonts.ChakraPetch,
                    fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                )
            }
        }
    }
}
