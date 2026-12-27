package com.quantumos.shell.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.SystemClock
import com.quantumos.appshell.PhosphorHueRuntime
import com.quantumos.appshell.SettingsStore
import com.quantumos.appshell.SoundRuntime
import com.quantumos.appshell.QuantumStateRuntime
import com.quantumos.appshell.SoundEngine
import com.quantumos.core.BootLifecycleState
import com.quantumos.core.DeploymentRegion
import com.quantumos.core.DistressCheck
import com.quantumos.core.QuantumStateEngine
import com.quantumos.core.QuarkParser
import com.quantumos.core.QuarkReflexPosture
import com.quantumos.core.ScriptedResponse
import com.quantumos.core.SoundCue
import com.quantumos.core.SpokenLines
import com.quantumos.quarkbrain.QuarkBrainProvider
import com.quantumos.quarkbrain.QuarkOnDeviceBrain
import com.quantumos.shell.ai.QuarkVoiceEngine
import com.quantumos.shell.ai.SherpaKokoroVoiceEngine
import com.quantumos.shell.ai.VoiceEngine
import com.quantumos.shell.ai.VoiceReadyState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.quantumos.shell.ai.VoiceModelProvisioner
import java.io.IOException

/*
 * QuantumRuntime — the process-level home of the ONE QuantumStateEngine (M5).
 *
 * Why this exists: the QUARK Assistant View is a separate Activity reached from the floating
 * trigger (M4), while the launcher chrome lives in LauncherActivity. For the four reused rail
 * actions to behave identically to their M3 originals, and for phosphor hue + Stealth to carry over
 * between the two surfaces, BOTH must read and mutate the SAME engine — not a per-Activity copy.
 * So the engine, the scripted-brain parser, the telemetry poll, and the connectivity label all live
 * here on an application-scoped coroutine scope that outlives any single Activity.
 *
 * (Window-level side effects — Stealth's screenBrightness — are still per-window and must be
 * re-applied in each Activity that wants them; see QuarkAssistantActivity. State carries over; the
 * window attribute does not. This is exactly the gap the M5 brief Step 7 flags.)
 */
object QuantumRuntime {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Ship default = DELIBERATE; the persisted Boot Pace (loaded in boot()) overrides this before the
    // cold-boot sequence actually runs. The old hardcoded SNAPPY was a dev-only convenience (M6 Step 2).
    val engine = QuantumStateEngine(appScope)
    val parser = QuarkParser(engine)

    /*
     * Sound now routes through the SHARED `SoundRuntime` in :app-shell rather than a private engine.
     *
     * There were two engines before this: one here and one built by `QuarkProjection`, each with its
     * own AudioTrack and its own idea of stealth. `SoundEngine` was moved to :app-shell in Phase 19
     * precisely so every module could reach one, and the launcher never switched over.
     */

    // UI-only connectivity label (transport type isn't part of core state) — shared so STATUS and
    // the assistant read one source.
    private val _connectivity = MutableStateFlow(ConnectivityInfo())
    val connectivity: StateFlow<ConnectivityInfo> = _connectivity.asStateFlow()

    private var appContext: Context? = null
    private var booted = false
    private var telemetryStarted = false
    private var audioStarted = false

    // QUARK's on-device brain — production default (QUARK Brain Promotion, decision 88). The ONE
    // process-wide instance lives in QuarkBrainProvider (:quark-brain) so :files' AiAssistBridge
    // reads/drives the exact same brain as this launcher's Assistant View, not a private copy.
    // appContext is set by boot() before any Activity can call onDeviceBrain().
    fun onDeviceBrain(): QuarkOnDeviceBrain = QuarkBrainProvider.onDeviceBrain(
        requireNotNull(appContext) { "QuantumRuntime.boot() must be called before onDeviceBrain()" }
    )

    // ── Kill switch (brief §4) ────────────────────────────────────────────────────────────────
    // The old Phase 1 debug toggle, retained as a hidden emergency fallback: forces the free-text
    // loop back onto the Scripted-Line Library even if the on-device brain is loaded and healthy.
    // Not persisted across process death — matches every prior debug-scaffolding toggle in this repo
    // (deliberate: a stuck kill switch should not survive a restart, so a fresh process always tries
    // the real brain again unless the Operator re-engages it).
    /*
     * PERSISTED as of the settings-home round. It was process-only, and because the launcher is the
     * HOME app the process effectively never dies -- so it behaved exactly as though it were
     * persisted, right up until it did not. Same trap as the MANAGE WEIGHTS bug, where a flag was
     * never reset because nothing ever restarted. Loaded in boot(); written on every toggle.
     */
    private val _killSwitchActive = MutableStateFlow(false)
    val killSwitchActive: StateFlow<Boolean> = _killSwitchActive.asStateFlow()

