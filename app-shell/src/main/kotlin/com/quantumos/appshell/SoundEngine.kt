package com.quantumos.appshell

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.quantumos.core.SoundCue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/*
 * QuantumOS — SoundEngine (M6 Step 4). The audio twin of the motion language: short, functional,
 * PROCEDURALLY SYNTHESISED cues — relays, mechanical keys, phosphor beeps, CRT-era tones — the same
 * spirit as the Web-Audio synthesis in the HTML prototypes. NOT professionally produced audio files;
 * that's a future identity/polish refinement, explicitly out of scope (brief Step 4 / hard stop).
 *
 * Every audio token the engine + scripted library emit since M0 finally produces a distinct, audible
 * cue here. Nothing is a placeholder beep standing in for all of them — each signature has its own
 * synthesis recipe. No cinematic swells, no orchestral pads (house style).
 *
 * Stealth gate: while Stealth is engaged the app's own SFX are muted (the M3/M5 isStealthMode flag
 * finally has teeth) — EXCEPT the two stealth transition cues themselves, which ARE the sound of
 * going dark / coming back and must be heard.
 *
 * **Moved from `:app` to `:app-shell` in Phase 19.** It lived in `com.quantumos.shell.ui`, and `:app`
 * depends on every docked module and never the reverse — so no docked module could reach it and
 * QUARK's avatar was silent despite her three chirps having been in this bank since M6. The class is
 * unchanged apart from its package; it now sits beside the other things every module shares
 * (PhosphorHueRuntime, SettingsStore, the App Shell chrome), and :app constructs it exactly as
 * before. Every docked module gains sound, not just the avatar.
 */
class SoundEngine {
    // IO, not Default. `blast` now waits for the hardware to actually render the cue (see its
    // comment), and parking a Default worker -- there are only as many as there are cores -- behind
    // a 300ms tone is how a burst of cues starves everything else that dispatcher is for.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * What the last playback attempt did, for the CONFIG sound check.
     *
     * Audio output cannot be unit-tested and could not be verified off-device: the Director reported
     * the whole palette silent while QUARK spoke normally, and there was nothing anywhere in the
     * system that could tell "the cue never fired" from "the cue played into a muted stream". This
     * is the smallest thing that distinguishes them.
     */
    @Volatile
    var lastFault: String? = null
        private set

    @Volatile
    var lastPlayed: String? = null
        private set

    // gain (0..1, default full): Launcher Restructure Phase 2 — the gear-reel's detent click scales
    // its own loudness with spin speed (ratchet feel, Build Brief §Phase 2). Every other call site
    // keeps the default and is unaffected.
    fun play(token: String, stealth: Boolean, gain: Float = 1f) {
        if (stealth && token != SoundCue.STEALTH_DOWN && token != SoundCue.STEALTH_UP) {
            lastFault = "GATED BY STEALTH"
            return
        }
        scope.launch {
            val samples = runCatching { synth(token) }.getOrNull()
            if (samples == null) {
                // An unknown token is a wiring mistake, not a quiet room. It used to vanish here.
                lastFault = "NO RECIPE FOR TOKEN $token"
                return@launch
            }
            runCatching { blast(applyGain(samples, gain)) }
                .onSuccess { lastPlayed = token }
                .onFailure { lastFault = "PLAYBACK THREW: ${it.javaClass.simpleName}" }
        }
    }

    private fun applyGain(samples: ShortArray, gain: Float): ShortArray {
        if (gain >= 0.999f) return samples
        val g = gain.coerceIn(0f, 1f)
        return ShortArray(samples.size) { (samples[it] * g).toInt().toShort() }
    }

