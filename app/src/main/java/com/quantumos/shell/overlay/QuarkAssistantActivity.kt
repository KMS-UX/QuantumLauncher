package com.quantumos.shell.overlay

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import com.quantumos.appshell.engageFieldUnitDisplay
import com.quantumos.appshell.hideSystemBars
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.quantumos.core.QuarkReflexPosture
import com.quantumos.shell.ai.VoiceModelProvisioner
import com.quantumos.quarkavatar.ui.QuarkProjection
import com.quantumos.core.SoundCue
import com.quantumos.quarkbrain.BrainReadyState
import com.quantumos.quarkbrain.QuarkModel
import com.quantumos.quarkbrain.QuarkModelCatalog
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Glyph
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.PleaseStandbyCard
import com.quantumos.appshell.QuantumIcon
import com.quantumos.appshell.crtShader
import com.quantumos.shell.ui.QuantumRuntime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.quantumos.appshell.GlyphLabel
import com.quantumos.appshell.SegmentedGauge
import com.quantumos.appshell.rememberFoldState
import com.quantumos.appshell.avoidHinge
import com.quantumos.appshell.rememberPaneSplit
import com.quantumos.appshell.primaryPane
import com.quantumos.appshell.secondaryPane

/*
 * QuantumOS — QUARK Assistant View. Full-screen phosphor surface: a large central reactive presence
 * (the four locked states), a one-line state caption, a scrolling conversation log, the six-action
 * command rail, and free-text entry.
 *
 * QUARK Brain Promotion (decision 88): free-text conversation now routes to the real on-device brain
 * (QuarkOnDeviceBrain, :quark-brain) by default — production path, no debug flag required. The
 * six-action command rail stays on the Scripted-Line Library (deterministic device actions, out of
 * this brief's scope). The old Phase 1 debug toggle survives as a hidden kill switch
 * (QuantumRuntime.killSwitchActive, still triple-tap the title to reach) that forces free-text back
 * onto the scripted brain — the zero-risk rollback path (brief §4). Every scripted line still comes
 * from the banked ScriptedLineLibrary via the shared QuarkParser — never invented here.
 *
 * Shared state (M5): this Activity reads and mutates the SAME QuantumStateEngine as the launcher
 * (QuantumRuntime), so phosphor hue + Stealth carry over and the four reused rail actions behave
 * exactly as their M3 originals. Stealth's window brightness is per-window, so it is re-applied here
 * in this Activity's window (brief Step 7).
 */
class QuarkAssistantActivity : ComponentActivity() {

    // Stealth dim target for THIS window — same value the launcher uses (keep them in step).
    private val stealthBrightness = 0.04f

    override fun onWindowFocusChanged(hasFocus: Boolean) {

        super.onWindowFocusChanged(hasFocus)

        // A transient reveal, a fold/unfold or coming back from another app all leave

        // the system bars showing. Re-hide whenever this window is the one in front.

        if (hasFocus) hideSystemBars()

    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engageFieldUnitDisplay()

        val engine = QuantumRuntime.engine
        val parser = QuantumRuntime.parser
        // Make sure the shared engine is alive even if the assistant is the first surface reached.
        QuantumRuntime.boot(this)
        QuantumRuntime.startTelemetry(this)

        val font = Fonts.ChakraPetch    // M6 Step 1: real bundled face (shared with the launcher)

        setContent {
            val state by engine.masterState.collectAsState()
            val convo by engine.conversationLog.collectAsState()
            val color = Phosphor.bright(state.environment.activeHue)
            val dimColor = Phosphor.dim(state.environment.activeHue)
            val brain = state.quarkBrain
            val scope = rememberCoroutineScope()

            // Step 7 — re-apply Stealth's window-level dim in THIS window.
            LaunchedEffect(state.environment.isStealthMode) {
                window.attributes = window.attributes.apply {
                    screenBrightness = if (state.environment.isStealthMode) stealthBrightness
                    else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
            }

            // Resync CONFIG's persisted phosphor/region/boot-pace on resume (SIGNAL + CONFIG Task
            // Brief §3) — the floating QUARK trigger can open this Activity directly from CONFIG
            // without ever passing back through LauncherActivity's own resume, so this Activity needs
            // the same resync hook rather than relying solely on the launcher's.
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) QuantumRuntime.resyncPersistedSettings()
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            // The open beat: brief PLEASE STANDBY → "assistant opened" line (Scan → Idle). Fires once.
            // Saved, so turning the phone doesn't open her a second time.
            var standby by rememberSaveable { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                if (!standby) return@LaunchedEffect
                delay(650)
                standby = false
                parser.speakOpened()
            }

            // ── Diagnostics reveal + kill switch (brief §4) ───────────────────────────
            // Triple-tap the "QUARK" title to reveal the hidden diagnostics panel (brain/voice status,
            // the kill switch, voice-identity + model-import controls) — same gesture as the old Phase
            // 1 debug toggle, but it no longer GATES reaching the real brain: the brain is the default
            // production path now. What the panel exposes is `killSwitchActive`, the rollback flag
            // that forces free-text back onto the Scripted-Line Library. rememberSaveable so the panel
            // survives orientation changes; does NOT survive process death (intentional, matches every
            // prior debug-scaffolding toggle in this repo).
            // W3 (Phase 22): QUARK's own settings panel. This used to be `diagnosticsOpen`, reached
            // by TRIPLE-TAPPING the title and described in this file as "visible only if you know to
            // look". That was right for engineering scaffolding and wrong for the only route the
            // Operator has to her voice and her weights, so it is a visible control now.
            var quarkConfigOpen by rememberSaveable { mutableStateOf(false) }
            // Lets the acquisition panel be reopened AFTER the brain has loaded. Before this it was
            // shown only while `!brainLoaded`, so once she was online there was no way back to it --
            // no re-import, no way to see what was on the device.
            var forceAcquisition by rememberSaveable { mutableStateOf(false) }
            // HOLSTER (Director, Fold 6 pass): stow the conversation, the rail and the panels so
            // QUARK is unobstructed. She fills the surface now, and there was no way to actually
            // LOOK at her -- the content sat over her from the chest down at all times.
            var holstered by rememberSaveable { mutableStateOf(false) }
            val killSwitchActive by QuantumRuntime.killSwitchActive.collectAsState()

            // Brain state — always subscribed (collectAsState can't be called conditionally).
            // onDeviceBrain() resolves the ONE shared QuarkBrainProvider instance; the model itself
            // isn't loaded until it's present on disk and the auto-load below fires, or the Operator
            // taps ACQUIRE/PICK FILE/IMPORT FILE in the acquisition panel.
            // One read of the platform's fold posture for this whole surface.
            val fold by rememberFoldState()

            val onDeviceBrain = QuantumRuntime.onDeviceBrain()
            val brainReadyState by onDeviceBrain.state.collectAsState()
            val brainLoaded = brainReadyState is BrainReadyState.Loaded
            val activeModel by onDeviceBrain.activeModel.collectAsState()
            val installedModels by onDeviceBrain.installed.collectAsState()
            val customLabel by onDeviceBrain.customLabel.collectAsState()

            // File picker — lets the Operator select a model from any location on the device
            // (Downloads, Files app, etc.) without needing adb or a computer.
            //
            // The slot the picker is filling. The picker is launched from a per-slot row now, and the
            // result callback cannot see which row was tapped, so the target is parked here first.
            var importTarget by remember { mutableStateOf(QuarkModelCatalog.default) }
            val pickFileLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri: Uri? -> uri?.let { onDeviceBrain.importFromUri(it, importTarget) } }

            // Voice identity + QUARK-H2 model import — engineering controls, reachable via the same
            // hidden diagnostics panel regardless of kill-switch state (voice and the brain are
            // independent rollback concerns; see BUILD_LOG). The custom voice runs on sherpa-onnx;
            // picking the sherpa Kokoro model tarball extracts it and flips H2 live.
            val voiceId by QuantumRuntime.voiceIdentity.collectAsState()
            val voiceModelStatus by QuantumRuntime.voiceModelStatus.collectAsState()
            // The live backend readout (engine identity + why it is down). See
            // QuantumRuntime.voiceDiagnostic for why MODEL below is not sufficient on its own.
            val voiceDiagnostic by QuantumRuntime.voiceDiagnostic.collectAsState()
            val voiceHeld by QuantumRuntime.voiceHeld.collectAsState()
            val openQuestion by QuantumRuntime.openQuestion.collectAsState()
            val ctx = LocalContext.current
            val voiceModelLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri: Uri? -> uri?.let { QuantumRuntime.importVoiceModel(ctx, it) } }