    fun toggleKillSwitch() {
        _killSwitchActive.value = !_killSwitchActive.value
        appContext?.let { SettingsStore.saveKillSwitch(it, _killSwitchActive.value) }
    }

    // ── Questions to QUARK ────────────────────────────────────────────────────────────────────
    /** What the on-device model is thinking about now, or null. It takes one question at a time. */
    private val _openQuestion = MutableStateFlow<String?>(null)
    val openQuestion: StateFlow<String?> = _openQuestion.asStateFlow()

    /**
     * Everything the Operator types to QUARK. Words of danger and plain orders ("beacon off") go to
     * the scripted side, which shows the help line and works the unit; the rest goes to the model.
     * It runs here and not in the screen, so turning the phone loses neither question nor answer.
     * False means she's still busy with the last one, and the text should stay where it is.
     */
    fun ask(input: String): Boolean {
        val brain = onDeviceBrain()
        if (_killSwitchActive.value || !brain.isLoaded || DistressCheck.matches(input) || parser.isCommand(input)) {
            parser.parseInput(input)
            return true
        }
        if (_openQuestion.value != null) return false
        _openQuestion.value = input
        appScope.launch {
            try {
                // SCAN holds for as long as she really thinks.
                engine.dispatchQuarkReflex("ON_DEVICE_SCAN", QuarkReflexPosture.SCAN, "", SoundCue.CHIRP_SCAN)
                val reply = brain.reply(input)
                if (reply.startsWith("[ERR:")) {
                    engine.appendSystemLog("QUARK_BRAIN: $reply")
                    parser.speakOfflineFallback(input)
                } else {
                    engine.quarkSay(
                        trigger = input, isUserInput = true,
                        response = ScriptedResponse(
                            intent = "ON_DEVICE", posture = QuarkReflexPosture.IDLE, text = reply, audio = null
                        )
                    )
                }
            } finally {
                _openQuestion.value = null
            }
        }
        return true
    }

    // ── Voice (QUARK Brain Promotion §4 — production default; Phase 2a/2b built + hardware-confirmed
    // this pipeline already) ──────────────────────────────────────────────────────────────────
    // voiceEnabled now defaults ON — voice fires on real replies same as text, gated only by Stealth
    // (decision 38) and the kill switch's own scripted-only fallback still gets spoken too (the
    // rollback path shouldn't also go mute). The engine is built eagerly at boot() (initVoiceIfEnabled)
    // rather than waiting for a manual toggle.
    private val _voiceEnabled = MutableStateFlow(true)
    val voiceEnabled: StateFlow<Boolean> = _voiceEnabled.asStateFlow()

    private var _voiceEngine: VoiceEngine? = null
    private var voiceObserverStarted = false

    // Which voice identity to build. QUARK_H2 is her locked, Fold-6-confirmed custom voice (Phase 2b
    // "VOICE LOCKED", closed 2026-07-04) — now the production default. PLACEHOLDER (Android TTS) is
    // the automatic fallback whenever QUARK-H2 is absent, held or fails to start, so the voice loop
    // never goes mute either way.
    enum class VoiceIdentity { PLACEHOLDER, QUARK_H2 }
    private val _voiceIdentity = MutableStateFlow(VoiceIdentity.QUARK_H2)
    val voiceIdentity: StateFlow<VoiceIdentity> = _voiceIdentity.asStateFlow()

    /** Select the voice identity and rebuild the engine so the change takes effect immediately. */
    fun setVoiceIdentity(identity: VoiceIdentity) {
        if (_voiceIdentity.value == identity) return
        _voiceIdentity.value = identity
        appContext?.let { SettingsStore.saveVoiceIsH2(it, identity == VoiceIdentity.QUARK_H2) }
        rebuildVoiceEngine()
    }

    /*
     * Live one-line readout of the voice backend, for QUARK's panel and STATUS: which engine speaks
     * right now, and behind " // " why it isn't QUARK-H2 when it should be. The MODEL row beside it
     * reads files on disk, so it can say READY while nothing speaks.
     */
    private val _voiceDiagnostic = MutableStateFlow("NO ENGINE")
    val voiceDiagnostic: StateFlow<String> = _voiceDiagnostic.asStateFlow()
    private var voiceDiagnosticJob: Job? = null

