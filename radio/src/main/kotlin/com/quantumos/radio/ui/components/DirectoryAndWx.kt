package com.quantumos.radio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.quantumos.appshell.ButtonEmphasis
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumButton
import com.quantumos.core.JmaArea
import com.quantumos.core.JmaAreas
import com.quantumos.core.RadioStation
import com.quantumos.core.WxLine
import com.quantumos.core.WxPanel
import com.quantumos.core.WxRegion
import com.quantumos.core.WxState
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private const val SHOWN_RESULTS = 12

/*
 * The live directory and the WX band.
 *
 * DIRECTORY. Searching only ever ADDS to the dial: the bundled catalogue is always present in the
 * band lists, so a directory outage costs the Operator a search box and never a working station.
 * That is the Director's "fall back to the bundled list if the live one goes down", implemented as a
 * property of the layout rather than as an error path that has to fire correctly.
 *
 * PIN is the part that matters most. Neither of us can verify a stream URL by looking at it, so the
 * offline set fills itself with stations the Operator has actually HEARD working on this device.
 */
@Composable
fun DirectorySection(
    query: String,
    results: List<RadioStation>,
    searching: Boolean,
    note: String,
    isPinned: (String) -> Boolean,
    bright: Color,
    dim: Color,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onTune: (RadioStation) -> Unit,
    onPin: (RadioStation) -> Unit,
    onUnpin: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val font = Fonts.ChakraPetch
    Column(
        modifier
            .fillMaxWidth()
            .border(1.dp, dim.copy(alpha = 0.4f), CutCornerShape(4.dp))
            .padding(12.dp)
    ) {
        Text("TRANSMITTER DIRECTORY", color = dim, fontFamily = font, fontSize = 10.sp)
        Spacer(Modifier.height(6.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .border(1.dp, dim, CutCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("> ", color = bright, fontFamily = font, fontSize = 12.sp)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text("CALLSIGN OR NAME", color = dim, fontFamily = font, fontSize = 12.sp)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = bright, fontFamily = font, fontSize = 12.sp),
                        cursorBrush = SolidColor(bright),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            QuantumButton(
                "SWEEP", bright, dim, font,
                fontSize = 10.sp,
                enabled = !searching && query.isNotBlank(),
            ) { onSearch() }
        }

        if (note.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(note, color = dim, fontFamily = font, fontSize = 9.sp)
        }

        if (searching) {
            Spacer(Modifier.height(8.dp))
            Text("SWEEPING BANDS — PLEASE STANDBY", color = bright, fontFamily = font, fontSize = 10.sp)
        }

        if (results.size > SHOWN_RESULTS) {
            Text(
                "SHOWING $SHOWN_RESULTS OF ${results.size} — NARROW THE NAME FOR THE REST",
                color = dim, fontFamily = font, fontSize = 9.sp,
            )
        }

        results.take(SHOWN_RESULTS).forEach { st ->
            val pinned = isPinned(st.id)
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .border(1.dp, dim.copy(alpha = 0.25f), CutCornerShape(2.dp))
                    .padding(8.dp)
            ) {
                Text(st.name, color = bright, fontFamily = font, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                if (st.description.isNotBlank()) {
                    Text(st.description, color = dim, fontFamily = font, fontSize = 9.sp)
                }
                if (st.isCleartext) {
                    Text("UNENCRYPTED LINK", color = Phosphor.Warn.copy(alpha = 0.8f), fontFamily = font, fontSize = 8.sp)
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuantumButton("TUNE", bright, dim, font, fontSize = 9.sp, modifier = Modifier.weight(1f)) {
                        onTune(st)
                    }
                    QuantumButton(
                        if (pinned) "UNPIN" else "PIN",
                        bright, dim, font,
                        emphasis = ButtonEmphasis.SECONDARY,
                        fontSize = 9.sp,
                        modifier = Modifier.weight(1f),
                    ) { if (pinned) onUnpin(st.id) else onPin(st) }
                }
            }
        }
    }
}

/*
 * The WX band.
 *
 * The forecast is real and global. ALERTS are not evenly available, and this panel's job is to never
 * let that gap read as "all clear" — the most dangerous possible misreport for a weather warning.
 *
 * What the warnings part says is decided line by line in :core ([WxPanel]), where every case has its
 * test: fresh, stale, partly read, unreachable, still being asked, near a border, elsewhere. This
 * composable only draws the lines, so a new case can't be forgotten here.
 */
@Composable
fun WxSection(
    wx: WxState,
    area: String?,
    bright: Color,
    dim: Color,
    onRefresh: () -> Unit,
    onSetArea: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val font = Fonts.ChakraPetch

    // A reading goes stale while it stands on the screen, so its age is taken again every minute, and
    // at once on return to the app. Nothing runs while the screen isn't in front.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, wx) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000)
            }
        }
    }

    Column(
        modifier
            .fillMaxWidth()
            .border(1.dp, dim.copy(alpha = 0.4f), CutCornerShape(4.dp))
            .padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("ATMOSPHERIC", color = dim, fontFamily = font, fontSize = 10.sp)
            Spacer(Modifier.weight(1f))
            Text(wx.region.label, color = dim, fontFamily = font, fontSize = 9.sp)
        }
        Spacer(Modifier.height(8.dp))

        val r = wx.reading
        when {
            wx.loading -> Text("READING ATMOSPHERE — PLEASE STANDBY", color = bright, fontFamily = font, fontSize = 10.sp)
            r != null -> {
                Text(
                    "${whole(r.temperatureC)}°C  ·  ${r.condition}",
                    color = bright, fontFamily = font, fontSize = 18.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "FEELS ${whole(r.feelsLikeC)}°C · HUMIDITY ${r.humidityPercent}% · " +
                        "WIND ${whole(r.windKph)} KM/H ${r.windCardinal}",
                    color = dim, fontFamily = font, fontSize = 10.sp
                )
                Text(
                    "PRESSURE ${whole(r.pressureHpa)} HPA · PRECIP ${r.precipitationMm} MM",
                    color = dim, fontFamily = font, fontSize = 10.sp
                )
                wx.readAtMs?.let { at ->
                    val old = now - at > WxPanel.STALE_READING_MS
                    Text(
                        "READ ${WxPanel.age(now - at)}",
                        color = if (old) Phosphor.Warn else dim, fontFamily = font, fontSize = 9.sp
                    )
                }
            }
            else -> Text(
                wx.forecastError ?: "NO READING",
                color = Phosphor.Warn, fontFamily = font, fontSize = 10.sp
            )
        }

        Spacer(Modifier.height(10.dp))
        Text("// WARNINGS", color = dim, fontFamily = font, fontSize = 10.sp)
        Spacer(Modifier.height(4.dp))

        val lines = remember(wx, now) { WxPanel.lines(wx, now, ZoneId.systemDefault()) }
        lines.forEach { WxLineRow(it, bright, dim) }

        // Only Japan is filed by area. With no reading at all the choice is offered too: it is one of
        // the ways to get one without a position.
        val source = wx.alertSource
        if (source == null || source.region == WxRegion.JAPAN || area != null) {
            Spacer(Modifier.height(10.dp))
            WxAreaPicker(
                area = area,
                near = source?.targets.orEmpty().mapNotNull { JmaAreas.byCode(it.office) },
                bright = bright,
                dim = dim,
                onSetArea = onSetArea,
            )
        }

        Spacer(Modifier.height(10.dp))
        QuantumButton(
            "READ ATMOSPHERE", bright, dim, font,
            fontSize = 10.sp,
            enabled = !wx.loading,
            modifier = Modifier.fillMaxWidth(),
        ) { onRefresh() }
    }
}