            // Auto-load once, on first reaching this view, whenever the weights are already on disk —
            // this is the production default now, not gated behind opening the diagnostics panel.
            LaunchedEffect(Unit) {
                if (onDeviceBrain.isPresent && !onDeviceBrain.isLoaded) {
                    onDeviceBrain.loadModel()
                }
            }
            // Close a force-opened weights panel once the brain actually comes up, so a successful
            // re-import returns the Operator to the conversation instead of leaving them on the
            // panel wondering whether it took. Keyed on brainLoaded, so opening MANAGE WEIGHTS while
            // she is ALREADY loaded does not immediately slam it shut -- the key has not changed.
            LaunchedEffect(brainLoaded) { if (brainLoaded) forceAcquisition = false }

            // Auto-load after a successful download or import.
            LaunchedEffect(brainReadyState) {
                if (brainReadyState is BrainReadyState.Present) {
                    onDeviceBrain.loadModel()
                }
            }
            // ─────────────────────────────────────────────────────────────────────────

            // Voice defaults ON in production (QuantumRuntime); this sub-toggle stays reachable in
            // the diagnostics panel as an engineering control.
            val voiceOn by QuantumRuntime.voiceEnabled.collectAsState()

            // Fold 6 pass: "voice model for QUARK did not work (placeholder worked)". The sherpa
            // native libraries ARE in the APK for arm64, so the overwhelmingly likely cause is that
            // the Kokoro model was never imported -- it is deliberately not bundled, and until the
            // QUARK panel existed its import control was behind a triple-tap nobody would find.
            //
            // Selecting QUARK-H2 with no model silently falls back to the placeholder, which is
            // exactly what "it didn't work" looks like from outside. So the panel now REPORTS it:
            // recomputed whenever an import changes `voiceModelStatus`.
            val voiceModel = remember(voiceModelStatus) { VoiceModelProvisioner.status(ctx) }

            val close: () -> Unit = {
                QuantumRuntime.stopCurrentSpeech()   // stop any in-flight TTS before leaving
                parser.speakStowed()
                finish()
            }
            BackHandler(enabled = true) { close() }