    /** The last start of QUARK-H2 ended the app, so it waits for the Operator ([retryVoice]). */
    private val _voiceHeld = MutableStateFlow(false)
    val voiceHeld: StateFlow<Boolean> = _voiceHeld.asStateFlow()

    /** Build the engine for the current identity, or the placeholder with the reason it had to be. */
    private fun startVoiceEngine(ctx: Context) {
        voiceDiagnosticJob?.cancel()   // first, or the old engine's shutdown would read as a fault
        _voiceEngine?.shutdown()
        val wantsH2 = _voiceIdentity.value == VoiceIdentity.QUARK_H2
        val held = wantsH2 && VoiceModelProvisioner.guard(ctx).held
        _voiceHeld.value = held
        val missing = if (wantsH2 && !held) VoiceModelProvisioner.status(ctx).missing else emptyList()
        when {
            !wantsH2 -> speakWith(QuarkVoiceEngine(ctx))
            held -> speakWithPlaceholder(ctx, "VOICE HELD // LAST START STOPPED THE APP")
            missing.isNotEmpty() ->
                speakWithPlaceholder(ctx, "QUARK-H2 ABSENT // MISSING ${missing.take(3).joinToString(" ")}")
            else -> speakWith(SherpaKokoroVoiceEngine(ctx)) { fault ->
                // Files that look right and still don't start. She keeps a voice, and says which.
                engine.appendSystemLog("VOICE: QUARK-H2 DOWN // $fault")
                _voiceEngine?.shutdown()
                _voiceHeld.value = VoiceModelProvisioner.guard(ctx).held
                speakWithPlaceholder(ctx, "QUARK-H2 DOWN // $fault")
            }
        }
    }

    private fun speakWithPlaceholder(ctx: Context, reason: String) = speakWith(QuarkVoiceEngine(ctx), reason)

    private fun speakWith(ve: VoiceEngine, note: String = "", onDown: ((fault: String) -> Unit)? = null) {
        voiceDiagnosticJob?.cancel()
        _voiceEngine = ve
        val tail = if (note.isEmpty()) "" else " // $note"
        voiceDiagnosticJob = appScope.launch {
            ve.readyState.collect { st ->
                val fault = ve.lastFault.ifBlank { "NO REASON REPORTED" }
                _voiceDiagnostic.value = when (st) {
                    VoiceReadyState.READY -> "${ve.engineLabel} · READY$tail"
                    VoiceReadyState.INITIALIZING -> "${ve.engineLabel} · LOADING$tail"
                    VoiceReadyState.UNAVAILABLE -> "${ve.engineLabel} · DOWN // $fault$tail"
                }
                if (st == VoiceReadyState.UNAVAILABLE && onDown != null) {
                    // From a new coroutine: the replacement cancels this one.
                    appScope.launch { if (_voiceEngine === ve) onDown(fault) }
                }
            }
        }
    }

    /**
     * Rebuild the voice engine after a change (identity flip, model just imported, RETRY). It loads
     * right away, whether or not voice is switched on, so that the cost is paid before the first
     * line and not at it. The observer, which makes speech audible, starts only with voice on.
     */
    fun rebuildVoiceEngine() {
        val ctx = appContext ?: return
        startVoiceEngine(ctx)
        if (_voiceEnabled.value) startVoiceObserver()
    }

    /** The Operator's word to try a held voice again. */
    fun retryVoice() {
        val ctx = appContext ?: return
        VoiceModelProvisioner.guard(ctx).release()
        rebuildVoiceEngine()
    }

    // Status line for the QUARK-H2 model import. Empty when idle.
    private val _voiceModelStatus = MutableStateFlow("")
    val voiceModelStatus: StateFlow<String> = _voiceModelStatus.asStateFlow()
    private var voiceImport: Job? = null

