package com.quantumos.config

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.quantumos.appshell.PhosphorHueRuntime
import com.quantumos.appshell.SettingsStore
import com.quantumos.appshell.SoundRuntime
import com.quantumos.core.BootPace
import com.quantumos.core.DeploymentRegion
import com.quantumos.core.FieldCallsign
import com.quantumos.core.PhosphorHue
import com.quantumos.core.WxRegion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * ConfigViewModel -- CONFIG's state (Task Brief §3). CONFIG is a docked library module and cannot
 * reach the launcher's live QuantumStateEngine directly (it would be a circular dependency -- :app
 * depends on :config to launch it; see the App Shell Integration BUILD_LOG note on AiAssistBridge for
 * the same constraint elsewhere in this repo). So boot pace / region are read from -- and written
 * straight back to -- the shared :app-shell SettingsStore, the SAME store QuantumRuntime uses. That
 * store is the single durable source of truth (brief §3): the launcher re-reads it on its own
 * ON_RESUME (QuantumRuntime.resyncPersistedSettings()) so a change made here is picked up the moment
 * HOME is next shown, without CONFIG ever touching the engine.
 *
 * Phosphor hue is different (Core Apps Polish Pass, Item 2 fix): it no longer owns its own
 * MutableStateFlow seeded once from SettingsStore -- that was exactly the "two independent toggles"
 * drift risk the polish-pass brief flagged (a change from the Vitality panel would only reach CONFIG
 * on its next cold start). It now reads/writes PhosphorHueRuntime directly, the one process-wide live
 * StateFlow every docked module + the launcher shares -- so CONFIG's own row updates the instant
 * ANYTHING else changes the hue, and vice versa, no restart either way.
 */
class ConfigViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx get() = getApplication<Application>()

    init { PhosphorHueRuntime.init(ctx) }

    val phosphorHue: StateFlow<PhosphorHue> get() = PhosphorHueRuntime.activeHue

    private val _bootPace = MutableStateFlow(SettingsStore.loadBootPace(ctx))
    val bootPace: StateFlow<BootPace> = _bootPace.asStateFlow()

    private val _region = MutableStateFlow(SettingsStore.loadRegion(ctx))
    val region: StateFlow<DeploymentRegion> = _region.asStateFlow()

    fun cyclePhosphorHue() {
        PhosphorHueRuntime.cycleHue(ctx)
    }

    fun cycleBootPace() {
        val next = when (_bootPace.value) {
            BootPace.DELIBERATE -> BootPace.SNAPPY
            BootPace.SNAPPY -> BootPace.DELIBERATE
        }
        _bootPace.value = next
        SettingsStore.saveBootPace(ctx, next)
    }

    /*
     * QUARK's settings, and the field-net callsign, pulled in from the two modules that had grown
     * their own controls.
     *
     * CONFIG's own copy has claimed to be "THE ONLY SETTINGS SURFACE IN THE FIELD UNIT" since it was
     * built, and it had quietly stopped being true: the kill switch and the voice pair lived behind
     * a caret in QUARK's panel, and the callsign in COMMS. This module still cannot reach the live
     * engine -- the circular-dependency constraint above is unchanged -- so it does what it already
     * does for boot pace and region: writes the shared store, and lets `resyncPersistedSettings()`
     * pick the change up on the launcher's next resume.
     *
     * The QUARK panel is deliberately NOT removed. It is the surface an Operator is on when they are
     * already talking to her, and reaching CONFIG from there is three navigations. Both surfaces now
     * read and write the same store, so they cannot disagree -- which is the actual problem worth
     * solving. Consolidation here means one source of truth, not one place to tap.
     */
    private val _killSwitch = MutableStateFlow(SettingsStore.loadKillSwitch(ctx))
    val killSwitch: StateFlow<Boolean> = _killSwitch.asStateFlow()

    private val _voiceEnabled = MutableStateFlow(SettingsStore.loadVoiceEnabled(ctx))
    val voiceEnabled: StateFlow<Boolean> = _voiceEnabled.asStateFlow()

    private val _voiceIsH2 = MutableStateFlow(SettingsStore.loadVoiceIsH2(ctx))
    val voiceIsH2: StateFlow<Boolean> = _voiceIsH2.asStateFlow()

    private val _callsign = MutableStateFlow(
        FieldCallsign.normalise(SettingsStore.loadCallsign(ctx) ?: FieldCallsign.UNSET)
    )
    val callsign: StateFlow<String> = _callsign.asStateFlow()

    fun toggleKillSwitch() {
        _killSwitch.value = !_killSwitch.value
        SettingsStore.saveKillSwitch(ctx, _killSwitch.value)
    }

    /*
     * Sound cues on/off.
     *
     * Deliberately NOT folded into Stealth. Stealth mutes as a side effect of going dark, but it also
     * dims the display and changes QUARK -- it is a posture, not a volume control, and an Operator who
     * wants a quiet unit should not have to enter a tactical mode to get one.
     *
     * Writes through `SoundRuntime` rather than straight to the store, because the runtime holds the
     * live value every module reads; going around it would leave the OS still clicking until the next
     * process start.
     */
    private val _cuesEnabled = MutableStateFlow(SettingsStore.loadCuesEnabled(ctx))
    val cuesEnabled: StateFlow<Boolean> = _cuesEnabled.asStateFlow()

    fun toggleCues() {
        val next = !_cuesEnabled.value
        _cuesEnabled.value = next
        SoundRuntime.setCuesEnabled(ctx, next)
    }

    fun toggleVoice() {
        _voiceEnabled.value = !_voiceEnabled.value
        SettingsStore.saveVoiceEnabled(ctx, _voiceEnabled.value)
    }

    fun toggleVoiceIdentity() {
        _voiceIsH2.value = !_voiceIsH2.value
        SettingsStore.saveVoiceIsH2(ctx, _voiceIsH2.value)
    }

    /*
     * WX alert region. AUTO (null) is the shipping behaviour; the rest force it.
     *
     * A diagnostic control, and it is in the settings home rather than hidden because the thing it
     * makes possible -- checking that the Japanese feed works from Hong Kong -- is something the
     * Director does, not something engineering does once. Cycles through AUTO and the four surveyed
     * regions; ELSEWHERE is excluded because forcing "unsurveyed" is the same as having no feed,
     * which AUTO already covers wherever it is true.
     */
    private val _wxRegionOverride = MutableStateFlow(SettingsStore.loadWxRegionOverride(ctx))
    val wxRegionOverride: StateFlow<WxRegion?> = _wxRegionOverride.asStateFlow()

    fun cycleWxRegion() {
        val cycle = listOf(
            null, WxRegion.HONG_KONG, WxRegion.JAPAN, WxRegion.MACAO, WxRegion.MAINLAND_CHINA,
        )
        val next = cycle[(cycle.indexOf(_wxRegionOverride.value) + 1) % cycle.size]
        _wxRegionOverride.value = next
        SettingsStore.saveWxRegionOverride(ctx, next)
    }

    fun setCallsign(raw: String) {
        // Normalisation belongs to :core and happens in exactly one place. The store holds whatever
        // it is given; letting each caller invent its own rules is how the normaliser and the
        // validator drifted apart earlier this session.
        val cs = FieldCallsign.normalise(raw)
        _callsign.value = cs
        SettingsStore.saveCallsign(ctx, cs)
    }

    /**
     * Re-read everything the other surfaces might have changed while CONFIG was in the background.
     *
     * Same reason the launcher has `resyncPersistedSettings`: these values are seeded once at
     * construction, and QUARK's panel and COMMS can both move them. Called from ON_RESUME.
     */
    fun resync() {
        _bootPace.value = SettingsStore.loadBootPace(ctx)
        _region.value = SettingsStore.loadRegion(ctx)
        _killSwitch.value = SettingsStore.loadKillSwitch(ctx)
        _voiceEnabled.value = SettingsStore.loadVoiceEnabled(ctx)
        _cuesEnabled.value = SettingsStore.loadCuesEnabled(ctx)
        _voiceIsH2.value = SettingsStore.loadVoiceIsH2(ctx)
        _callsign.value = FieldCallsign.normalise(SettingsStore.loadCallsign(ctx) ?: FieldCallsign.UNSET)
        _wxRegionOverride.value = SettingsStore.loadWxRegionOverride(ctx)
    }

    fun cycleDeploymentRegion() {
        val next = when (_region.value) {
            DeploymentRegion.JAPAN -> DeploymentRegion.HONG_KONG
            DeploymentRegion.HONG_KONG -> DeploymentRegion.JAPAN
        }
        _region.value = next
        SettingsStore.saveRegion(ctx, next)
    }
}
