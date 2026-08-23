package com.quantumos.audio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.audio.AudioViewModel
import com.quantumos.appshell.QuantumButton

/*
 * LOG -- AUDIO's own local system-event stream (distinct from the launcher's own M2 LOG channel,
 * same relationship the launcher's :core module documents for QUARK's ConversationEntry log vs.
 * systemLogs). Ported from the standalone repo's LogScreen.kt.
 */
@Composable
fun LogScreen(
    viewModel: AudioViewModel,
    themeColor: Color,
    dimColor: Color
) {
    val logsState by viewModel.systemLogs.collectAsState()

    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "AUDIO MODULE EVENT STREAM",
                color = themeColor,
                fontSize = 13.sp,
                fontFamily = Fonts.ChakraPetch,
                fontWeight = FontWeight.Bold
            )
            // Was a Material Button fighting its own defaults -- a tinted containerColor, a manual
            // border to draw over it, an explicit height to defeat the 40dp minimum and a
            // contentPadding override to defeat the content insets. All of that is what the house
            // pressable simply is.
            QuantumButton(
                "PURGE CONSOLE", themeColor, themeColor.copy(alpha = 0.6f), Fonts.ChakraPetch,
                fontSize = 9.sp,
            ) { viewModel.clearLogs() }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .border(width = 1.dp, color = themeColor.copy(alpha = 0.4f), shape = CutCornerShape(4.dp))
                .background(Phosphor.Crt)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            reverseLayout = true
        ) {
            items(logsState) { logLine ->
                Text(
                    text = logLine,
                    color = themeColor,
                    fontSize = 10.sp,
                    fontFamily = Fonts.ChakraPetch,
                    fontWeight = FontWeight.Normal,
                    lineHeight = 13.sp
                )
            }
        }
    }
}