    /**
     * Import a sherpa Kokoro model tarball (`*.tar.bz2`) the Operator picked, on IO, and rebuild the
     * engine so QUARK-H2 goes live. A failure is named in [voiceModelStatus] and leaves the voice
     * that was there. See VoiceModelProvisioner / voice/quark-phase2b/HANDOFF.md.
     */
    fun importVoiceModel(context: Context, uri: Uri) {
        if (voiceImport?.isActive == true) return
        val ctx = context.applicationContext
        voiceImport = appScope.launch {
            _voiceModelStatus.value = "EXTRACTING // PLEASE STANDBY"
            val failure = withContext(Dispatchers.IO) {
                runCatching {
                    val file = ctx.contentResolver.openInputStream(uri) ?: throw IOException("FILE DID NOT OPEN")
                    file.use { VoiceModelProvisioner.importModelTarBz2(ctx, it) }
                }.exceptionOrNull()
            }
            if (failure == null) {
                _voiceModelStatus.value = "MODEL READY"
                VoiceModelProvisioner.guard(ctx).release()   // new files deserve a new try
                rebuildVoiceEngine()
            } else {
                _voiceModelStatus.value = "IMPORT FAILED // ${VoiceModelProvisioner.reason(failure)}"
                engine.appendSystemLog("VOICE: ${_voiceModelStatus.value}")
            }
        }
    }

    fun toggleVoice() {
        _voiceEnabled.value = !_voiceEnabled.value
        appContext?.let { SettingsStore.saveVoiceEnabled(it, _voiceEnabled.value) }
        if (_voiceEnabled.value) ensureVoiceEngineRunning()
    }

    // Build the engine (if needed) and start the observer — shared by toggleVoice()'s enable branch
    // and boot()'s eager init now that voice defaults ON. The engine may already exist —
    // rebuildVoiceEngine() (identity pick, model import) builds+warms eagerly regardless of this
    // call, precisely so the load cost is paid before this moment rather than here. Build only if
    // nothing exists yet; always (re)start the observer — it's idempotent, guarded by
    // voiceObserverStarted.
    private fun ensureVoiceEngineRunning() {
        val ctx = requireNotNull(appContext) { "QuantumRuntime.boot() must be called first" }
        if (_voiceEngine == null) startVoiceEngine(ctx)
        startVoiceObserver()
    }

    /*
     * Stop any in-flight TTS utterance without settling posture. Call on Activity close so
     * a mid-sentence STOW doesn't leave orphaned audio after the view is gone. The voice
     * observer remains live; the next spoken line will start fresh.
     */
    fun stopCurrentSpeech() {
        _voiceEngine?.stop()
        // Clear the flag here too: a stopped utterance never reaches its onDone, and QUARK's avatar
        // would otherwise keep her emitter burning for a voice that is no longer speaking.
        engine.setSpeaking(false)
    }

