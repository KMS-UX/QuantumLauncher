package com.quantumos.appshell

import android.content.Context
import android.media.AudioManager
import com.quantumos.core.SoundCue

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

    /**
     * Play a known cue and report what happened, in one line.
     *
     * WHY THIS EXISTS. At Checkpoint beta the Director reported the whole palette silent while QUARK
     * spoke normally. Between the tap and the speaker there are five independent places a cue can
     * die -- the cues setting, Stealth, the synthesiser, `AudioTrack`, and the device's own volume
     * for the stream we asked for -- and NOT ONE of them was observable. Every single one looks
     * identical from outside: nothing happens. This project has now been bitten by that exact shape
     * in the radio, in the weather feed, in SAF and here, and the standing answer is the same each
     * time: a subsystem must be able to say why it is doing nothing.
     *
     * Deliberately plays a real cue through the real path rather than testing the parts. A report
     * that says every component is fine while the Operator hears nothing is the failure mode this
     * is meant to end, not reproduce.
     */
    fun selfTest(context: Context): String {
        val parts = mutableListOf<String>()
        parts += if (cuesEnabled) "CUES ENABLED" else "CUES SILENT"
        val stealth = QuantumStateRuntime.masterState.value.environment.isStealthMode
        parts += if (stealth) "STEALTH ENGAGED" else "STEALTH CLEAR"

        // The device's own volume for the stream the palette asks for. This is the half that lives
        // OUTSIDE the app, and it was invisible: a perfectly working engine playing into a slider at
        // zero produces exactly the report the Director sent.
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            val vol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            parts += "VOLUME $vol/$maxVol"
            if (vol == 0) parts += "DEVICE VOLUME IS ZERO"
        }

        play(SoundCue.CONFIRM_GRANTED)
        // Read after the attempt. `play` is asynchronous, so a fault raised by the playback itself
        // lands on the NEXT check -- said plainly rather than papered over with a sleep that would
        // block the UI thread to make a readout look tidier.
        parts += engine.lastFault?.let { "LAST FAULT: $it" } ?: "NO FAULT REPORTED"
        return parts.joinToString(" \u00b7 ")
    }
}