    // ---------- the cue bank: one recipe per token ----------
    // `internal`, not private: the synthesis is pure Kotlin with no Android types in it, so it can
    // be unit-tested on the JVM. `blast()` is the only part that needs a device.
    internal fun synth(token: String): ShortArray? {
        val t = Track(durMsFor(token))
        when (token) {
            // Boot = warm power-up sweep ("system alive").
            SoundCue.POWER_ON_FLASH -> {
                t.tone(0, 220, 60.0, 520.0, amp = 0.5, wave = Wave.SAW, atk = 2, rel = 60)
                t.tone(0, 220, 120.0, 1040.0, amp = 0.18, wave = Wave.SINE, atk = 2, rel = 60)
            }
            SoundCue.BOOT_SWEEP -> {
                t.tone(0, 480, 196.0, 880.0, amp = 0.42, wave = Wave.SINE, atk = 8, rel = 90)
                t.tone(0, 480, 98.0, 440.0, amp = 0.20, wave = Wave.SAW, atk = 8, rel = 90)
                t.tone(360, 120, 1320.0, 1320.0, amp = 0.14, wave = Wave.SINE, atk = 6, rel = 80)
            }
            // Keypad / boot-step = tight high relay tick.
            SoundCue.KEY_TICK -> {
                t.tone(0, 18, 2100.0, 1700.0, amp = 0.4, wave = Wave.SQUARE, atk = 1, rel = 10)
                t.tone(0, 10, 140.0, 80.0, amp = 0.25, wave = Wave.NOISE, atk = 0, rel = 8)
            }
            // UI-select = short low clunk.
            SoundCue.UI_CLUNK -> {
                t.tone(0, 70, 180.0, 110.0, amp = 0.4, wave = Wave.SQUARE, atk = 1, rel = 50)
            }
            // Access Denied = harsh low buzz, tremolo'd (shares QUARK's Warn language).
            SoundCue.BUZZ_DENIED -> {
                t.tone(0, 300, 110.0, 96.0, amp = 0.42, wave = Wave.SQUARE, atk = 2, rel = 30, tremoloHz = 22.0)
            }
            // Access Granted = crisp two-note + soft sub.
            SoundCue.CONFIRM_GRANTED -> {
                t.tone(0, 110, 660.0, 660.0, amp = 0.34, wave = Wave.SINE, atk = 3, rel = 30)
                t.tone(110, 150, 990.0, 990.0, amp = 0.34, wave = Wave.SINE, atk = 3, rel = 60)
                t.tone(0, 260, 110.0, 110.0, amp = 0.16, wave = Wave.SINE, atk = 6, rel = 80)
            }
            // Phosphor retune = quick shimmering sweep.
            SoundCue.SWEEP_PHOSPHOR -> {
                t.tone(0, 160, 420.0, 1200.0, amp = 0.30, wave = Wave.SINE, atk = 4, rel = 60)
                t.tone(0, 160, 840.0, 2400.0, amp = 0.10, wave = Wave.SINE, atk = 4, rel = 60)
            }
            SoundCue.STEALTH_DOWN -> t.tone(0, 260, 760.0, 150.0, amp = 0.34, wave = Wave.SINE, atk = 4, rel = 90)
            SoundCue.STEALTH_UP -> t.tone(0, 260, 150.0, 760.0, amp = 0.34, wave = Wave.SINE, atk = 4, rel = 70)
            // Beacon = three short warn-blips.
            SoundCue.BLIP_BEACON -> {
                t.tone(0, 60, 1000.0, 1000.0, amp = 0.34, wave = Wave.SQUARE, atk = 2, rel = 20)
                t.tone(120, 60, 1000.0, 1000.0, amp = 0.34, wave = Wave.SQUARE, atk = 2, rel = 20)
                t.tone(240, 60, 1000.0, 1000.0, amp = 0.34, wave = Wave.SQUARE, atk = 2, rel = 20)
            }
            // Device-secured = a low latch (thunk + click).
            SoundCue.DEVICE_SECURED -> {
                t.tone(0, 110, 200.0, 120.0, amp = 0.40, wave = Wave.SQUARE, atk = 1, rel = 50)
                t.tone(90, 40, 1600.0, 1400.0, amp = 0.26, wave = Wave.SQUARE, atk = 1, rel = 30)
            }
            // PLEASE STANDBY = soft processing pulse.
            SoundCue.STANDBY_PULSE -> {
                t.tone(0, 280, 330.0, 330.0, amp = 0.28, wave = Wave.SINE, atk = 6, rel = 80, tremoloHz = 9.0)
            }
            // QUARK non-verbal chirps — wordless, distinct from her spoken voice.
            SoundCue.CHIRP_SCAN -> t.tone(0, 150, 600.0, 1050.0, amp = 0.30, wave = Wave.SINE, atk = 4, rel = 50)
            SoundCue.CHIRP_HAPPY -> {
                t.tone(0, 90, 880.0, 880.0, amp = 0.30, wave = Wave.SINE, atk = 3, rel = 30)
                t.tone(90, 130, 1320.0, 1320.0, amp = 0.30, wave = Wave.SINE, atk = 3, rel = 50)
                t.tone(150, 90, 1980.0, 1980.0, amp = 0.12, wave = Wave.SINE, atk = 2, rel = 60) // sparkle
            }
            SoundCue.CHIRP_WARN -> {
                t.tone(0, 120, 300.0, 280.0, amp = 0.38, wave = Wave.SQUARE, atk = 2, rel = 30, tremoloHz = 20.0)
                t.tone(130, 120, 240.0, 220.0, amp = 0.38, wave = Wave.SQUARE, atk = 2, rel = 40, tremoloHz = 20.0)
            }
            // APPS page-step click (v5 nav buttons) — a tight mechanical click as the page seats.
            SoundCue.REEL_DETENT -> {
                t.tone(0, 14, 1200.0, 800.0, amp = 0.34, wave = Wave.SQUARE, atk = 1, rel = 10)
                t.tone(0, 10, 130.0, 80.0, amp = 0.18, wave = Wave.NOISE, atk = 0, rel = 6)
            }
            // Legacy token aliases (kept so older emit sites still sound through one bank).
            "SND_POWER_UP_SWEEP" -> return synth(SoundCue.BOOT_SWEEP)
            "SND_SECURING_BEAT" -> return synth(SoundCue.DEVICE_SECURED)
            else -> return null
        }
        return t.toShorts()
    }