            Box(
                Modifier
                    .fillMaxSize()
                    .background(Phosphor.Crt)
                    .crtShader()
            ) {
                if (standby) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        PleaseStandbyCard(subline = "ROUTING TO QUARK…", color = color, dimColor = dimColor, font = font)
                    }
                } else {
                    // W2 (Phase 22) — QUARK herself, filling the surface, with the conversation and
                    // the command rail drawn OVER her lower frame.
                    //
                    // This replaces a 132dp ring-and-iris mark that had stood in for her since M5.
                    // The avatar track spent Phases 15-21 building this presentation and it was
                    // reachable only through a dev row in CONFIG; the floating trigger opens THIS
                    // screen, so putting her here is what makes the trigger summon QUARK rather than
                    // summon a menu with a logo on it.
                    //
                    // It takes no state: posture, speaking and stealth come from the same engine
                    // this screen already reads (B4), so the two cannot disagree.
                    /*
                     * Hinge awareness (Fold 6 round 6). She is centred and fills the surface, which
                     * on the inner display put her face across the fold -- flagged since Phase 26
                     * and unfixable until now, because a hinge is a POSITION and every adaptive pass
                     * before this one only measured SIZE.
                     *
                     * `avoidHinge` slides her into the larger pane rather than narrowing her: she is
                     * a fixed-aspect projection plate, so shrinking her pane would scale her down,
                     * whereas moving her keeps her at full size and merely off-centre -- and the
                     * housing she projects from is already asymmetric by design.
                     *
                     * A no-op unless the fold is actually SEPARATING, so a fully-open Fold 6 (which
                     * still reports a hinge) and every non-folding device are untouched.
                     */
                    /*
                     * TWO-PANE REFLOW (Director's next build, chosen several rounds ago and
                     * deferred so hinge awareness could be tested on its own).
                     *
                     * QUARK is the flagship case because she is the surface the single-pane layout
                     * costs the most: the conversation is drawn OVER her and held clear of her face
                     * by PRESENCE_HEADROOM, a 300dp spacer that exists only because there is nowhere
                     * else for the text to go. On a wide surface there is somewhere else. She takes
                     * one pane at full size, the conversation takes the other, and the spacer --
                     * along with the scrim that kept text legible on top of her -- is simply not
                     * needed, so neither is emitted.
                     *
                     * Everything about the compact layout is untouched: `paneSplit` returns SINGLE
                     * for the cover screen and every phone, and this whole branch reduces to exactly
                     * the code that passed on hardware.
                     *
                     * HOLSTERED COLLAPSES TO ONE PANE ON PURPOSE. Holstered there is no conversation
                     * to give a pane to, and HOLSTER means "let me look at her" -- honouring that on
                     * a wide screen by showing her in half of it would be answering a different
                     * question than the Operator asked.
                     */
                    val split = rememberPaneSplit(fold)
                    val dual = split.isDual && !holstered

                    QuarkProjection(
                        modifier = if (dual) {
                            // The pane boundary already sits ON the crease, so hinge avoidance would
                            // be a second opinion about the same fold -- and a wrong one, since it
                            // would slide her out of the pane she was just given.
                            Modifier.fillMaxSize().primaryPane(split)
                        } else {
                            Modifier.fillMaxSize().avoidHinge(fold)
                        }
                    )

                    // A scrim, because QUARK is bright and the conversation has to stay readable
                    // over her. Measured on the first build: the acquisition panel's body text sat
                    // directly on her lit chest plate and was barely legible.
                    //
                    // A vertical CRT-ground gradient rather than a panel: it is the same falloff
                    // language the housing and the App Shell already use, so it reads as the screen
                    // fading rather than as a drawn box over her -- which the house style forbids.
                    // Transparent across her face, opaque by the time it reaches the text.
                    // The scrim exists ONLY to keep the conversation legible over her. Holstered,
                    // there is nothing to keep legible and it would just be dimming her for no
                    // reason, so it goes too.
                    //
                    // Two-pane: the conversation is BESIDE her now, not on top of her, so there is
                    // nothing to keep legible over her here either. The scrim is a fix for an
                    // overlap that no longer exists.
                    if (!holstered && !dual) Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.00f to Color.Transparent,
                                    SCRIM_START to Color.Transparent,
                                    SCRIM_FULL to Phosphor.Crt.copy(alpha = SCRIM_ALPHA),
                                    1.00f to Phosphor.Crt.copy(alpha = SCRIM_ALPHA),
                                )
                            )
                    )
                    Column(
                        Modifier
                            .fillMaxSize()
                            // Confined to the secondary pane when there is one; a no-op otherwise.
                            // Applied BEFORE the inset padding so the pane is carved out of the raw
                            // surface and the system-bar insets are then taken off the pane -- the
                            // other order would inset the window and then split the inset region,
                            // which puts the boundary off the crease by the size of the status bar.
                            .then(if (dual) Modifier.secondaryPane(split) else Modifier)
                            .padding(WindowInsetsPadding())
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        // ----- header: stow · title (triple-tap = diagnostics) · caption -----
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            GlyphLabel(
                                Glyph.Back, "STOW", dimColor, font,
                                fontSize = 12.sp, iconSize = 12.dp,
                                modifier = Modifier
                                    .clickable { QuantumRuntime.playCue(SoundCue.UI_CLUNK); close() }
                                    .padding(4.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            // Terse and mechanical, per the house voice. DEPLOY is the way back, so
                            // the control never strands the Operator with a QUARK they cannot talk
                            // to -- it is the same reasoning as the transient system bars.
                            Text(
                                if (holstered) "[ DEPLOY ]" else "[ HOLSTER ]",
                                color = dimColor, fontFamily = font, fontSize = 12.sp,
                                modifier = Modifier
                                    .clickable {
                                        holstered = !holstered
                                        QuantumRuntime.playCue(SoundCue.UI_CLUNK)
                                    }
                                    .padding(4.dp)
                            )
                            Spacer(Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                GlyphLabel(
                                    glyph = if (quarkConfigOpen) Glyph.CaretUp else Glyph.CaretDown,
                                    text = "QUARK",
                                    tint = color,
                                    font = font,
                                    fontSize = 16.sp,
                                    iconSize = 12.dp,
                                    trailing = true,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clickable { QuantumRuntime.playCue(SoundCue.UI_CLUNK); quarkConfigOpen = !quarkConfigOpen }
                                        .padding(4.dp),
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                brain.caption,
                                color = if (brain.activePosture == QuarkReflexPosture.WARN) Phosphor.Warn else dimColor,
                                fontFamily = font, fontSize = 11.sp
                            )
                        }

                        // The panel sits BELOW the header row, not inside its centre column. Nested
                        // in the title's column it expanded inside the Row and sat across the STOW
                        // control -- caught on device.
                        if (quarkConfigOpen) {
                            QuarkConfigPanel(
                                brainLoaded = brainLoaded,
                                activeModelLabel = if (activeModel.id == QuarkModelCatalog.CUSTOM.id &&
                                    customLabel.isNotBlank()
                                ) customLabel.uppercase() else activeModel.displayName,
                                killSwitchActive = killSwitchActive,
                                voiceOn = voiceOn,
                                isH2 = voiceId == QuantumRuntime.VoiceIdentity.QUARK_H2,
                                voiceDiagnostic = voiceDiagnostic,
                                voiceHeld = voiceHeld,
                                onRetryVoice = { QuantumRuntime.retryVoice() },
                                color = color, dimColor = dimColor, font = font,
                                onToggleKillSwitch = { QuantumRuntime.toggleKillSwitch() },
                                onToggleVoice = { QuantumRuntime.toggleVoice() },
                                onToggleVoiceIdentity = {
                                    val h2 = voiceId == QuantumRuntime.VoiceIdentity.QUARK_H2
                                    QuantumRuntime.setVoiceIdentity(
                                        if (h2) QuantumRuntime.VoiceIdentity.PLACEHOLDER
                                        else QuantumRuntime.VoiceIdentity.QUARK_H2
                                    )
                                },
                                onImportVoiceModel = {
                                    voiceModelLauncher.launch(
                                        arrayOf("application/x-bzip2", "application/octet-stream", "*/*")
                                    )
                                },
                                onManageWeights = {
                                    forceAcquisition = true
                                    quarkConfigOpen = false
                                },
                            )
                        }

                        /*
                         * Headroom, not a placeholder: QUARK is behind this Column and this is what
                         * keeps her face clear of the content.
                         *
                         * ROUND 8 -- it is CONTENT-DEPENDENT now, and that is the "[ MANAGE
                         * RESOURCES ] returns nothing" report. 300dp of clearance plus a resources
                         * panel that is genuinely tall left the panel squeezed into whatever was
                         * left, so tapping the control appeared to do nothing at all.
                         *
                         * The spacer exists to keep the CONVERSATION off her face. While the
                         * Operator is provisioning they are reading a form, not talking to her, so
                         * the panel gets the room and she gets a smaller crown. Nothing is hidden;
                         * the two states simply want different splits.
                         */
                        val showingResources = !holstered &&
                            ((!brainLoaded && !killSwitchActive) || forceAcquisition)
                        //
                        // TWO-PANE: no headroom at all. The spacer is a workaround for a
                        // single-pane layout -- it is buying clearance over QUARK by pushing the
                        // conversation down the screen -- and beside her there is nothing to clear.
                        // Keeping it would cost the pane its top third for no reason, which is the
                        // exact opposite of "use the extra space".
                        if (!holstered && !dual) {
                            Spacer(Modifier.height(if (showingResources) RESOURCES_HEADROOM else PRESENCE_HEADROOM))
                        }

                        // ----- body: first-run acquisition panel, or normal content -----
                        // Shows automatically (brief §3) whenever the brain isn't loaded yet AND the
                        // Operator hasn't engaged the kill switch — a production first-run consent/
                        // progress step, not something gated behind finding the diagnostics panel.
                        //
                        // All of it holsters together. Stowing the log but leaving the rail would
                        // just be a smaller obstruction; the point is to see her.
                        if (holstered) {
                            // Nothing. Deliberately not a placeholder or a hint: a holstered QUARK
                            // is the whole screen, and the DEPLOY control in the header is the way
                            // back.
                        } else if ((!brainLoaded && !killSwitchActive) || forceAcquisition) {
                            // Fold 6 round 4 -- this guard was `!killSwitchActive && (!brainLoaded
                            // || forceAcquisition)`, and that is the whole "MANAGE WEIGHTS does not
                            // work / I can never get the model prompt back" report.
                            //
                            // CONTINUE OFFLINE ("skip") engages the kill switch. The kill switch was
                            // ALSO the outer conjunct of the only condition that shows this panel.
                            // So skipping once latched the door shut: `forceAcquisition` sits inside
                            // the parentheses and could never overrule a `!killSwitchActive` that had
                            // already gone false. MANAGE WEIGHTS set a flag the guard outvoted.
                            //
                            // `forceAcquisition` is now an explicit override, outside the kill-switch
                            // term: the Operator asking for this panel always gets it. Nothing is
                            // persisted, so the reason it never came back on its own is that
                            // QuantumRuntime is a process singleton and the launcher process is the
                            // HOME app -- it effectively never dies, so the flag never reset.
                            QuarkResourcesPanel(
                                readyState = brainReadyState,
                                brainLoaded = brainLoaded,
                                // A way OUT, and the second half of the same bug: `forceAcquisition`
                                // was set to true by MANAGE WEIGHTS and never set back to false
                                // anywhere in the file. Even once the guard let the panel open, it
                                // would then have been the only thing the Operator could see --
                                // no conversation, no rail, no return. Offered only when there is
                                // somewhere to return TO.
                                onDismiss = if (forceAcquisition) ({ forceAcquisition = false }) else null,
                                color = color, dimColor = dimColor, font = font,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                activeModel = activeModel,
                                installedModels = installedModels,
                                customLabel = customLabel,
                                externalImportDir = onDeviceBrain.externalImportDir,
                                // Voice provisioning moved in here (Director call): a speech model
                                // and a weight set are the same KIND of thing -- a large file the
                                // Operator has to supply before QUARK is fully herself -- and they
                                // were in two different places for no reason other than having been
                                // built in different phases.
                                isH2 = voiceId == QuantumRuntime.VoiceIdentity.QUARK_H2,
                                voiceModelReady = voiceModel.modelReady,
                                voiceModelMissing = voiceModel.missing,
                                voiceModelStatus = voiceModelStatus,
                                voiceHeld = voiceHeld,
                                onRetryVoice = { QuantumRuntime.retryVoice() },
                                onRetryLoad = { scope.launch { onDeviceBrain.retryLoad() } },
                                onImportVoiceModel = {
                                    voiceModelLauncher.launch(
                                        arrayOf("application/x-bzip2", "application/octet-stream", "*/*")
                                    )
                                },
                                onSelectModel = { model ->
                                    onDeviceBrain.setActiveModel(model)
                                    scope.launch { onDeviceBrain.loadModel() }
                                },
                                onImport = { model -> onDeviceBrain.importFromExternal(model) },
                                onPickFile = { model ->
                                    importTarget = model
                                    pickFileLauncher.launch(arrayOf("*/*"))
                                },
                                onDelete = { model -> onDeviceBrain.deleteModel(model) },
                                onContinueOffline = {
                                    // Honest, in-character acknowledgement of the limited state — never
                                    // a dead UI (brief §3). Reuses the kill switch's own scripted-only
                                    // routing rather than a second fallback path.
                                    if (!killSwitchActive) QuantumRuntime.toggleKillSwitch()
                                    parser.speakOfflineFallback()
                                }
                            )
                        } else {
                            // ----- conversation log -----
                            ConversationLog(
                                entries = convo,
                                openQuestion = openQuestion,
                                crisisResource = engine.effectiveCrisisResource(),
                                color = color, dimColor = dimColor, font = font,
                                modifier = Modifier.weight(1f).fillMaxWidth()
                            )

                            Spacer(Modifier.height(8.dp))

                            // ----- command rail: six actions (scripted brain only; rail is unchanged) -----
                            CommandRail(font = font, color = color, dimColor = dimColor)

                            Spacer(Modifier.height(8.dp))

                            // ----- free-text entry -----
                            // Plain orders work the unit; the rest goes to the real on-device brain,
                            // or to the scripted loop under the kill switch. See QuantumRuntime.ask.
                            FreeTextEntry(color = color, dimColor = dimColor, font = font) { input ->
                                QuantumRuntime.ask(input)
                            }
                        }
                    }
                }
            }
        }
    }
}

