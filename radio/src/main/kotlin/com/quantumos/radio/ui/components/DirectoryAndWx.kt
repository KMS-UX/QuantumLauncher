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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.ButtonEmphasis
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumButton
import com.quantumos.core.AlertCoverage
import com.quantumos.core.RadioStation
import com.quantumos.core.WxState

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

        results.take(12).forEach { st ->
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
 * So the three cases are visibly different:
 *   - an official source that answered and found nothing: NO WARNINGS IN FORCE
 *   - an official source that could not be reached: the error, in --warn
 *   - no source for this region at all: the region named, and what is missing said out loud
 */
@Composable
fun WxSection(
    wx: WxState,
    bright: Color,
    dim: Color,
    onRefresh: () -> Unit,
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
                    "${r.temperatureC.toInt()}°C  ·  ${r.condition}",
                    color = bright, fontFamily = font, fontSize = 18.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "FEELS ${r.feelsLikeC.toInt()}°C · HUMIDITY ${r.humidityPercent}% · " +
                        "WIND ${r.windKph.toInt()} KM/H ${r.windCardinal}",
                    color = dim, fontFamily = font, fontSize = 10.sp
                )
                Text(
                    "PRESSURE ${r.pressureHpa.toInt()} HPA · PRECIP ${r.precipitationMm} MM",
                    color = dim, fontFamily = font, fontSize = 10.sp
                )
            }
            else -> Text(
                wx.error ?: "NO READING",
                color = Phosphor.Warn, fontFamily = font, fontSize = 10.sp
            )
        }

        Spacer(Modifier.height(10.dp))
        Text("// WARNINGS", color = dim, fontFamily = font, fontSize = 10.sp)
        Spacer(Modifier.height(4.dp))

        val src = wx.alertSource

        // A forced region says so, first and in --warn: everything below it describes somewhere the
        // Operator may not be standing.
        if (wx.regionForced) {
            Text(
                "REGION FORCED IN CONFIG — ${wx.region.label}, NOT YOUR POSITION",
                color = Phosphor.Warn, fontFamily = font, fontSize = 9.sp,
            )
            Spacer(Modifier.height(4.dp))
        }

        /*
         * FOUR OUTCOMES, FOUR LINES. This branch collapsed three of them into one on the first
         * hardware outing: Japan's feed became fetchable, but the rendering was still keyed on
         * OFFICIAL, so a fetched-and-empty BEST_EFFORT result fell to the final `else` and printed
         * its SOURCE NOTE -- a label, with no verdict about warnings anywhere in it. Fetched and
         * empty, never fetched, and fetched-but-unreadable all looked identical, which is the exact
         * collapse the WxState type was built to prevent.
         *
         * The distinction that matters is between what a source SAID and what is TRUE:
         * "NO WARNINGS IN FORCE" is a claim only Hong Kong's documented API has standing to make.
         */
        when {
            wx.alerts.isNotEmpty() -> wx.alerts.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(a.name, color = Phosphor.Warn, fontFamily = font, fontSize = 11.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text(a.level, color = Phosphor.Warn, fontFamily = font, fontSize = 9.sp)
                }
            }

            // Asked, answered, and entitled to be believed.
            wx.alertsAreAuthoritative -> Text(
                "NO WARNINGS IN FORCE — ${src?.note ?: ""}",
                color = bright, fontFamily = font, fontSize = 10.sp
            )

            // Asked and answered, by a feed that may be incomplete. REPORTED, not IN FORCE.
            wx.alertsCheckedButUnofficial -> Column {
                Text(
                    "NO WARNINGS REPORTED",
                    color = bright, fontFamily = font, fontSize = 10.sp
                )
                Text(
                    "BEST EFFORT — ${src?.note ?: ""} — MAY BE INCOMPLETE",
                    color = dim, fontFamily = font, fontSize = 9.sp
                )
            }

            // A source exists and we could not read it. Must never read as "nothing in force".
            wx.alertsUnreadable -> Text(
                wx.error ?: "ALERT FEED UNREACHABLE — WARNING STATE UNKNOWN",
                color = Phosphor.Warn, fontFamily = font, fontSize = 10.sp
            )

            // No source at all for this region, which is a fact rather than a failure.
            else -> Text(
                src?.note ?: "NO ALERT SOURCE FOR THIS REGION — FORECAST ONLY",
                color = dim, fontFamily = font, fontSize = 10.sp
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