    /*
     * Observe the conversation log and speak each new entry once it settles into its result
     * posture. Sequences after the non-verbal chirp (≈280 ms gap) so they never overlap.
     * Respects both the voice sub-toggle and the Stealth mute gate (decision 38). On completion,
     * dispatches IDLE so the reactive presence returns to rest — matching the brief's rule that
     * audio finishes → settle back to Idle.
     *
     * Safety: crisis entries (showCrisisResource == true) are never spoken — the resource line is
     * plain UI text shown beneath QUARK's words, and speaking it would undermine its careful tone.
     */
    private fun startVoiceObserver() {
        if (voiceObserverStarted) return
        voiceObserverStarted = true
        appScope.launch {
            // By number, not by the log's size, which stops growing at its cap.
            var spoken = engine.conversationLog.value.lastOrNull()?.seq ?: 0L   // skip what's already there
            engine.conversationLog.collect { log ->
                val entry = SpokenLines.next(log, spoken)       // null for a crisis reply: never spoken
                spoken = log.lastOrNull()?.seq ?: spoken
                if (entry == null) return@collect
                if (!_voiceEnabled.value) return@collect        // sub-toggle gate
                if (engine.masterState.value.environment.isStealthMode) return@collect  // Stealth

                // Brief gap to let the non-verbal chirp finish before speech begins (decision 45).
                delay(280)

                // Every line now reports WHICH engine took it and, if it went quiet, WHY. The Fold 6
                // report this closes ("heard her real voice exactly once, then nothing") was not
                // diagnosable from the old log line: it printed only timings, only on the paths that
                // reached onDone, and never named the backend — so a silent H2, a silent-and-absent
                // engine, and a healthy fall-back to Android TTS all looked identical in the LOG.
                val ve = _voiceEngine
                if (ve == null) {
                    engine.appendSystemLog("VOICE: NO ENGINE // LINE DROPPED")
                    return@collect
                }
                val label = ve.engineLabel
                if (!ve.isReady) {
                    // The mute path. Report it and settle posture by hand — speak() would settle it
                    // via onDone, but would tell us nothing on the way past.
                    engine.appendSystemLog(
                        "VOICE: $label UNAVAILABLE // ${ve.lastFault.ifBlank { ve.readyState.value.name }}"
                    )
                    engine.setSpeaking(false)
                    engine.dispatchQuarkReflex("VOICE_DONE", QuarkReflexPosture.IDLE, "", null)
                    return@collect
                }

                val callTime = System.currentTimeMillis()
                var audioStartTime = 0L
                ve.speak(
                    text = entry.line,
                    onStart = { t ->
                        audioStartTime = t
                        // B4: the one place that actually knows QUARK is speaking. Docked surfaces
                        // read it through QuantumStateRuntime -- her avatar drives the projection
                        // emitter's cadence from it.
                        engine.setSpeaking(true)
                    },
                    onDone = {
                        engine.setSpeaking(false)
                        // Report latency to the LOG channel so the Director can read it.
                        val startLatencyMs = if (audioStartTime > 0) audioStartTime - callTime else -1
                        val playbackMs = System.currentTimeMillis() -
                            (if (audioStartTime > 0) audioStartTime else callTime)
                        // audioStartTime == 0 means onStart never fired — synthesis or playback died
                        // before a single sample reached the speaker. That is the exact silent case,
                        // and the engine's own fault string is the only thing that can name it.
                        val silent = audioStartTime == 0L
                        val fault = ve.lastFault
                        engine.appendSystemLog(
                            if (silent) "VOICE: $label SILENT // ${fault.ifBlank { "NO AUDIO, NO FAULT REPORTED" }}"
                            else "VOICE: $label · TTS_START ${startLatencyMs}ms · PLAYBACK ${playbackMs}ms" +
                                ve.lastLevelInfo.let { if (it.isNotBlank()) " · $it" else "" } +
                                if (fault.isNotBlank()) " · LAST FAULT: $fault" else ""
                        )
                        // Settle the reactive presence back to Idle once audio finishes.
                        engine.dispatchQuarkReflex("VOICE_DONE", QuarkReflexPosture.IDLE, "", null)
                    }
                )
            }
        }
    }
    // ──────────────────────────────────────────────────────────────────────────────────────────

    fun boot(context: Context) {
        appContext = context.applicationContext
        if (booted) return
        booted = true

        // Apply persisted settings BEFORE the cold-boot sequence so the chosen pace takes effect this
        // boot, the region is right from the first frame (M6 Step 0/2), and the phosphor hue reads
        // from PhosphorHueRuntime's durable-backed value (Core Apps Polish Pass, Item 2) instead of
        // always booting green.
        appContext?.let { ctx ->
            engine.setBootPace(SettingsStore.loadBootPace(ctx))
            engine.setDeploymentRegion(SettingsStore.loadRegion(ctx))
            // QUARK's three, loaded before anything reads them. The voice engine is built later in
            // this same method (initVoiceIfEnabled), so setting the identity here costs no rebuild.
            _killSwitchActive.value = SettingsStore.loadKillSwitch(ctx)
            _voiceEnabled.value = SettingsStore.loadVoiceEnabled(ctx)
            _voiceIdentity.value =
                if (SettingsStore.loadVoiceIsH2(ctx)) VoiceIdentity.QUARK_H2 else VoiceIdentity.PLACEHOLDER
            PhosphorHueRuntime.init(ctx)
            // Loads the persisted CUES preference. Sound is otherwise on by default, so this only
            // matters for an Operator who has turned it off -- and for them it matters a lot.
            SoundRuntime.init(ctx)
            // B4: hand the one engine to the shared seam so DOCKED modules can read and drive real
            // state. Same shape, and the same reason, as PhosphorHueRuntime directly above.
            QuantumStateRuntime.publish(engine)
            engine.updateEnvironmentProfile { it.copy(activeHue = PhosphorHueRuntime.activeHue.value) }
        }
        startPhosphorHueObserver()
        BeaconTorch(context, engine.beacon).start()

        startAudioPlayback()

        // Voice now defaults ON (QUARK Brain Promotion §4) — build + warm the engine here rather than
        // waiting for a manual toggle, same "pay the cold cost early" reasoning rebuildVoiceEngine()
        // already documents for the identity-pick path.
        if (_voiceEnabled.value) ensureVoiceEngineRunning()

        // Speak the §6 canon online line the moment cold boot reaches QUARK_ONLINE (live slots). Launch
        // the watcher BEFORE executeColdBootSequence so it can't miss the transient state.
        appScope.launch {
            engine.masterState.first { it.bootLifecycle == BootLifecycleState.QUARK_ONLINE }
            parser.speakOnline()
        }

        engine.executeColdBootSequence()
    }