// Pull the system-bar insets as padding (edge-to-edge; we own inset handling, platform rule).
@Composable
private fun WindowInsetsPadding() = androidx.compose.foundation.layout.WindowInsets.systemBars.asPaddingValues()

// The scrolling conversation log — most-recent visible, console aesthetic (monospace, phosphor, no
// Material bubbles). A `>` prefix marks the Operator's typed input; `·` marks a rail action. The
// crisis-resource line renders as plain UI text BENEATH the entry that flagged it (never spoken).
@Composable
private fun ConversationLog(
    entries: List<com.quantumos.core.ConversationEntry>,
    openQuestion: String?,
    crisisResource: String,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    modifier: Modifier
) {
    if (entries.isEmpty() && openQuestion == null) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("QUARK STANDING BY // ASK OR TAP THE RAIL", color = dimColor, fontFamily = font, fontSize = 12.sp)
        }
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(entries.lastOrNull()?.seq, openQuestion) {
        val last = entries.lastIndex + if (openQuestion != null) 1 else 0
        if (last >= 0) listState.animateScrollToItem(last)
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(entries) { e ->
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = if (e.isUserInput) "> ${e.trigger}" else "· ${e.trigger}",
                    color = dimColor,
                    fontFamily = font,
                    fontSize = 11.sp
                )
                Text(
                    text = "QUARK: ${e.line}",
                    color = if (e.posture == QuarkReflexPosture.WARN) Phosphor.Warn else color,
                    fontFamily = font,
                    fontSize = 13.sp
                )
                if (e.showCrisisResource) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .border(BorderStroke(1.dp, dimColor))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text(
                            // Plain UI text, NOT QUARK's voice — a real resource line beneath her words.
                            text = "REACH SUPPORT // $crisisResource",
                            color = color,
                            fontFamily = font,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
        if (openQuestion != null) item {
            Column(Modifier.fillMaxWidth()) {
                Text("> $openQuestion", color = dimColor, fontFamily = font, fontSize = 11.sp)
                Text("PLEASE STANDBY", color = color, fontFamily = font, fontSize = 13.sp)
            }
        }
    }
}

