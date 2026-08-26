package com.quantumos.config.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.SoundRuntime
import com.quantumos.core.SoundCue
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.Glyph
import com.quantumos.appshell.QuantumIcon
import com.quantumos.appshell.QuantumButton
import com.quantumos.appshell.QuantumTextField
import com.quantumos.core.BootPace
import com.quantumos.core.DeploymentRegion
import com.quantumos.core.DeploymentRegions
import com.quantumos.core.PhosphorHue
import com.quantumos.core.WxRegion

/*
 * ConfigScreen -- CONFIG's main content (Task Brief §3): the single settings home. Three durable
 * settings, each a tap-to-cycle row (same interaction language the old STATUS-channel rows used,
 * ported here since this module now replaces that inline hop -- brief §3/acceptance §5). All three
 * persist via the shared SettingsStore (see ConfigViewModel) -- no local/fake copies of anything.
 */
@Composable
fun ConfigScreen(
    phosphorHue: PhosphorHue,
    bootPace: BootPace,
    region: DeploymentRegion,
    themeColor: Color,
    themeColorDim: Color,
    onCyclePhosphor: () -> Unit,
    onCycleBootPace: () -> Unit,
    onCycleRegion: () -> Unit,
    cuesEnabled: Boolean,
    onToggleCues: () -> Unit,
    killSwitch: Boolean,
    voiceEnabled: Boolean,
    voiceIsH2: Boolean,
    callsign: String,
    onToggleKillSwitch: () -> Unit,
    onToggleVoice: () -> Unit,
    onToggleVoiceIdentity: () -> Unit,
    onSetCallsign: (String) -> Unit,
    wxRegionOverride: WxRegion?,
    onCycleWxRegion: () -> Unit,
    onOpenAvatarPreview: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    var editingCallsign by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf(callsign) }

    Column(
        modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(horizontal = 16.dp)
            // Scrollable now. Three rows fitted any screen; ten do not fit the cover screen, and a
            // settings home that silently clips its last setting would be a worse problem than the
            // scattering it was built to fix.
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            "FIELD UNIT CONFIGURATION",
            color = themeColor,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "THE SINGLE SETTINGS HOME -- ONE SOURCE OF TRUTH, NOT ONE PLACE TO TAP",
            color = themeColorDim,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 9.sp
        )
        Spacer(Modifier.height(18.dp))

        SettingCycleRow(
            glyph = Glyph.Phosphor,
            label = "PHOSPHOR",
            value = phosphorHue.name,
            color = themeColor,
            dimColor = themeColorDim,
            onClick = onCyclePhosphor
        )
        SettingCycleRow(
            glyph = Glyph.BootPace,
            label = "BOOT PACE",
            value = if (bootPace == BootPace.DELIBERATE) "DELIBERATE" else "SNAPPY",
            color = themeColor,
            dimColor = themeColorDim,
            onClick = onCycleBootPace
        )
        SettingCycleRow(
            glyph = Glyph.Region,
            label = "DEPLOYMENT REGION",
            value = DeploymentRegions.label(region),
            color = themeColor,
            dimColor = themeColorDim,
            onClick = onCycleRegion
        )

        SettingCycleRow(
            glyph = Glyph.Say,
            label = "SOUND CUES",
            value = if (cuesEnabled) "ENABLED" else "SILENT",
            color = themeColor,
            dimColor = themeColorDim,
            onClick = onToggleCues
        )
        // Says what it is NOT, because Stealth also mutes and an Operator could reasonably assume
        // one of these controls is the other.
        Text(
            "SEPARATE FROM STEALTH, WHICH MUTES AS PART OF GOING DARK",
            color = themeColorDim,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 9.sp,
            modifier = Modifier.padding(start = 24.dp)
        )

        /*
         * SOUND CHECK (Fold 6, Checkpoint beta).
         *
         * The palette was reported completely silent while QUARK spoke, and nothing in the OS could
         * say which of five gates had swallowed the cue. This plays a real cue through the real path
         * and prints what it found -- the cues setting, Stealth, the device's own volume, and the
         * engine's last fault. Same discipline as `[ RADIO REPORT ]` and `[ SELF TEST ]` in COMMS,
         * for the same reason: a subsystem that cannot report its own state is one the Operator has
         * to guess about.
         */
        val soundCtx = LocalContext.current
        var soundReport by remember { mutableStateOf<String?>(null) }
        SettingCycleRow(
            glyph = Glyph.Say,
            label = "SOUND CHECK",
            value = "[ RUN ]",
            color = themeColor,
            dimColor = themeColorDim,
            onClick = { soundReport = SoundRuntime.selfTest(soundCtx) }
        )
        soundReport?.let { report ->
            Text(
                report,
                color = themeColorDim,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 9.sp,
                modifier = Modifier.padding(start = 24.dp)
            )
            Text(
                "YOU SHOULD HAVE HEARD A TWO-NOTE CONFIRM. IF NOT, THE LINE ABOVE SAYS WHY.",
                color = themeColorDim,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 9.sp,
                modifier = Modifier.padding(start = 24.dp)
            )
        }

        SectionRule(themeColorDim)
        SectionHeader("QUARK", themeColor)

        SettingCycleRow(
            glyph = Glyph.Say,
            label = "VOICE",
            value = if (voiceEnabled) "ENABLED" else "MUTED",
            color = themeColor,
            dimColor = themeColorDim,
            onClick = onToggleVoice
        )
        SettingCycleRow(
            glyph = Glyph.Say,
            label = "VOICE IDENTITY",
            value = if (voiceIsH2) "QUARK-H2" else "PLACEHOLDER",
            color = themeColor,
            dimColor = themeColorDim,
            onClick = onToggleVoiceIdentity
        )
        SettingCycleRow(
            glyph = Glyph.Warn,
            label = "BRAIN FALLBACK",
            value = if (killSwitch) "SCRIPTED ONLY" else "ON-DEVICE",
            color = themeColor,
            dimColor = themeColorDim,
            onClick = onToggleKillSwitch
        )
        // Says what the control actually does. BRAIN FALLBACK is the kill switch, and "kill switch"
        // is engineering vocabulary for a rollback that an Operator experiences as QUARK getting
        // less capable -- so the row states the consequence rather than the mechanism.
        Text(
            if (killSwitch) "QUARK ANSWERS FROM THE BANKED LIBRARY ONLY"
            else "QUARK ANSWERS FROM THE ON-DEVICE MODEL",
            color = themeColorDim,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 9.sp,
            modifier = Modifier.padding(start = 24.dp, bottom = 6.dp)
        )
        Text(
            "MODEL AND VOICE FILES ARE PROVISIONED IN QUARK'S OWN PANEL",
            color = themeColorDim,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 9.sp,
            modifier = Modifier.padding(start = 24.dp)
        )

        SectionRule(themeColorDim)
        SectionHeader("FIELD NET", themeColor)

        SettingCycleRow(
            glyph = Glyph.CommsChannel,
            label = "UNIT CALLSIGN",
            value = callsign,
            color = themeColor,
            dimColor = themeColorDim,
            onClick = { draft = callsign; editingCallsign = !editingCallsign }
        )
        if (editingCallsign) {
            Spacer(Modifier.height(4.dp))
            QuantumTextField(
                value = draft,
                onValueChange = { draft = it },
                color = themeColor, dimColor = themeColorDim, font = Fonts.ChakraPetch,
                placeholder = "HQ-6",
            )
            Spacer(Modifier.height(6.dp))
            QuantumButton(
                "SET CALLSIGN", themeColor, themeColorDim, Fonts.ChakraPetch,
                bracketed = true, fontSize = 11.sp,
            ) {
                onSetCallsign(draft)
                editingCallsign = false
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "A-Z 0-9 AND HYPHEN ONLY. APPLIES TO LINKS OPENED AFTER THE CHANGE.",
                color = themeColorDim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
            )
        }

        SectionRule(themeColorDim)
        SectionHeader("WEATHER BAND", themeColor)

        SettingCycleRow(
            // Glyph.Region, not a weather mark: `Weather` exists in the APP-ICON pack (AppGlyph),
            // not in the OS chrome vocabulary, and this row is about a region either way.
            glyph = Glyph.Region,
            label = "ALERT REGION",
            value = wxRegionOverride?.label ?: "AUTO",
            color = themeColor,
            dimColor = themeColorDim,
            onClick = onCycleWxRegion
        )
        Text(
            if (wxRegionOverride == null) "DERIVED FROM POSITION"
            // The warning is the point of the control existing at all. A forced region shows another
            // place's warnings, and a typhoon signal for the wrong city is worse than none.
            else "FORCED. WX SHOWS ALERTS FOR THIS REGION, NOT YOUR POSITION.",
            color = if (wxRegionOverride == null) themeColorDim else Phosphor.Warn,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 9.sp,
            modifier = Modifier.padding(start = 24.dp)
        )

        SectionRule(themeColorDim)
        Spacer(Modifier.height(10.dp))
        Text(
            "NO NETWORK DEPENDENCY. EVERY SETTING HERE PERSISTS ACROSS RESTARTS.",
            color = themeColorDim,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 9.sp
        )

        Spacer(Modifier.height(18.dp))
        // Temporary, provisional entry point for the Phase 4b AGSL overlay shader dev-preview --
        // NOT the real navigation decision for where "QUARK Core App" lives (that's a Director call,
        // see art/quark-avatar/PRODUCTION_LOG.md). Deliberately not styled as SettingCycleRow: this
        // is a one-shot launch action, not a persisted cycling setting.
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { onOpenAvatarPreview() }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "[ DEV: QUARK AVATAR PREVIEW > ]",
                color = themeColorDim,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun SectionRule(dimColor: Color) {
    Spacer(Modifier.height(18.dp))
    Text(
        "----------------------------------------",
        color = dimColor,
        fontFamily = Fonts.ChakraPetch,
        fontSize = 12.sp
    )
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun SectionHeader(text: String, color: Color) {
    Text(
        text,
        color = color,
        fontFamily = Fonts.ChakraPetch,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold
    )
    Spacer(Modifier.height(6.dp))
}

// A tappable settings row: dim label · bright value · ► cycle affordance. Tap cycles the setting
// (and persists it, see ConfigViewModel). Same tap-to-cycle pattern the old STATUS rows used.
@Composable
private fun SettingCycleRow(
    glyph: Glyph,
    label: String,
    value: String,
    color: Color,
    dimColor: Color,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            // The settings home's primary interaction, and it was silent: these rows are a bespoke
            // composable rather than a `QuantumButton`, so the shared vocabulary's click did not
            // reach them. A settings screen where changing a setting makes no sound is the surface
            // where the omission is most obvious.
            .clickable { SoundRuntime.play(SoundCue.UI_CLUNK); onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QuantumIcon(glyph, tint = color, size = 16.dp)
        Spacer(Modifier.width(8.dp))
        Text(label.padEnd(18), color = dimColor, fontFamily = Fonts.ChakraPetch, fontSize = 13.sp)
        Text(": $value", color = color, fontFamily = Fonts.ChakraPetch, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        QuantumIcon(Glyph.Forward, color, size = 13.dp)
    }
}