    // Collect the engine's audio-cue stream and synthesise each token (gated by Stealth). Idempotent.
    private fun startAudioPlayback() {
        if (audioStarted) return
        audioStarted = true
        appScope.launch {
            // The engine's own cue stream (boot ceremony, stealth transitions, phosphor sweeps)
            // goes through the same shared runtime as every UI click, so there is one gate and one
            // AudioTrack rather than a separate path for state-driven sound.
            engine.audioCueStream.collect { token -> SoundRuntime.play(token) }
        }
    }

    // Direct cue for pure-UI feedback (keypad tick, select clunk) — still routed through the same
    // Stealth gate as the stream so muting stays consistent. Optional gain (0..1): the gear-reel's
    // detent click is the first caller to use it (Launcher Restructure Phase 2 ratchet feel).
    fun playCue(token: String, gain: Float = 1f) = SoundRuntime.play(token, gain)

    // ---------- M3/M6 phosphor — cycle (Vitality panel's quick action) + persist in one place ----------
    // CONFIG and every docked module read/write PhosphorHueRuntime, the one process-wide live source
    // of truth (Core Apps Polish Pass, Item 2) — this just applies the SAME cycle to the engine (so
    // the sweep cue + LOG line still fire, exactly as before) and mirrors the result back into
    // PhosphorHueRuntime so any docked module on screen recolors immediately, no restart.
    fun cyclePhosphorHue() {
        engine.cyclePhosphorHue()
        appContext?.let { PhosphorHueRuntime.setHue(it, engine.masterState.value.environment.activeHue) }
    }

    private var phosphorObserverStarted = false

    /*
     * The phosphor bridge is BIDIRECTIONAL, and it has to be. Two observers, guarded so they can
     * never ping-pong:
     *
     *  PhosphorHueRuntime -> engine: a hue change made from CONFIG or any docked module (none of
     *    which can reach this live engine directly — see resyncPersistedSettings's note on the
     *    circular-dependency constraint) recolors the launcher + QUARK immediately, not just on the
     *    next ON_RESUME.
     *
     *  engine -> PhosphorHueRuntime: the fix for the Fold 6 finding that QUARK's own PHOSPHOR rail
     *    button recolored QUARK and the launcher but NOT the docked modules. QuarkParser lives in
     *    :core, which is deliberately Android-free and so cannot touch PhosphorHueRuntime (it needs
     *    a Context for the durable store) — so railCyclePhosphor() and QUARK's spoken/typed hue
     *    commands ("go amber") all mutate the engine directly, and every one of them used to dead-end
     *    there. cyclePhosphorHue() below is the ONLY path that mirrored outward by hand, which is
     *    exactly why the Vitality panel worked and QUARK did not. Observing the engine instead of
     *    patching each call site catches all four bypasses at once — and any future one — and gets
     *    QUARK-set hues persisted to SettingsStore as a side effect (they previously died on restart).
     *
     * No loop: setHue() early-returns when the value is unchanged, and the inbound collector guards
     * on the engine's current value, so each direction stops dead the moment the two agree.
     */
    private fun startPhosphorHueObserver() {
        if (phosphorObserverStarted) return
        phosphorObserverStarted = true
        appScope.launch {
            PhosphorHueRuntime.activeHue.collect { hue ->
                if (engine.masterState.value.environment.activeHue != hue) {
                    engine.updateEnvironmentProfile { it.copy(activeHue = hue) }
                }
            }
        }
        appScope.launch {
            engine.masterState
                .map { it.environment.activeHue }
                .distinctUntilChanged()
                .collect { hue -> appContext?.let { PhosphorHueRuntime.setHue(it, hue) } }
        }
    }