// The six-action command rail, fixed order. The four reused actions call the SAME engine functions
// as M3 (via the parser, which applies the action then reports); the two new ones are presence-only.
@Composable
private fun CommandRail(font: FontFamily, color: Color, dimColor: Color) {
    val parser = QuantumRuntime.parser
    val state by QuantumRuntime.engine.masterState.collectAsState()
    val beacon = state.environment.beacon
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RailButton("STATUS", Glyph.StatusReport, Modifier.weight(1f), color, dimColor, font) { parser.railStatusReport() }
            RailButton("STEALTH", Glyph.Stealth, Modifier.weight(1f), color, dimColor, font) { parser.railEngageStealth() }
            RailButton("PHOSPHOR", Glyph.Phosphor, Modifier.weight(1f), color, dimColor, font) { parser.railCyclePhosphor() }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Names what the lamp does, not what was pressed.
            RailButton(
                beacon.short, Glyph.Beacon, Modifier.weight(1f),
                if (beacon.isTrouble) Phosphor.Warn else color, dimColor, font
            ) { parser.railLightBeacon() }
            RailButton("SAY", Glyph.Say, Modifier.weight(1f), color, dimColor, font) { parser.railSaySomething() }
            RailButton("WARN", Glyph.Warn, Modifier.weight(1f), color, dimColor, font) { parser.railTriggerWarn() }
        }
    }
}