    private fun durMsFor(token: String): Int = when (token) {
        SoundCue.BOOT_SWEEP -> 500
        SoundCue.CONFIRM_GRANTED, SoundCue.STANDBY_PULSE -> 300
        SoundCue.BLIP_BEACON, SoundCue.BUZZ_DENIED, SoundCue.STEALTH_DOWN, SoundCue.STEALTH_UP -> 320
        SoundCue.CHIRP_HAPPY, SoundCue.CHIRP_WARN -> 260
        SoundCue.POWER_ON_FLASH, SoundCue.SWEEP_PHOSPHOR, SoundCue.CHIRP_SCAN -> 240
        SoundCue.DEVICE_SECURED -> 160
        SoundCue.KEY_TICK, SoundCue.UI_CLUNK -> 90
        SoundCue.REEL_DETENT -> 14
        else -> 300
    }

    /*
     * ---------- playback ----------
     *
     * REBUILT AT CHECKPOINT BETA. The Director reported the entire sound palette inaudible on the
     * Fold 6 -- "could not hear a sound apart from QUARK" -- which is the most useful shape a report
     * of this kind can have, because QUARK's voice is the one audio path in this OS that is
     * DIFFERENT. Everything else went through the code below; her voice goes through
     * `SherpaKokoroVoiceEngine.playBlocking`, which works on that hardware. So the question was
     * never "does this device make sound", it was "what do those two do differently". Three things,
     * and any one of them is enough to produce silence:
     *
     * 1. **The stream.** `USAGE_ASSISTANCE_SONIFICATION` is the "UI feedback" usage and it routes to
     *    the SYSTEM stream. On One UI the system stream is a separate slider from media, and it is
     *    silenced outright by the platform's own touch-sounds setting -- a setting that has nothing
     *    to do with this app and that the Operator has no reason to associate with it. QUARK asks for
     *    `USAGE_ASSISTANT` and is audible. The palette now asks for the same thing: ONE stream for
     *    the whole unit, on the slider the Operator is already holding down to hear her. That is also
     *    the better fiction -- a field unit has one voice, not a voice and a beeper.
     *
     * 2. **Nothing held the track.** `track` was a local, and after `play()` returned the only thing
     *    referencing it was the JVM's own stack frame, which then went away. A collection during the
     *    fourteen milliseconds of a REEL_DETENT releases the native track underneath the sound. The
     *    marker listener does not help: the track holds the listener, not the other way round.
     *
     * 3. **MODE_STATIC with an undersized buffer.** A static track is created with the buffer it will
     *    play, and the shortest cues here are a few hundred bytes -- below what some devices will
     *    accept. That path ended in `state != STATE_INITIALIZED` and a bare `return`: no log, no
     *    fault, no difference from a cue that played perfectly into a muted stream.
     *
     * So this is now the voice engine's path, deliberately, because that path is PROVEN ON THIS
     * HARDWARE: builder, streaming transfer, a buffer at least as big as the platform minimum, a
     * strong reference for the duration, and a wait for the playback head to actually reach the end
     * before the track is stopped -- `stop()` on a streaming track discards whatever has not been
     * rendered, so returning early truncates the cue to nothing.
     *
     * Every failure path writes [lastFault]. A silent cue must be able to say WHY it was silent;
     * that is the whole lesson of this project's last four hardware passes.
     */
    private fun blast(samples: ShortArray) {
        if (samples.isEmpty()) return

        val minBuf = AudioTrack
            .getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(samples.size * 2)

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        // Same usage QUARK's voice uses, for the reason in the comment above.
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SR)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrElse {
            lastFault = "AUDIOTRACK REFUSED TO BUILD (${it.javaClass.simpleName})"
            return
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            lastFault = "AUDIOTRACK WOULD NOT INITIALISE"
            runCatching { track.release() }
            return
        }

