package com.quantumos.audio.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.EaseInOutQuad
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Glyph
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.PleaseStandbyCard
import com.quantumos.appshell.QuantumIcon
import com.quantumos.appshell.QuantumDialog
import com.quantumos.audio.AudioTrackInfo
import com.quantumos.audio.AudioViewModel
import com.quantumos.appshell.GlyphLabel
import com.quantumos.appshell.QuantumButton
import com.quantumos.appshell.ButtonEmphasis

/*
 * RECORDER -- AUDIO's default/primary screen (matches the source app's already-correct
 * ActiveChannel.RECORDER default). Ported from the standalone repo's RecorderScreen.kt with the
 * Core Apps Fix-Pass's #1 required fix applied: the fake idle-drift oscilloscope loop
 * (`while (!isRecording) { ...sine wave... delay(80) }`) is deleted outright. The waveform is now
 * recording-data-driven ONLY -- see the single LaunchedEffect below.
 */
@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun RecorderScreen(
    viewModel: AudioViewModel,
    themeColor: Color,
    dimColor: Color
) {
    val isRecordingState by viewModel.engine.isRecording.collectAsState()
    val isPreparingState by viewModel.engine.isPreparingRecorder.collectAsState()
    val recordingTimeState by viewModel.engine.recordingTime.collectAsState()
    val trackListState by viewModel.engine.trackList.collectAsState()

    val microphoneTaken by viewModel.engine.isMicrophoneTaken.collectAsState()
    val noticeState by viewModel.engine.recorderNotice.collectAsState()
    val isExportingState by viewModel.engine.isExporting.collectAsState()

    var toDelete by remember { mutableStateOf<AudioTrackInfo?>(null) }
    BackHandler(enabled = toDelete != null) { toDelete = null }

    // The recording's notification is the only STOP outside this screen. It records without it too.
    val notificationPermission = rememberPermissionState(Manifest.permission.POST_NOTIFICATIONS)
    fun record() {
        viewModel.startRecording()
        if (!notificationPermission.status.isGranted) notificationPermission.launchPermissionRequest()
    }
    val recordPermission = rememberPermissionState(Manifest.permission.RECORD_AUDIO) { granted ->
        if (granted) record() else viewModel.recordDenied()
    }

    // Oscilloscope trace memory -- the ONLY writer of this list is the effect below, and it is
    // gated strictly on isRecordingState. No idle branch exists: when recording stops, the effect's
    // key flips, the collecting coroutine is cancelled, and the trace freezes exactly where it is.
    val oscilloscopePoints = remember { mutableStateListOf<Float>() }

    LaunchedEffect(isRecordingState) {
        if (isRecordingState) {
            oscilloscopePoints.clear()
            viewModel.engine.liveAmplitude.collect { amp ->
                oscilloscopePoints.add(amp)
                if (oscilloscopePoints.size > 80) oscilloscopePoints.removeAt(0)
            }
        }
        // else: do nothing. No resting sine-wave, no idle timer -- zero idle redraw.
    }

    // REC indicator pulse -- only ticks while actually recording (gated the same way point 5's
    // vinyl-spin fix requires for the Player screen's turntable: no animation object exists when
    // there is nothing to animate).
    val pulseAlpha: Float
    if (isRecordingState) {
        val pulseTransition = rememberInfiniteTransition(label = "rec_pulse")
        val alpha by pulseTransition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(600, easing = EaseInOutQuad),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse"
        )
        pulseAlpha = alpha
    } else {
        pulseAlpha = 1f
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            // --- OSCILLOSCOPE CRT REC SCREEN ---
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .border(width = 1.dp, color = themeColor, shape = CutCornerShape(4.dp))
                    .background(Phosphor.Crt)
                    .padding(6.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val width = size.width
                    val height = size.height
                    val midY = height / 2f

                    val gridAlpha = 0.12f
                    drawLine(
                        color = themeColor.copy(alpha = gridAlpha),
                        start = Offset(0f, midY),
                        end = Offset(width, midY),
                        strokeWidth = 1.dp.toPx()
                    )
                    val gridCols = 8
                    val colWidth = width / gridCols
                    for (i in 1 until gridCols) {
                        drawLine(
                            color = themeColor.copy(alpha = gridAlpha),
                            start = Offset(i * colWidth, 0f),
                            end = Offset(i * colWidth, height),
                            strokeWidth = 1.dp.toPx()
                        )
                    }

                    if (oscilloscopePoints.isNotEmpty()) {
                        val dx = width / 80f
                        val path = Path()
                        val mirrorPath = Path()
                        oscilloscopePoints.forEachIndexed { i, amp ->
                            val x = i * dx
                            val y = midY - (amp * (height * 0.45f))
                            val yMirror = midY + (amp * (height * 0.45f))
                            if (i == 0) {
                                path.moveTo(x, y)
                                mirrorPath.moveTo(x, yMirror)
                            } else {
                                path.lineTo(x, y)
                                mirrorPath.lineTo(x, yMirror)
                            }
                        }
                        drawPath(path = path, color = themeColor, style = Stroke(width = 2.dp.toPx()))
                        drawPath(
                            path = mirrorPath,
                            color = themeColor.copy(alpha = 0.4f),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    GlyphLabel(
                        glyph = if (isRecordingState) Glyph.Record else Glyph.Stop,
                        text = when {
                            isRecordingState && microphoneTaken -> "MIC TAKEN, RECORDING SILENCE"
                            isRecordingState -> "REC ACTIVE"
                            else -> "STANDBY"
                        },
                        tint = if (isRecordingState) Phosphor.Warn.copy(alpha = pulseAlpha) else themeColor,
                        font = Fonts.ChakraPetch,
                        fontSize = 10.sp,
                        iconSize = 10.dp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "BUFFER: $recordingTimeState",
                        color = themeColor,
                        fontSize = 10.sp,
                        fontFamily = Fonts.ChakraPetch,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isRecordingState) {
                    // RECORD is the module's primary transport control and stays on --warn:
                    // it is the one action that starts writing. Was a Material Button with an 8dp
                    // rounded shape -- the roundest thing in AUDIO -- plus a tinted container and a
                    // manual border over it.
                    QuantumButton(
                        "RECORD", Phosphor.Warn, themeColor.copy(alpha = 0.6f), Fonts.ChakraPetch,
                        glyph = Glyph.Record,
                        emphasis = ButtonEmphasis.WARN,
                        fontSize = 14.sp,
                        modifier = Modifier.size(width = 150.dp, height = 56.dp),
                    ) {
                        if (recordPermission.status.isGranted) {
                            record()
                        } else {
                            recordPermission.launchPermissionRequest()
                        }
                    }
                } else {
                    QuantumButton(
                        "STOP", themeColor, themeColor.copy(alpha = 0.6f), Fonts.ChakraPetch,
                        glyph = Glyph.Stop,
                        fontSize = 14.sp,
                        modifier = Modifier.size(width = 150.dp, height = 56.dp),
                    ) { viewModel.stopRecording() }
                }
            }

            // What became of the last recording or copy. It stays until the next one starts.
            Text(
                text = noticeState?.text.orEmpty(),
                color = if (noticeState?.warn == true) Phosphor.Warn else themeColor,
                fontSize = 10.sp,
                fontFamily = Fonts.ChakraPetch,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "FIELD CAPTURE BUFFER HISTORY",
                    color = themeColor,
                    fontSize = 11.sp,
                    fontFamily = Fonts.ChakraPetch,
                    fontWeight = FontWeight.Bold
                )
                QuantumButton(
                    if (isExportingState) "COPYING" else "COPY TO PHONE",
                    themeColor, dimColor, Fonts.ChakraPetch,
                    emphasis = ButtonEmphasis.SECONDARY,
                    enabled = !isExportingState,
                    fontSize = 10.sp,
                ) { viewModel.exportRecordings() }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .border(width = 1.dp, color = themeColor.copy(alpha = 0.3f), shape = CutCornerShape(4.dp))
                    .background(Phosphor.Crt)
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val recordings = trackListState.filter { !it.isSynthetic }
                if (recordings.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                QuantumIcon(Glyph.Mic, tint = themeColor.copy(alpha = 0.3f), size = 36.dp)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "CAPTURE BUFFER EMPTY",
                                    color = themeColor.copy(alpha = 0.4f),
                                    fontSize = 11.sp,
                                    fontFamily = Fonts.ChakraPetch
                                )
                                Text(
                                    text = "No logged transmissions recorded yet.",
                                    color = themeColor.copy(alpha = 0.3f),
                                    fontSize = 9.sp,
                                    fontFamily = Fonts.ChakraPetch,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                        }
                    }
                } else {
                    items(recordings) { fileInfo ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(indication = null, interactionSource = null) { toDelete = fileInfo }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                QuantumIcon(Glyph.Mic, tint = themeColor, size = 16.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = fileInfo.title,
                                        color = themeColor,
                                        fontSize = 12.sp,
                                        fontFamily = Fonts.ChakraPetch,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (fileInfo.isPlayable) "SECURE LOG CH-MIC" else "CANNOT BE PLAYED",
                                        color = if (fileInfo.isPlayable) themeColor.copy(alpha = 0.5f) else Phosphor.Warn,
                                        fontSize = 9.sp,
                                        fontFamily = Fonts.ChakraPetch
                                    )
                                }
                            }
                            Text(
                                text = fileInfo.durationText,
                                color = themeColor,
                                fontSize = 11.sp,
                                fontFamily = Fonts.ChakraPetch,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        HorizontalDivider(color = themeColor.copy(alpha = 0.1f))
                    }
                }
            }
        }

        toDelete?.let { track ->
            QuantumDialog(
                title = "RECORDING",
                color = Phosphor.Warn,
                dimColor = dimColor,
                font = Fonts.ChakraPetch,
                message = "ERASE '${track.title}' FOR GOOD?" +
                    if (track.file.parentFile?.name == "recordings") " A COPY MADE WITH COPY TO PHONE STAYS." else "",
                actions = {
                    Action("KEEP", Phosphor.Warn, dimColor, Fonts.ChakraPetch, ButtonEmphasis.SECONDARY) { toDelete = null }
                    Action("ERASE", Phosphor.Warn, dimColor, Fonts.ChakraPetch, ButtonEmphasis.WARN) {
                        viewModel.deleteRecording(track)
                        toDelete = null
                    }
                }
            )
        }

        // Real async wait: mic hardware allocation (MediaRecorder.prepare()+start() on Dispatchers.IO).
        if (isPreparingState) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Phosphor.Crt.copy(alpha = 0.92f)),
                contentAlignment = Alignment.Center
            ) {
                PleaseStandbyCard(
                    subline = "ALLOCATING MIC HARDWARE",
                    color = themeColor,
                    dimColor = dimColor,
                    font = Fonts.ChakraPetch
                )
            }
        }
    }
}