@Composable
private fun RailButton(
    label: String,
    glyph: Glyph,
    modifier: Modifier,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    onClick: () -> Unit
) {
    Column(
        modifier
            .clickable { onClick() }
            .border(BorderStroke(1.dp, color))
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        QuantumIcon(glyph, tint = color, size = 16.dp)
        Spacer(Modifier.height(4.dp))
        Text(label, color = color, fontFamily = font, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

/*
 * ModelAcquisitionPanel — CRT-styled, stepped/boot-log-style first-run consent + progress surface
 * (QUARK Brain Promotion §3, Ignition Lab precedent). Shown in the Assistant View body whenever the
 * on-device brain isn't loaded yet and the kill switch isn't engaged — a production first-run step,
 * not debug scaffolding. Replaces the conversation log + rail + entry until the model is ready, or
 * until the Operator explicitly chooses CONTINUE OFFLINE. House style: terse status microcopy,
 * phosphor-only palette, discrete progress bar, no Material chrome (no stock buttons, no stock
 * progress indicators, no generic spinner).
 */
@Composable
private fun QuarkResourcesPanel(
    readyState: BrainReadyState,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    modifier: Modifier = Modifier,
    brainLoaded: Boolean = false,
    activeModel: QuarkModel,
    installedModels: Set<String>,
    customLabel: String,
    externalImportDir: String? = null,
    isH2: Boolean = false,
    voiceModelReady: Boolean = false,
    voiceModelMissing: List<String> = emptyList(),
    voiceModelStatus: String = "",
    voiceHeld: Boolean = false,
    onRetryVoice: () -> Unit = {},
    onRetryLoad: () -> Unit = {},
    onImportVoiceModel: () -> Unit = {},
    onDismiss: (() -> Unit)? = null,
    onSelectModel: (QuarkModel) -> Unit,
    onImport: (QuarkModel) -> Unit,
    onPickFile: (QuarkModel) -> Unit,
    onDelete: (QuarkModel) -> Unit,
    onContinueOffline: () -> Unit
) {
    val busy = readyState is BrainReadyState.Transferring || readyState is BrainReadyState.Loading

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // The header can no longer assume the weights are absent -- this screen is reachable on
        // demand now, not only on first run, so opened with a healthy brain it would otherwise have
        // announced that her weights are "not yet on this device" while she was answering.
        Text(
            if (brainLoaded) "QUARK RESOURCES" else "ACQUIRING QUARK",
            color = color, fontFamily = font, fontSize = 14.sp, fontWeight = FontWeight.Bold
        )
        Text(
            when {
                brainLoaded ->
                    "SELECT A SET TO RUN HER ON. INSTALLED SETS STAY ON THE DEVICE, SO SWITCHING BACK " +
                    "COSTS NOTHING."
                activeModel.id in installedModels ->
                    "HER NEURAL WEIGHTS ARE ON THIS DEVICE BUT NOT RUNNING."
                else ->
                    "HER NEURAL WEIGHTS ARE NOT YET ON THIS DEVICE. NOTHING IS TRANSFERRED WITHOUT " +
                    "YOUR TAP BELOW."
            },
            color = dimColor, fontFamily = font, fontSize = 11.sp
        )

        // --- live status block ---
        Box(
            Modifier
                .fillMaxWidth()
                .border(BorderStroke(1.dp, dimColor))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (readyState) {
                    is BrainReadyState.Idle -> {
                        Text(
                            if (installedModels.isEmpty()) "NO WEIGHTS PRESENT" else "STANDING BY",
                            color = color, fontFamily = font, fontSize = 12.sp
                        )
                        Text(
                            "PICK FILE browses the device for a .litertlm set. Nothing leaves this " +
                            "unit and nothing is fetched from the network.",
                            color = dimColor, fontFamily = font, fontSize = 11.sp
                        )
                    }
                    is BrainReadyState.Transferring -> {
                        val pct = (readyState.fraction * 100).toInt()
                        val mbRead = readyState.bytesRead / (1024 * 1024)
                        val mbTotal = readyState.total / (1024 * 1024)
                        Text("TRANSFERRING WEIGHTS — $pct%", color = color, fontFamily = font, fontSize = 12.sp)
                        // Discrete phosphor progress -- SegmentedGauge is the house renderer for this
                        // and is already shared by the Vitality panel and SIGNAL's link gauges.
                        SegmentedGauge(
                            label = "TRANSFER",
                            filled = (readyState.fraction * 20).toInt().coerceIn(0, 20),
                            total = 20,
                            value = "$pct%",
                            color = color, dimColor = dimColor, font = font,
                        )
                        Text("$mbRead MB / $mbTotal MB TRANSFERRED", color = dimColor, fontFamily = font, fontSize = 11.sp)
                        Text("PLEASE STANDBY", color = dimColor, fontFamily = font, fontSize = 11.sp)
                    }
                    is BrainReadyState.Present -> {
                        Text("WEIGHTS PRESENT // LOADING", color = color, fontFamily = font, fontSize = 12.sp)
                        Text("PLEASE STANDBY — INITIALISING INFERENCE ENGINE", color = dimColor, fontFamily = font, fontSize = 11.sp)
                    }
                    is BrainReadyState.Loading -> {
                        Text("LOADING WEIGHTS INTO MEMORY", color = color, fontFamily = font, fontSize = 12.sp)
                        Text("PLEASE STANDBY — THIS TAKES ~10 S ON FIRST LOAD", color = dimColor, fontFamily = font, fontSize = 11.sp)
                    }
                    is BrainReadyState.Loaded -> {
                        Text("WEIGHTS LOADED // ONLINE", color = color, fontFamily = font, fontSize = 12.sp)
                    }
                    is BrainReadyState.Held -> {
                        Text("BRAIN HELD", color = Phosphor.Warn, fontFamily = font, fontSize = 12.sp)
                        Text(
                            "THE LAST LOAD STOPPED THE APP. IT WAITS FOR YOUR WORD. RETRY, PICK ANOTHER " +
                            "SET, OR IMPORT THIS ONE AGAIN.",
                            color = dimColor, fontFamily = font, fontSize = 11.sp
                        )
                        SlotAction("RETRY", color, font, true, Modifier.fillMaxWidth(), onRetryLoad)
                    }
                    is BrainReadyState.Err -> {
                        Text("ACQUISITION ERROR", color = Phosphor.Warn, fontFamily = font, fontSize = 12.sp)
                        Text(readyState.message, color = dimColor, fontFamily = font, fontSize = 11.sp)
                    }
                }
            }
        }

        // --- MIND: the weight-set catalogue, one row per slot ---
        Text("// MIND — WEIGHT SETS", color = dimColor, fontFamily = font, fontSize = 11.sp)
        QuarkModelCatalog.all.forEach { model ->
            ModelSlotRow(
                model = model,
                isActive = model.id == activeModel.id,
                isInstalled = model.id in installedModels,
                customLabel = customLabel,
                busy = busy,
                color = color, dimColor = dimColor, font = font,
                onSelect = { onSelectModel(model) },
                onPickFile = { onPickFile(model) },
                onImport = { onImport(model) },
                onDelete = { onDelete(model) },
            )
        }

        // --- VOICE: the speech model, provisioned the same way ---
        /*
         * Why this lives here now (Director call, round 6): a speech model and a weight set are the
         * same kind of object -- a large file the Operator has to supply before QUARK is fully
         * herself -- and they sat in two different places purely because they were built in
         * different phases. The Operator thinking "what does she still need" had to look twice.
         *
         * What stays in the settings panel is LIVE state: is speech on, is the engine up, which
         * identity is selected. What moved here is PROVISIONING: what is on disk, what is missing,
         * and the control that fixes it. That split is the one that makes the settings panel
         * glanceable and this screen actionable.
         */
        Text("// VOICE — SPEECH MODEL", color = dimColor, fontFamily = font, fontSize = 11.sp)
        Column(
            Modifier
                .fillMaxWidth()
                .border(BorderStroke(1.dp, if (voiceModelReady) color else dimColor))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "KOKORO MULTI-LANG V1.0",
                    color = if (voiceModelReady) color else dimColor,
                    fontFamily = font, fontSize = 12.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (voiceModelReady) "READY" else "ABSENT",
                    color = if (voiceModelReady) color else dimColor,
                    fontFamily = font, fontSize = 10.sp
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "SHERPA TARBALL (.tar.bz2) · EXTRACTED ON IMPORT",
                color = dimColor, fontFamily = font, fontSize = 10.sp
            )
            if (!voiceModelReady && voiceModelMissing.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "MISSING: " + voiceModelMissing.joinToString(" · "),
                    color = dimColor, fontFamily = font, fontSize = 9.sp
                )
            }
            /*
             * The line that would have answered the first Fold 6 question on the spot. Selecting
             * QUARK-H2 without the model does NOT error -- she quietly speaks in the placeholder
             * voice, so from outside the two are indistinguishable. Said plainly, in --warn, because
             * a QUARK who is not using her own voice is a degraded state the Operator should see
             * rather than infer.
             */
            if (isH2 && !voiceModelReady) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "IDENTITY IS SET TO QUARK-H2 BUT THE MODEL IS ABSENT — SHE IS SPEAKING IN THE " +
                    "PLACEHOLDER VOICE.",
                    color = Phosphor.Warn, fontFamily = font, fontSize = 9.sp
                )
            }
            if (voiceModelStatus.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    voiceModelStatus,
                    color = if (voiceModelStatus.startsWith("IMPORT FAILED")) Phosphor.Warn else color,
                    fontFamily = font, fontSize = 10.sp
                )
            }
            if (voiceHeld) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "VOICE HELD — THE LAST START OF THIS VOICE STOPPED THE APP. RETRY OR IMPORT IT AGAIN.",
                    color = Phosphor.Warn, fontFamily = font, fontSize = 9.sp
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SlotAction(
                    if (voiceModelReady) "RE-IMPORT" else "PICK FILE",
                    color, font, !busy, Modifier.weight(1f), onImportVoiceModel
                )
                if (voiceHeld) SlotAction("RETRY", color, font, true, Modifier.weight(1f), onRetryVoice)
            }
        }

        // CONTINUE OFFLINE -- available except mid-transfer, so a declined or failed acquisition
        // never strands the Operator.
        Box(
            Modifier
                .fillMaxWidth()
                .border(BorderStroke(1.dp, dimColor))
                .clickable(enabled = !busy) { onContinueOffline() }
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "CONTINUE OFFLINE (LIMITED)",
                color = dimColor,
                fontFamily = font, fontSize = 11.sp, fontWeight = FontWeight.Bold
            )
        }

        // RETURN -- only when the screen was opened on demand, i.e. there is a conversation behind
        // it. On genuine first run there is nothing to go back to and CONTINUE OFFLINE is the exit.
        if (onDismiss != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .border(BorderStroke(1.dp, color))
                    .clickable(enabled = !busy) { onDismiss() }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "[ RETURN ]",
                    color = color,
                    fontFamily = font, fontSize = 11.sp, fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        /*
         * The side-load path, printed where it can be READ rather than only inside an error.
         *
         * Before this, the only way to discover where IMPORT looks was to tap IMPORT on an empty
         * slot and read the failure. That is a directory the Operator has to type into an adb
         * command on another machine; it cannot live in an error state.
         *
         * The per-slot FILENAME is the part that actually catches people out, so each row's exact
         * name is listed rather than one generic example -- the file must match the slot it is being
         * pushed into, byte for byte.
         */
        Text("// WEIGHT-SET SIDE-LOAD PATH (ADB ONLY)", color = dimColor, fontFamily = font, fontSize = 10.sp)
        Spacer(Modifier.height(2.dp))
        if (externalImportDir != null) {
            Text(
                externalImportDir,
                color = color, fontFamily = font, fontSize = 10.sp
            )
            Spacer(Modifier.height(2.dp))
            QuarkModelCatalog.all.forEach { m ->
                Text(
                    "· ${m.fileName}  → ${m.displayName}",
                    color = dimColor, fontFamily = font, fontSize = 9.sp
                )
            }
        } else {
            Text(
                "EXTERNAL STORAGE UNAVAILABLE — USE PICK FILE",
                color = Phosphor.Warn, fontFamily = font, fontSize = 10.sp
            )
        }
        Spacer(Modifier.height(4.dp))
        /*
         * The part that actually matters, and the reason the path alone was not enough (Fold 6
         * round 5). On Android 11+ an app's own `Android/data/<pkg>/` directory is NOT browsable
         * from an on-device file manager -- scoped storage hides it. So this path is reachable from
         * a computer over adb and from nowhere else, and an Operator holding only the phone can look
         * at it, type it in correctly, and still never get there.
         *
         * PICK FILE has no such restriction: it goes through the system document picker, needs no
         * permission on API 33+, and reads from Downloads or anywhere else the file happens to be.
         * It is the on-device route and it is now labelled as such rather than listed as a peer.
         */
        Text(
            "THAT FOLDER IS NOT BROWSABLE ON THE DEVICE ITSELF. TO LOAD A SET FROM THIS UNIT, " +
            "USE PICK FILE — IT READS FROM DOWNLOADS OR ANYWHERE ELSE AND NEEDS NO PATH.",
            color = dimColor, fontFamily = font, fontSize = 9.sp
        )
    }
}