@Composable
private fun WxLineRow(line: WxLine, bright: Color, dim: Color) {
    val font = Fonts.ChakraPetch
    val alarm = line.tone == WxLine.Tone.ALARM
    val color = when (line.tone) {
        WxLine.Tone.BRIGHT -> bright
        WxLine.Tone.DIM -> dim
        WxLine.Tone.WARN, WxLine.Tone.ALARM -> Phosphor.Warn
    }
    Row(Modifier.fillMaxWidth().padding(vertical = if (alarm) 2.dp else 1.dp)) {
        Text(
            line.text,
            color = color,
            fontFamily = font,
            fontSize = if (alarm) 11.sp else 9.sp,
            fontWeight = if (alarm) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
        if (line.trailing.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(line.trailing, color = color, fontFamily = font, fontSize = 9.sp)
        }
    }
}

/*
 * The warning area, set by hand. It settles which side of a border the unit is on, and gives a unit
 * with no position fix something to read. The areas the last reading was about come first.
 */
@Composable
private fun WxAreaPicker(
    area: String?,
    near: List<JmaArea>,
    bright: Color,
    dim: Color,
    onSetArea: (String?) -> Unit,
) {
    val font = Fonts.ChakraPetch
    var open by rememberSaveable { mutableStateOf(false) }
    val chosen = JmaAreas.byCode(area)

    QuantumButton(
        "JMA AREA: " + (chosen?.label ?: "AUTO"),
        bright, dim, font,
        emphasis = ButtonEmphasis.SECONDARY,
        fontSize = 9.sp,
        modifier = Modifier.fillMaxWidth(),
    ) { open = !open }
    if (!open) return

    fun pick(code: String?) {
        open = false
        onSetArea(code)
    }
    Spacer(Modifier.height(6.dp))
    QuantumButton(
        "AUTO — FROM POSITION", bright, dim, font,
        fontSize = 9.sp,
        modifier = Modifier.fillMaxWidth(),
    ) { pick(null) }

    (near + (JmaAreas.ALL - near.toSet())).chunked(2).forEach { pair ->
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            pair.forEach { option ->
                QuantumButton(
                    option.label, bright, dim, font,
                    emphasis = if (option in near) ButtonEmphasis.PRIMARY else ButtonEmphasis.SECONDARY,
                    fontSize = 9.sp,
                    modifier = Modifier.weight(1f),
                ) { pick(option.code) }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** To the nearest whole number. Cutting the decimals off read 27.9 as 27 and -0.9 as 0. */
private fun whole(value: Double): String = if (value.isNaN()) "--" else value.roundToInt().toString()