    /*
     * CONFIG is a docked library module and cannot reach this live engine directly (it would be a
     * circular dependency — :app depends on :config to launch it) — see the App Shell Integration
     * BUILD_LOG note on AiAssistBridge for the same constraint. So CONFIG writes region/boot-pace
     * straight to the shared SettingsStore, and the launcher re-reads it here on ON_RESUME (the same
     * "granted outside the app, re-detected on return" pattern as the M4 overlay permission), applying
     * anything CONFIG changed to the live engine — including firing QUARK's existing region-switch
     * acknowledgement line so a CONFIG-driven region change still speaks and logs exactly like the old
     * STATUS-row toggle did.
     *
     * Phosphor hue is NOT resynced here anymore (Core Apps Polish Pass, Item 2): PhosphorHueRuntime's
     * observer (startPhosphorHueObserver, above) keeps the engine in live sync continuously, not just
     * on ON_RESUME — the fix for the exact "changing hue anywhere" gap this pass closes.
     */
    fun resyncPersistedSettings() {
        val ctx = appContext ?: return
        val persistedRegion: DeploymentRegion = SettingsStore.loadRegion(ctx)
        if (persistedRegion != engine.masterState.value.deploymentRegion) {
            engine.setDeploymentRegion(persistedRegion)
            parser.speakRegionSwitched(persistedRegion)
        }
        val persistedPace = SettingsStore.loadBootPace(ctx)
        if (persistedPace != engine.masterState.value.bootPace) {
            engine.setBootPace(persistedPace)   // takes effect next cold boot; harmless to set now
        }

        /*
         * QUARK's three settings, added when CONFIG became the real settings home.
         *
         * They have to resync for the same reason region and boot pace do: CONFIG is a separate
         * Activity writing the durable store, and this process outlives every visit to it. Without
         * this, changing the voice in CONFIG would take effect only after a cold boot that, on the
         * HOME app, never comes.
         *
         * Each is guarded on being different so a resume with nothing changed rebuilds nothing --
         * `setVoiceIdentity` tears down and rebuilds the speech engine, which is not free.
         */
        val persistedKill = SettingsStore.loadKillSwitch(ctx)
        if (persistedKill != _killSwitchActive.value) _killSwitchActive.value = persistedKill

        val persistedVoice = SettingsStore.loadVoiceEnabled(ctx)
        if (persistedVoice != _voiceEnabled.value) {
            _voiceEnabled.value = persistedVoice
            if (persistedVoice) ensureVoiceEngineRunning()
        }

        val persistedH2 = SettingsStore.loadVoiceIsH2(ctx)
        setVoiceIdentity(if (persistedH2) VoiceIdentity.QUARK_H2 else VoiceIdentity.PLACEHOLDER)
    }

    /*
     * Real telemetry poll (moved here from the ViewModel at M5 so it keeps feeding the shared engine
     * regardless of which Activity is foreground). One loop on the app scope, NOT a per-recomposition
     * read; feeds the existing engine.incomingTelemetryUpdate(...) seam so readiness stays one source
     * of truth, with the UI-only transport label riding alongside.
     */
    fun startTelemetry(context: Context) {
        if (telemetryStarted) return
        telemetryStarted = true
        val appContext = context.applicationContext
        appScope.launch {
            while (isActive) {
                val battery = readBattery(appContext)
                val conn = readConnectivity(appContext)
                val uptimeMs = SystemClock.elapsedRealtime()
                val signal = signalTier(conn)
                engine.incomingTelemetryUpdate(
                    battery.percent, battery.charging, uptimeMs, signal, battery.tempCelsius
                )
                _connectivity.value = conn
                delay(3000L) // functional reactive state, not an animation loop
            }
        }
    }

    private data class BatteryReading(val percent: Int, val charging: Boolean, val tempCelsius: Float)

    private fun readBattery(context: Context): BatteryReading {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else 0
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val rawTemp = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val tempCelsius = if (rawTemp > 0) rawTemp / 10f else 25.0f
        return BatteryReading(percent, charging, tempCelsius)
    }

    private fun readConnectivity(context: Context): ConnectivityInfo {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return ConnectivityInfo(false, "OFFLINE")
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            ?: return ConnectivityInfo(false, "OFFLINE")
        val online = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "UNKNOWN"
        }
        return if (online) ConnectivityInfo(true, transport) else ConnectivityInfo(false, "OFFLINE")
    }

    private fun signalTier(conn: ConnectivityInfo): Int = when {
        !conn.connected -> 0
        conn.transport == "WI-FI" || conn.transport == "ETHERNET" -> 4
        conn.transport == "CELLULAR" || conn.transport == "VPN" -> 2
        else -> 1
    }
}