/*
 * One catalogue slot.
 *
 * The controls a row offers depend entirely on its state, because offering all of them always is how
 * the old panel ended up advertising an ACQUIRE button that could never succeed:
 *   - installed + active  -> ACTIVE marker, and DELETE
 *   - installed, not active -> [ SELECT ] (this is the instant switch), and DELETE
 *   - not installed       -> PICK FILE | IMPORT
 */
@Composable
private fun ModelSlotRow(
    model: QuarkModel,
    isActive: Boolean,
    isInstalled: Boolean,
    customLabel: String,
    busy: Boolean,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    onSelect: () -> Unit,
    onPickFile: () -> Unit,
    onImport: () -> Unit,
    onDelete: () -> Unit,
) {
    val edge = if (isActive) color else dimColor
    val title = if (model.id == QuarkModelCatalog.CUSTOM.id && customLabel.isNotBlank())
        customLabel.uppercase() else model.displayName

    Column(
        Modifier
            .fillMaxWidth()
            .border(BorderStroke(1.dp, edge))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = edge, fontFamily = font, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    isActive && isInstalled -> "ACTIVE"
                    isInstalled -> "INSTALLED"
                    else -> "ABSENT"
                },
                color = if (isActive && isInstalled) color else dimColor,
                fontFamily = font, fontSize = 10.sp
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            // Approx size only means anything for a set the catalogue actually knows; the open slot
            // is whatever gets imported into it, so claiming a figure there would be invention.
            if (model.approxBytes > 0L)
                model.note + " · ~" + (model.approxBytes / (1024 * 1024 * 1024)).toString() + " GB"
            else model.note,
            color = dimColor, fontFamily = font, fontSize = 10.sp
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isInstalled) {
                if (!isActive) {
                    SlotAction("[ SELECT ]", color, font, !busy, Modifier.weight(1f), onSelect)
                }
                SlotAction("DELETE", Phosphor.Warn, font, !busy, Modifier.weight(1f), onDelete)
            } else {
                SlotAction("PICK FILE", color, font, !busy, Modifier.weight(1f), onPickFile)
                SlotAction("IMPORT", dimColor, font, !busy, Modifier.weight(1f), onImport)
            }
        }
    }
}

@Composable
private fun SlotAction(
    label: String,
    tint: Color,
    font: FontFamily,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .border(BorderStroke(1.dp, if (enabled) tint else tint.copy(alpha = 0.4f)))
            .clickable(enabled = enabled) { QuantumRuntime.playCue(SoundCue.UI_CLUNK); onClick() }
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (enabled) tint else tint.copy(alpha = 0.4f),
            fontFamily = font, fontSize = 10.sp, fontWeight = FontWeight.Bold
        )
    }
}