        // The strong reference that was missing. Held until the cue has finished rendering.
        held.add(track)
        try {
            track.play()
            var off = 0
            while (off < samples.size) {
                val n = track.write(samples, off, samples.size - off)
                if (n <= 0) {
                    lastFault = "AUDIOTRACK REFUSED THE BUFFER (write returned $n)"
                    break
                }
                off += n
            }
            // Frames actually rendered, not bytes accepted. Mono, so frames == samples.
            val deadline = System.currentTimeMillis() + (samples.size * 1000L / SR) + DRAIN_GRACE_MS
            while (track.playbackHeadPosition < off && System.currentTimeMillis() < deadline) {
                Thread.sleep(4)
            }
            if (off > 0 && track.playbackHeadPosition <= 0) {
                // Accepted the buffer and rendered nothing. The signature of a muted or unroutable
                // stream, which is precisely the case that used to be indistinguishable from success.
                lastFault = "WROTE $off FRAMES, RENDERED NONE — STREAM MUTED OR UNROUTABLE"
            } else {
                lastFault = null
            }
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
            held.remove(track)
        }
    }

    /**
     * See [blast]. Nothing reads this; existing is its entire job.
     *
     * A SET rather than one field, because cues overlap -- a confirm landing on top of a click is
     * ordinary -- and a single slot would have the second cue evict the first one's only reference,
     * which is the bug this exists to prevent, reintroduced by the fix for it.
     */
    private val held = java.util.Collections.synchronizedSet(mutableSetOf<AudioTrack>())

    // ---------- synthesis primitives ----------
    private enum class Wave { SINE, SQUARE, SAW, NOISE }

    private inner class Track(durMs: Int) {
        val data = DoubleArray((SR.toLong() * durMs / 1000).toInt().coerceAtLeast(1))

        fun tone(
            atMs: Int, durMs: Int, f0: Double, f1: Double,
            amp: Double, wave: Wave, atk: Int, rel: Int, tremoloHz: Double = 0.0
        ) {
            val start = SR * atMs / 1000
            val n = (SR * durMs / 1000).coerceAtLeast(1)
            val atkN = (SR * atk / 1000).coerceAtLeast(1)
            val relN = (SR * rel / 1000).coerceAtLeast(1)
            var phase = 0.0
            for (i in 0 until n) {
                val idx = start + i
                if (idx >= data.size) break
                val frac = if (n > 1) i.toDouble() / (n - 1) else 0.0
                val f = f0 + (f1 - f0) * frac
                phase += 2.0 * PI * f / SR
                val raw = when (wave) {
                    Wave.SINE -> sin(phase)
                    Wave.SQUARE -> if (sin(phase) >= 0.0) 1.0 else -1.0
                    Wave.SAW -> { val p = phase / (2.0 * PI); 2.0 * (p - floor(p + 0.5)) }
                    Wave.NOISE -> Random.nextDouble(-1.0, 1.0)
                }
                var env = when {
                    i < atkN -> i.toDouble() / atkN
                    i > n - relN -> (n - i).toDouble() / relN
                    else -> 1.0
                }.coerceIn(0.0, 1.0)
                if (tremoloHz > 0.0) env *= 0.55 + 0.45 * sin(2.0 * PI * tremoloHz * i / SR)
                data[idx] += raw * amp * env
            }
        }

        fun toShorts(): ShortArray {
            var peak = 0.0
            for (v in data) peak = max(peak, abs(v))
            // Limit if we clipped; never boost a quiet cue louder than authored.
            val gain = if (peak > 0.95) 0.95 / peak else 1.0
            val out = ShortArray(data.size)
            for (i in data.indices) {
                val v = (data[i] * gain).coerceIn(-1.0, 1.0)
                out[i] = (v * 32767.0).toInt().toShort()
            }
            return out
        }
    }

    companion object {
        private const val SR = 22050

        /**
         * Slack on top of a cue's own length before the drain loop gives up.
         *
         * Not tuned to anything: it is a backstop against a device that never reports its playback
         * head moving, and the cost of it being wrong is a thread parked for a fraction of a second
         * on the IO dispatcher.
         */
        private const val DRAIN_GRACE_MS = 400L
    }
}
