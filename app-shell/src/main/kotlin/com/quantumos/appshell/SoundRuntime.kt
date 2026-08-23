package com.quantumos.appshell

import android.content.Context

/*
 * The one place a cue gets played.
 *
 * WHAT THE AUDIT FOUND, because it is the whole reason this file exists. `SoundEngine` was moved from
 * `:app` to `:app-shell` in Phase 19 specifically so that docked modules could reach it, and its own
 * class comment ends "Every docked module gains sound, not just the avatar."
 *
 * Counted this round: **`:app` makes nine cue calls, `:quark-avatar` makes two, and the other TEN
 * modules make zero.** COMMS, FILES, AUDIO, CAM, MAPS, RADIO, SIGNAL, CONFIG and the whole shared
 * control vocabulary are completely silent. The enabler shipped and the wiring never did — the move
 * made sound *possible* everywhere and that was quietly mistaken for making it *happen*.
 *
 * TWO ENGINES WERE ALSO RUNNING. `:app` owns one and `QuarkProjection` constructs its own, so two
 * AudioTracks existed with two independent ideas of stealth. One engine, here.
 *
 * WHY THIS IS AN OBJECT AND NOT A PARAMETER. A cue is not state and nothing reads it back; threading
 * an engine through every composable in nine modules to play a 90ms click would be a worse cost than
 * a singleton. It follows `PhosphorHueRuntime` and `QuantumStateRuntime`, which solved the same
 * problem for the same reason.
 */
object SoundRuntime {

    private val engine = SoundEngine()

    private var appContext: Context? = null

    /**
     * Whether cues sound at all.
     *
     * SEPARATE FROM STEALTH, deliberately. Stealth mutes everything as a side effect of going dark,
     * and that is correct — but it also dims the display and changes QUARK's behaviour, so it is a
     * posture, not a volume control. An Operator in a quiet room who wants the OS silent should not
     * have to enter a tactical mode to get it. Defaults ON: the sound palette is part of the design
     * canon, not an accessory.
     */
    var cuesEnabled: Boolean = true
        private set

    /** Load the persisted preference. Safe to call more than once. */
    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        cuesEnabled = SettingsStore.loadCuesEnabled(ctx)
    }

    fun setCuesEnabled(context: Context, enabled: Boolean) {
        cuesEnabled = enabled
        SettingsStore.saveCuesEnabled(context.applicationContext, enabled)
    }

    /**
     * Play a cue.
     *
     * Stealth is read from the live engine rather than passed in, so no call site can get it wrong
     * and none of them has to know the rule. `SoundEngine` applies the gate itself and lets the two
     * stealth transition cues through — they ARE the sound of going dark and coming back.
     *
     * A no-op before `:app` publishes its engine, which is the right default: cues that fire during
     * boot before the state exists would sound with no stealth gate at all.
     */
    fun play(cue: String, gain: Float = 1f) {
        if (!cuesEnabled) return
        val stealth = QuantumStateRuntime.masterState.value.environment.isStealthMode
        engine.play(cue, stealth, gain)
    }
}
