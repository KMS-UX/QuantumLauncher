package com.quantumos.appshell

import android.content.Context
import com.quantumos.core.BootPace
import com.quantumos.core.DeploymentRegion
import com.quantumos.core.PhosphorHue
import com.quantumos.core.WxRegion

/*
 * QuantumOS — persistent settings (M6, relocated to :app-shell by the SIGNAL + CONFIG Task Brief so
 * the docked :config module and the launcher read/write the SAME store — "the durable setting
 * source of truth," per the brief's CONFIG section, rather than a second copy). Plain
 * SharedPreferences, no DataStore/Room — the bar stays deliberately low, matching M6's original call.
 *
 * Pure key/value over enum names; unknown/missing values fall back to the shipped defaults
 * (Japan, Deliberate, Green) so a first boot — or a corrupted pref — is always safe.
 */
object SettingsStore {
    private const val PREFS = "quantumos_settings"
    private const val KEY_REGION = "deployment_region"
    private const val KEY_BOOT_PACE = "boot_pace"
    private const val KEY_PHOSPHOR_HUE = "phosphor_hue"

    /*
     * The settings that used to live somewhere else.
     *
     * CONFIG's own copy has read "THE ONLY SETTINGS SURFACE IN THE FIELD UNIT" since it was built,
     * and that stopped being true as QUARK and COMMS each grew controls of their own: the kill
     * switch and the voice pair sat in QUARK's panel behind a caret, and the field-net callsign sat
     * in COMMS. Three surfaces, three lifetimes, one of them (the kill switch) not persisted at all.
     *
     * They are keys here now, and the modules read and write THIS store rather than keeping their
     * own copies -- the same move the phosphor hue made when CONFIG took it off the engine. The
     * alternative, a settings screen that reaches into three modules, would have been a fourth
     * source of truth wearing a consolidation's clothes.
     */
    private const val KEY_KILL_SWITCH = "quark_kill_switch"
    private const val KEY_VOICE_ENABLED = "quark_voice_enabled"
    private const val KEY_VOICE_H2 = "quark_voice_h2"
    private const val KEY_CALLSIGN = "field_net_callsign"
    private const val KEY_WX_REGION = "wx_region_override"
    private const val KEY_WX_AREA = "wx_area"
    private const val KEY_CUES = "sound_cues_enabled"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadRegion(context: Context): DeploymentRegion =
        runCatching { DeploymentRegion.valueOf(prefs(context).getString(KEY_REGION, null) ?: "") }
            .getOrDefault(DeploymentRegion.JAPAN)

    fun loadBootPace(context: Context): BootPace =
        runCatching { BootPace.valueOf(prefs(context).getString(KEY_BOOT_PACE, null) ?: "") }
            .getOrDefault(BootPace.DELIBERATE)

    // CONFIG becomes the durable source of truth for the phosphor hue (SIGNAL + CONFIG Task Brief
    // §3) — previously this was in-memory-only in QuantumStateEngine and reset to green on relaunch
    // (a known M4 limit). Default GREEN matches the engine's own shipped default.
    fun loadPhosphorHue(context: Context): PhosphorHue =
        runCatching { PhosphorHue.valueOf(prefs(context).getString(KEY_PHOSPHOR_HUE, null) ?: "") }
            .getOrDefault(PhosphorHue.GREEN)

    fun saveRegion(context: Context, region: DeploymentRegion) {
        prefs(context).edit().putString(KEY_REGION, region.name).apply()
    }

    fun saveBootPace(context: Context, pace: BootPace) {
        prefs(context).edit().putString(KEY_BOOT_PACE, pace.name).apply()
    }

    fun savePhosphorHue(context: Context, hue: PhosphorHue) {
        prefs(context).edit().putString(KEY_PHOSPHOR_HUE, hue.name).apply()
    }