// Free-text entry — a phosphor console prompt (BasicTextField, no Material chrome). Submissions route
// through QuantumRuntime.ask; the field clears once the words are taken.
@Composable
private fun FreeTextEntry(color: Color, dimColor: Color, font: FontFamily, onSubmit: (String) -> Boolean) {
    var text by remember { mutableStateOf("") }
    val send = {
        if (text.isNotBlank()) {
            QuantumRuntime.playCue(SoundCue.KEY_TICK)   // keypad relay tick on send
            if (onSubmit(text)) text = ""   // refused while she's still busy: the words stay
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .border(BorderStroke(1.dp, dimColor))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("> ", color = color, fontFamily = font, fontSize = 14.sp)
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = TextStyle(color = color, fontFamily = font, fontSize = 14.sp),
            cursorBrush = SolidColor(color),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            modifier = Modifier.weight(1f)
        )
        Text(
            "SEND",
            color = color,
            fontFamily = font,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable { send() }.padding(start = 8.dp)
        )
    }
}

// How much clear space the conversation leaves above itself so QUARK's face is not covered. She is
// bottom-anchored and runs off the bottom of the frame, so the content sits over her chest and
// shoulders rather than her head.
private val PRESENCE_HEADROOM = 300.dp

// Headroom while the resources panel is up. Enough that she is still present above the form, far
// less than the conversation needs -- a provisioning screen is read, not spoken to.
private val RESOURCES_HEADROOM = 96.dp

// The scrim behind the conversation. Starts below QUARK's face and reaches full strength before the
// first line of text, so she is unobscured where it matters and the copy is legible where it sits.
private const val SCRIM_START = 0.34f
private const val SCRIM_FULL = 0.52f
private const val SCRIM_ALPHA = 0.86f

/*
 * QUARK's settings panel (W3, Phase 22) — everything about HER, in one place the Operator can find.
 *
 * What this replaces: a list of dim `// TOKEN: VALUE` lines that only appeared after triple-tapping
 * the title, described in this file as "visible only if you know to look". As engineering
 * scaffolding that was fine. As the ONLY route to her voice model and the only place her brain's
 * fallback can be switched, it was not — the Operator had no way to reach any of it.
 *
 * Grouped by what the Operator is actually thinking about — her mind, then her voice — rather than
 * by which subsystem owns the flag. Microcopy stays terse and status-reporting per the house style.
 */
@Composable
private fun QuarkConfigPanel(
    brainLoaded: Boolean,
    activeModelLabel: String,
    killSwitchActive: Boolean,
    voiceOn: Boolean,
    isH2: Boolean,
    voiceDiagnostic: String,
    voiceHeld: Boolean,
    onRetryVoice: () -> Unit,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    onToggleKillSwitch: () -> Unit,
    onToggleVoice: () -> Unit,
    onToggleVoiceIdentity: () -> Unit,
    onImportVoiceModel: () -> Unit,
    onManageWeights: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .border(1.dp, dimColor)
            .background(Phosphor.Crt.copy(alpha = 0.92f))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        ConfigGroup("// MIND", dimColor, font)
        // Names the ACTIVE set rather than reporting a bare on/off. With several sets installable at
        // once, "ON-DEVICE" would answer a question nobody is asking -- which one is she running is
        // the one that matters.
        ConfigRow(
            "WEIGHTS",
            if (brainLoaded) activeModelLabel else "NOT LOADED",
            color, dimColor, font
        )
        // The kill switch forces free text back onto the Scripted-Line Library even with a healthy
        // brain. `--warn` red when engaged, because a degraded QUARK is a state the Operator must be
        // able to see at a glance rather than discover by her answers getting worse.
        ConfigRow(
            "FALLBACK",
            if (killSwitchActive) "SCRIPTED (KILL-SWITCH)" else "OFF",
            if (killSwitchActive) Phosphor.Warn else color, dimColor, font,
            onClick = onToggleKillSwitch,
        )

        Spacer(Modifier.height(8.dp))
        ConfigGroup("// VOICE", dimColor, font)
        ConfigRow("SPEECH", if (voiceOn) "ON" else "OFF", color, dimColor, font, onClick = onToggleVoice)
        // The LIVE backend, as opposed to MODEL below (which reports files on disk and so reads
        // READY even when the engine never loaded). `--warn` when down, because a QUARK who cannot
        // speak is a degraded state the Operator must see rather than discover by her silence.
        ConfigRow(
            "ENGINE", voiceDiagnostic.substringBefore(" // "),
            if (voiceDiagnostic.contains("DOWN") || voiceHeld) Phosphor.Warn else color, dimColor, font,
        )
        if (voiceDiagnostic.contains(" // ")) {
            Text(
                voiceDiagnostic.substringAfter(" // "),
                color = dimColor, fontFamily = font, fontSize = 10.sp,
                modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
            )
        }
        if (voiceHeld) ConfigRow("[ RETRY VOICE ]", "", Phosphor.Warn, dimColor, font, onClick = onRetryVoice)
        // Names the FALLBACK when H2 is selected but isn't the engine that speaks, so this row can never
        // claim a voice she is not actually using.
        val fallingBack = isH2 && !voiceDiagnostic.startsWith("QUARK-H2")
        ConfigRow(
            "IDENTITY",
            when {
                !isH2 -> "PLACEHOLDER"
                fallingBack -> "QUARK-H2 (FALLING BACK)"
                else -> "QUARK-H2"
            },
            if (fallingBack) Phosphor.Warn else color, dimColor, font,
            onClick = onToggleVoiceIdentity,
        )

        /*
         * One door for both (Director call, round 6). This panel used to carry a MANAGE WEIGHTS row
         * in // MIND and a separate IMPORT VOICE MODEL row in // VOICE -- two entrances to two
         * screens for the same task, and the Operator had to know which subsystem owned the thing
         * they were missing.
         *
         * Provisioning is now one screen and one control, at the bottom where it reads as "and if
         * something above is missing, go here". Everything left in the panel is live state the
         * Operator only wants to GLANCE at.
         */
        Spacer(Modifier.height(8.dp))
        ConfigRow("[ MANAGE RESOURCES ]", "", color, dimColor, font, onClick = onManageWeights)
    }
}

@Composable
private fun ConfigGroup(label: String, dimColor: Color, font: FontFamily) {
    Text(label, color = dimColor, fontFamily = font, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(2.dp))
}

@Composable
private fun ConfigRow(
    label: String,
    value: String,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 3.dp)
    ) {
        Text(label, color = dimColor, fontFamily = font, fontSize = 11.sp)
        if (value.isNotBlank()) {
            Spacer(Modifier.weight(1f))
            Text(value, color = color, fontFamily = font, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
    }
}