    /*
     * QUARK's brain fallback.
     *
     * Was process-only, and the launcher is the HOME app -- so the process effectively never dies
     * and the flag behaved exactly as if it were persisted, right up until the day it did not. That
     * is the same trap that produced the MANAGE WEIGHTS bug, where a `forceAcquisition` flag was
     * never reset because nothing ever restarted. Making it explicit rather than accidental.
     *
     * Defaults FALSE: the on-device brain is the production path, and the kill switch is the
     * rollback.
     */
    fun loadKillSwitch(context: Context): Boolean =
        prefs(context).getBoolean(KEY_KILL_SWITCH, false)

    fun saveKillSwitch(context: Context, active: Boolean) {
        prefs(context).edit().putBoolean(KEY_KILL_SWITCH, active).apply()
    }

    /** Voice on/off. Defaults ON, matching the production default set at the Brain Promotion. */
    fun loadVoiceEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VOICE_ENABLED, true)

    fun saveVoiceEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_VOICE_ENABLED, enabled).apply()
    }

    /**
     * True for QUARK-H2 (the sherpa Kokoro voice), false for the placeholder.
     *
     * Stored as a boolean rather than the enum name because the enum lives in `:app` and this store
     * is in `:app-shell`, which `:app` depends on and not the other way round. Two values, and the
     * mapping is one line at each end.
     */
    fun loadVoiceIsH2(context: Context): Boolean =
        prefs(context).getBoolean(KEY_VOICE_H2, true)

    fun saveVoiceIsH2(context: Context, h2: Boolean) {
        prefs(context).edit().putBoolean(KEY_VOICE_H2, h2).apply()
    }

    /**
     * This unit's callsign on the field net.
     *
     * Normalisation is NOT done here -- `FieldCallsign.normalise` in `:core` owns that, and doing it
     * in two places is how the normaliser and the validator drifted apart in the first place. This
     * store holds whatever it was given and hands it back.
     */
    fun loadCallsign(context: Context): String? =
        prefs(context).getString(KEY_CALLSIGN, null)

    fun saveCallsign(context: Context, callsign: String) {
        prefs(context).edit().putString(KEY_CALLSIGN, callsign).apply()
    }

    /*
     * WX alert-region override. Null means AUTO -- derive it from the GPS fix, which is the shipping
     * behaviour and the default.
     *
     * A DIAGNOSTIC, and it exists for an honest reason: the Japanese alert feed cannot be tested
     * from Hong Kong, because the region is derived from where the unit is standing. Without this
     * the JMA support would have shipped verifiable only by travelling. Callers must mark a forced
     * region as forced -- the WX panel's first line says REGION FORCED -- so an override left
     * switched on can never be mistaken for a detected region.
     */
    fun loadWxRegionOverride(context: Context): WxRegion? =
        prefs(context).getString(KEY_WX_REGION, null)
            ?.let { name -> runCatching { WxRegion.valueOf(name) }.getOrNull() }

    /**
     * Whether the OS plays its sound cues.
     *
     * Separate from Stealth on purpose. Stealth mutes as a side effect of going dark, but it also
     * dims the display and changes QUARK's behaviour -- it is a posture, not a volume control, and an
     * Operator who wants a quiet unit should not have to enter a tactical mode to get one.
     *
     * Defaults ON: the sound palette is design canon, not an accessory.
     */
    fun loadCuesEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CUES, true)

    fun saveCuesEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CUES, enabled).apply()
    }

    fun saveWxRegionOverride(context: Context, region: WxRegion?) {
        prefs(context).edit().apply {
            if (region == null) remove(KEY_WX_REGION) else putString(KEY_WX_REGION, region.name)
        }.apply()
    }

    /**
     * The Japanese warning area the Operator set by hand in RADIO's WX band, as a JMA office code, or
     * null to take it from the position. A code that JMA no longer has is ignored by the reader.
     */
    fun loadWxArea(context: Context): String? = prefs(context).getString(KEY_WX_AREA, null)

    fun saveWxArea(context: Context, code: String?) {
        prefs(context).edit().apply {
            if (code == null) remove(KEY_WX_AREA) else putString(KEY_WX_AREA, code)
        }.apply()
    }
}
