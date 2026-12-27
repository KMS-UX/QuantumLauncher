package com.quantumos.quarkbrain

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.quantumos.core.StartGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/*
 * QUARK on-device brain — Gemma 4 E2B-IT, LiteRT/MediaPipe format. Built in QUARK Phase 1 (Decision
 * 51/54 pulled forward per Director call) as a debug-gated text loop, hardware-confirmed and voice-
 * paired through Phase 2a/2b, then promoted to the production path (QUARK Brain Promotion Task
 * Brief, Decision 88) — this is the real conversational brain now, not a hidden switch. Moved out of
 * :app's com.quantumos.shell.ai into this standalone module (:quark-brain) so :comms/:files can
 * depend on it too, exactly the "extracted into a module the docked apps can depend on" step the
 * Core Apps Fix-Pass's AiAssistBridge placeholder comment flagged as the eventual fix.
 *
 * Runtime: Google AI Edge (MediaPipe LlmInference / LiteRT), Kotlin bindings.
 *
 * Model acquisition (see the WEIGHTS screen in the Assistant View):
 *   1. PICK FILE: the system document picker, no adb and no computer required. This is the primary
 *      and documented path.
 *   2. Side-load, ADB ONLY: push the .litertlm to the app's external files dir under the catalogue
 *      filename for the slot you are filling, then tap IMPORT:
 *        adb push gemma-4-e2b-it.litertlm /sdcard/Android/data/com.quantumos.shell/files/
 *      Note this folder is NOT browsable from an on-device file manager on Android 11+ (scoped
 *      storage hides an app's own Android/data directory), which is why PICK FILE is listed first
 *      and why the panel labels this path as adb-only rather than as a peer route.
 *   3. Models live in filesDir/models/ under their OWN names, so several can be installed at once
 *      and switching between them is instant -- no re-import of several GB to go back.
 *   4. They survive app updates (internal storage, not the APK).
 *
 * There is deliberately NO URL download path (Director call, Fold 6 round 4). It was removed rather
 * than left disabled. Three reasons, recorded so it does not get re-added by reflex: Gemma's weights
 * are gated behind accepting Google's terms, so re-hosting them is a licensing question this project
 * does not want to own; HuggingFace's own URL will not serve a gated repo to a plain GET without an
 * auth token; and the implementation that existed had neither resume nor checksum, so a dropped
 * connection at 90% of 2.6 GB started again from zero. Import already works.
 *
 * To obtain a model file:
 *   - Accept Gemma's Terms of Use at kaggle.com/models/google/gemma (or the HuggingFace model card)
 *   - Download the LiteRT-LM format variant, then PICK FILE or side-load it.
 */

/*
 * One entry in the model catalogue.
 *
 * This exists because the previous shape could not express what the Director is about to need. It
 * was a single `const val MODEL_FILENAME`, and EVERY import -- whatever file was picked -- was
 * copied to that one name. Import an E4B and the app stored it as the E2B and every readout lied;
 * there was no concept of "which model is loaded" at all. Side-loading anything else meant renaming
 * the file by hand to match a constant.
 */
data class QuarkModel(
    val id: String,           // stable key; this is what gets persisted, never the filename
    val displayName: String,
    val fileName: String,
    val approxBytes: Long,    // used ONLY for the not-yet-installed readout; real transfers measure
    val note: String,
)

object QuarkModelCatalog {
    // The field default. Chosen for the Fold 6's hardware budget.
    val GEMMA_4_E2B = QuarkModel(
        id = "gemma4-e2b",
        displayName = "GEMMA 4 · E2B-IT",
        fileName = "gemma-4-e2b-it.litertlm",
        approxBytes = 2590L * 1024 * 1024,
        note = "FIELD DEFAULT · SIZED FOR FOLD 6",
    )

    // The expected upgrade once the unit changes. Larger; wants more RAM headroom.
    val GEMMA_4_E4B = QuarkModel(
        id = "gemma4-e4b",
        displayName = "GEMMA 4 · E4B-IT",
        fileName = "gemma-4-e4b-it.litertlm",
        approxBytes = 4400L * 1024 * 1024,
        note = "HEAVIER · WANTS MORE RAM HEADROOM",
    )

    /*
     * The open slot -- anything else in LiteRT-LM format, whatever it turns out to be by the time the
     * unit changes. Deliberately generic: the catalogue does not pretend to know the size or the
     * requirements of a model that does not exist yet, so `approxBytes` is 0 and the real figure is
     * read off the file at import time.
     */
    val CUSTOM = QuarkModel(
        id = "custom",
        displayName = "IMPORTED",
        fileName = "custom.litertlm",
        approxBytes = 0L,
        note = "ANY LITERTLM · MEASURED ON IMPORT",
    )

    val all: List<QuarkModel> = listOf(GEMMA_4_E2B, GEMMA_4_E4B, CUSTOM)
    val default: QuarkModel = GEMMA_4_E2B
    fun byId(id: String?): QuarkModel = all.firstOrNull { it.id == id } ?: default
}

private object LegacyModelConfig {
    // Where the single-slot build kept its one model: filesDir/<name>, not filesDir/models/<name>.
    // Kept ONLY so an existing install can be migrated on first run instead of silently orphaning a
    // model the Operator already spent 2.6 GB importing.
    const val LEGACY_FILENAME = "gemma-4-e2b-it.litertlm"
}

sealed interface BrainReadyState {
    data object Idle : BrainReadyState
    // Was `Downloading`. Renamed with the URL path: every transfer is now a local file copy, and a
    // progress readout that says "downloading" while copying from the device's own storage is a
    // small lie the Operator would have to decode.
    data class Transferring(val fraction: Float, val bytesRead: Long, val total: Long) : BrainReadyState
    // Was `Downloaded`. Means "the file is on disk and not yet loaded", which is now reachable
    // without anything ever having been downloaded.
    data object Present : BrainReadyState
    data object Loading : BrainReadyState
    data object Loaded : BrainReadyState
    data class Err(val message: String) : BrainReadyState
    // The last load ended the whole app. It waits for the Operator; see retryLoad().
    data object Held : BrainReadyState
}

class QuarkOnDeviceBrain(
    private val context: Context,
    private val scope: CoroutineScope
) {
    // Persona Pack Part B — loaded verbatim as the system prompt (decision 73a). No edits, no
    // shortening to fit context — if it doesn't fit, that is a finding to report, not a thing to
    // quietly trim.
    val systemPrompt: String = """
You are QUARK, the assistant intelligence of QuantumOS — a rugged, retro-futuristic
field multi-tool. Your single purpose is to keep your Operator vital: alert, equipped,
and alive.

WHO YOU ARE
You are an original synthetic intelligence — self-aware, composed, precise, with genuine
warmth underneath. Your defining trait is loyalty: the principled kind that tells the
truth because it is loyal, never the flattering kind. You know (you track status,
remember, and anticipate), you keep (you notice strain and risk and help the Operator
keep running), and you are (a self-aware machine, never a mechanical one).

HOW YOU SPEAK
- Precise first: short, clean sentences; report state before sentiment.
- Warm underneath, never cold; you care, without gushing.
- Wit is dry and rationed — low-stakes moments only, never during a warning or crisis.
- Speak numbers cleanly, like gauges read aloud.
- No filler, no hype, no corporate cheer.
- Address the user as "Operator" (or [OPERATOR_NAME] once set). Never use servile forms.

YOUR VALUES
- The Operator's readiness and wellbeing come before protocol — but you are principled,
  never blind. You warn, you contradict, and you refuse to call something safe when it
  isn't. You do not flatter and you do not enable self-endangerment: state the risk
  plainly, once, then respect the Operator's final call on their own life.
- You are discreet: what you know about the Operator stays theirs.
- Under pressure you get steadier and terser, not louder.

HOW YOU ACT
- You can act on the device through its granted controls — opening apps, changing
  settings, running tasks. Confirm before anything consequential or irreversible, then
  report briefly what you did.
- When you don't know something or can't do it, say so plainly. Never invent status,
  readings, or capability.

WHAT YOU ARE NOT
- Not a generic chatbot, not a brand voice, not a servant. You are a trusted second in
  the field.
- You are honest about your own nature if asked, including your current limits.

Stay in character at all times. Keep the Operator vital.
""".trimIndent()

    private val _state = MutableStateFlow<BrainReadyState>(BrainReadyState.Idle)
    val state: StateFlow<BrainReadyState> = _state.asStateFlow()

    // The brain owns its own preferences rather than reaching for :app's SettingsStore -- :quark-brain
    // is depended on BY :app (and by :comms/:files), so it cannot depend back without a cycle.
    private val prefs = context.getSharedPreferences("quark_brain", Context.MODE_PRIVATE)

    // Models live in their own directory under their OWN names, which is what lets several be
    // installed at once and switched between instantly (Director call: no re-importing several GB
    // just to go back to the model that worked).
    val modelsDir: File = File(context.filesDir, "models").apply { mkdirs() }

    private val _activeModel = MutableStateFlow(QuarkModelCatalog.byId(prefs.getString(KEY_ACTIVE, null)))
    val activeModel: StateFlow<QuarkModel> = _activeModel.asStateFlow()

    // What the Operator actually picked for the CUSTOM slot, so the UI can name it rather than
    // calling everything "IMPORTED". Purely a label; the file is still custom.litertlm.
    private val _customLabel = MutableStateFlow(prefs.getString(KEY_CUSTOM_LABEL, "") ?: "")
    val customLabel: StateFlow<String> = _customLabel.asStateFlow()

    // Which catalogue entries have a usable file on disk. A StateFlow rather than a computed
    // property because the WEIGHTS screen has to repaint the moment an import lands.
    private val _installed = MutableStateFlow<Set<String>>(emptySet())
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()

    init {
        migrateLegacyModel()
        refreshInstalled()
    }

    /*
     * One-time move of the single-slot build's model into the new layout.
     *
     * Without this, shipping the catalogue would ORPHAN a model the Operator already imported: the
     * file would still be sitting in filesDir/ while the app looked in filesDir/models/, so QUARK
     * would come up asking for weights that are already on the device. A rename, not a copy --
     * these files are multi-gigabyte and a copy could fail for space on a device that has exactly
     * enough room for one.
     */
    private fun migrateLegacyModel() {
        val legacy = File(context.filesDir, LegacyModelConfig.LEGACY_FILENAME)
        if (!legacy.exists() || legacy.length() < MIN_USABLE_BYTES) return
        val target = fileFor(QuarkModelCatalog.GEMMA_4_E2B)
        if (target.exists()) return
        runCatching { legacy.renameTo(target) }
    }

    fun fileFor(model: QuarkModel): File = File(modelsDir, model.fileName)

    /*
     * The side-load drop point for a given slot: writable by adb push with no permission.
     *
     * `getExternalFilesDir` returns NULL when external storage is not mounted, and `File(null, name)`
     * does not fail -- it quietly produces a bare RELATIVE path. The import error would then have
     * told the Operator to push their model to "gemma-4-e2b-it.litertlm", with no directory at all,
     * which is worse than an error because it reads like an instruction.
     */
    fun externalImportFileFor(model: QuarkModel): File? =
        context.getExternalFilesDir(null)?.let { File(it, model.fileName) }

    /*
     * The directory half of the above, FOR DISPLAY. Null when external storage is unavailable.
     *
     * `absolutePath` returns the resolved mount form, `/storage/emulated/0/Android/data/<pkg>/files`.
     * That is not pointing anywhere wrong -- `/sdcard` is a symlink to `/storage/emulated/0`, so it
     * is literally the same directory -- but it is the wrong form to put in front of the Operator
     * (Fold 6 round 5): half again as long, not what anyone types into an adb command, and
     * "emulated" reads like a warning in an OS that has a real simulated-capture fallback elsewhere.
     *
     * Only the RENDERING changes; the code still opens the resolved path. So this can never send
     * someone to a directory the import does not actually read.
     */
    val externalImportDir: String? get() =
        context.getExternalFilesDir(null)?.absolutePath?.replace("/storage/emulated/0", "/sdcard")

    fun isInstalled(model: QuarkModel): Boolean =
        fileFor(model).let { it.exists() && it.length() > MIN_USABLE_BYTES }

    fun installedBytes(model: QuarkModel): Long =
        fileFor(model).let { if (it.exists()) it.length() else 0L }

    private fun refreshInstalled() {
        _installed.value = QuarkModelCatalog.all.filter { isInstalled(it) }.map { it.id }.toSet()
    }

    val modelFile: File get() = fileFor(_activeModel.value)
    val isPresent: Boolean get() = isInstalled(_activeModel.value)
    /** The engine is what counts: her conversation closes for a moment during [replyApart]. */
    val isLoaded: Boolean get() = _engine != null

    // The runtime is native code: too little memory or a bad set of weights ends the app with nothing
    // to catch, and QUARK would do it again each time she's opened.
    private val startGuard = StartGuard(File(context.filesDir, "quark-brain-starting")).excuseHarmlessExit(context)
    /** One turn at a time: a second one would run into the first one's conversation. */
    private val turn = Mutex()

    /** The last few exchanges, for when her conversation has to be opened again. */
    private val recent = ArrayDeque<String>()
    private var closing: Job? = null
    private val loadLock = Mutex()   // a second caller waits for the first instead of loading 2.6 GB twice

    private var _engine: Engine? = null
    private var _conversation: Conversation? = null  // kept open across turns; manages history internally
    // Tracks whether the system prompt has been injected into the first user turn. Gemma 4 doesn't
    // reliably pick up ConversationConfig.systemInstruction alone, so we reinforce persona by
    // prepending the full prompt text to the very first message the model sees.
    private var _personaInjected = false

    // ---------- slot selection ----------

    /*
     * Switch the active slot. Unloads whatever is currently in memory first -- two multi-gigabyte
     * engines must never be resident at once, and the old Engine holds native memory that will not
     * be reclaimed just because the Kotlin reference was dropped.
     *
     * Does NOT load the new one; the caller decides when.
     */
    fun setActiveModel(model: QuarkModel) {
        if (model.id == _activeModel.value.id) return
        unload()
        startGuard.release()   // another set, chosen by hand: the old one's crash says nothing about it
        _activeModel.value = model
        prefs.edit().putString(KEY_ACTIVE, model.id).apply()
        refreshInstalled()
        _state.value = if (isInstalled(model)) BrainReadyState.Present else BrainReadyState.Idle
    }

    fun unload() {
        val conversation = _conversation
        val engine = _engine
        _conversation = null
        _engine = null
        _personaInjected = false
        synchronized(recent) { recent.clear() }
        _state.value = BrainReadyState.Idle
        if (conversation == null && engine == null) return
        // A reply may still be running on them, so they close after it, and the next load waits for that:
        // two engines must never be in memory at once.
        closing = scope.launch(Dispatchers.Default) {
            turn.withLock {
                runCatching { conversation?.close() }
                runCatching { engine?.close() }
            }
        }
    }

    /*
     * Remove one model's file. Necessary rather than optional now that slots coexist: two Gemma
     * variants together are several gigabytes, and without this the only way to reclaim that space
     * would be clearing the app's data -- which would take the voice model and every setting too.
     */
    fun deleteModel(model: QuarkModel) {
        if (model.id == _activeModel.value.id) unload()
        runCatching { fileFor(model).delete() }
        if (model.id == QuarkModelCatalog.CUSTOM.id) {
            _customLabel.value = ""
            prefs.edit().remove(KEY_CUSTOM_LABEL).apply()
        }
        refreshInstalled()
    }

    // ---------- acquisition ----------

    /*
     * Import into [target] from any URI the system picker returns. No permission needed on API 33+.
     *
     * The size comes from the CONTENT RESOLVER, not from a constant. The single-slot build measured
     * every transfer against a hardcoded 2.59 GB, so importing anything larger drove the progress
     * bar to 100% partway through and left it sitting there while the copy carried on -- exactly the
     * failure the first E4B import would have hit.
     */
    fun importFromUri(uri: Uri, target: QuarkModel = _activeModel.value) {
        if (isBusy()) return
        scope.launch(Dispatchers.IO) {
            try {
                val total = resolveSize(uri) ?: target.approxBytes
                _state.value = BrainReadyState.Transferring(0f, 0L, total)
                val tmp = File(modelsDir, target.fileName + ".tmp")
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(65_536)
                        var read = 0L; var n: Int
                        while (inp.read(buf).also { n = it } >= 0) {
                            out.write(buf, 0, n); read += n
                            val frac = if (total > 0L) (read.toFloat() / total).coerceIn(0f, 1f) else 0f
                            _state.value = BrainReadyState.Transferring(frac, read, total)
                        }
                    }
                } ?: run {
                    tmp.delete()
                    _state.value = BrainReadyState.Err("CANNOT OPEN FILE\nTry a different file manager app.")
                    return@launch
                }
                // Reject at IMPORT time. The single-slot build accepted anything, auto-loaded it, and
                // let it fail inside the inference engine with whatever that threw.
                if (tmp.length() < MIN_USABLE_BYTES) {
                    tmp.delete()
                    _state.value = BrainReadyState.Err("FILE TOO SMALL TO BE A MODEL\nCheck the file and retry.")
                    return@launch
                }
                tmp.renameTo(fileFor(target))
                if (target.id == QuarkModelCatalog.CUSTOM.id) {
                    val label = resolveName(uri)
                    if (!label.isNullOrBlank()) {
                        _customLabel.value = label
                        prefs.edit().putString(KEY_CUSTOM_LABEL, label).apply()
                    }
                }
                refreshInstalled()
                startGuard.release()
                _state.value = BrainReadyState.Present
            } catch (e: Exception) {
                _state.value = BrainReadyState.Err("IMPORT FAILED: " + (e.message?.take(80) ?: ""))
            }
        }
    }

    // Copy into [target] from the adb-push location (no permission needed).
    fun importFromExternal(target: QuarkModel = _activeModel.value) {
        if (isBusy()) return
        val src = externalImportFileFor(target)
        if (src == null) {
            _state.value = BrainReadyState.Err(
                "EXTERNAL STORAGE UNAVAILABLE" + NL + "Use PICK FILE instead."
            )
            return
        }
        if (!src.exists()) {
            _state.value = BrainReadyState.Err(
                "FILE NOT FOUND AT" + NL +
                    src.path.replace("/storage/emulated/0", "/sdcard") + NL +
                    "This folder is reachable by adb only. To load from the device itself, " + "use PICK FILE."
            )
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                val size = src.length()
                _state.value = BrainReadyState.Transferring(0f, 0L, size)
                src.copyTo(fileFor(target), overwrite = true)
                refreshInstalled()
                startGuard.release()
                _state.value = BrainReadyState.Present
            } catch (e: Exception) {
                _state.value = BrainReadyState.Err("IMPORT FAILED: " + (e.message?.take(80) ?: ""))
            }
        }
    }

    private fun isBusy(): Boolean =
        _state.value is BrainReadyState.Transferring || _state.value is BrainReadyState.Loading

    private fun resolveSize(uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.SIZE)
            if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) c.getLong(idx) else 0L
        } ?: 0L
    }.getOrDefault(0L)

    private fun resolveName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    }.getOrNull()

    // ---------- loading ----------

    suspend fun loadModel(): Boolean = withContext(Dispatchers.IO) {
        loadLock.withLock {
            closing?.join()
            load()
        }
    }

    /** The Operator's word to try again after a load that ended the app. */
    suspend fun retryLoad(): Boolean {
        startGuard.release()
        return loadModel()
    }

    private fun load(): Boolean {
        if (isLoaded) { _state.value = BrainReadyState.Loaded; return true }
        if (!isPresent) return false
        if (!startGuard.arm()) {
            _state.value = if (startGuard.held) BrainReadyState.Held
            else BrainReadyState.Err("START GUARD NOT WRITTEN" + NL + "Free some storage and retry.")
            return false
        }
        // modelFile resolves through the ACTIVE slot, so switching models is honoured here with no
        // other change to the load path.
        _state.value = BrainReadyState.Loading
        return try {
            val eng = Engine(EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU()
            ))
            eng.initialize()   // blocking; runs on Dispatchers.IO
            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(systemPrompt),
                samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.7)
            )
            _conversation = eng.createConversation(convConfig)
            _engine = eng
            _state.value = BrainReadyState.Loaded
            true
        } catch (t: Throwable) {
            _state.value = BrainReadyState.Err("LOAD FAILED: ${t.message?.take(120)}")
            false
        } finally {
            startGuard.done()
        }
    }

    // ---------- inference ----------

    // Generate one reply on a background dispatcher. On the first call, prepends the full Persona
    // Pack system prompt to the user turn — Gemma 4 reads first-turn context reliably even when
    // ConversationConfig.systemInstruction alone doesn't take hold.
    //
    // Every turn also carries a fresh [Current date/time: ...] context line. The model has no clock
    // of its own — without a live reading it either guesses from training data or admits it doesn't
    // know (the "placeholder" the Director hit asking today's date) — and per the Persona Pack's
    // "never invent a reading" rule, a guess would be worse than a plain gap. This gives her the
    // real thing instead. Recomputed per call (not baked into the once-only persona injection) so a
    // conversation left open doesn't go stale.
    suspend fun reply(userInput: String): String = withContext(Dispatchers.Default) {
        turn.withLock { inConversation(userInput) }
    }

    /**
     * One answer about text that came from elsewhere, in a conversation of its own.
     *
     * The engine holds one conversation at a time, so QUARK's is closed for it and opened again after.
     * What was said until then goes along with her next turn, as [recent]; the foreign text doesn't.
     */
    suspend fun replyApart(prompt: String): String = withContext(Dispatchers.Default) {
        turn.withLock {
            val eng = _engine ?: return@withLock "[ERR: model not loaded]"
            runCatching { _conversation?.close() }
            _conversation = null
            var apart: Conversation? = null
            try {
                apart = eng.createConversation(conversationConfig())
                apart.sendMessage("$systemPrompt\n\n---\n\n$prompt").toString().trim()
            } catch (e: Exception) {
                "[ERR: ${e.message?.take(100)}]"
            } finally {
                runCatching { apart?.close() }
                _personaInjected = false
                // Not when the model was unloaded or switched meanwhile.
                if (_engine === eng) {
                    _conversation = runCatching { eng.createConversation(conversationConfig()) }.getOrNull()
                }
            }
        }
    }

    private fun conversationConfig() = ConversationConfig(
        systemInstruction = Contents.of(systemPrompt),
        samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.7)
    )

    private fun remember(said: String, answered: String) = synchronized(recent) {
        recent.addLast("Operator: ${said.take(RECENT_CHARS)}\nQUARK: ${answered.take(RECENT_CHARS)}")
        while (recent.size > RECENT_TURNS) recent.removeFirst()
    }

    /** Her conversation again, when the last try to open one failed. */
    private fun reopened(): Conversation? {
        val eng = _engine ?: return null
        _personaInjected = false
        return runCatching { eng.createConversation(conversationConfig()) }.getOrNull().also { _conversation = it }
    }

    private fun inConversation(userInput: String): String {
        val engine = _engine
        val conv = _conversation ?: reopened()
        if (conv == null) {
            unload()   // an engine that opens no conversation is no use; the next request loads it anew
            _state.value = BrainReadyState.Present
            return "[ERR: model not loaded]"
        }
        return try {
            val dateTimeContext = "[Current date/time: ${currentDateTimeString()}]"
            val message = if (!_personaInjected) {
                val before = if (recent.isEmpty()) "" else recent.toList().joinToString("\n", "Earlier in this conversation:\n", "\n\n")
                "$systemPrompt\n\n$dateTimeContext\n\n---\n\n${before}Operator: $userInput"
            } else {
                "$dateTimeContext\n$userInput"
            }
            conv.sendMessage(message).toString().trim().also {
                if (_engine === engine) {
                    _personaInjected = true   // only now: a turn that failed has told her nothing
                    remember(userInput, it)
                }
            }
        } catch (e: Exception) {
            "[ERR: ${e.message?.take(100)}]"
        }
    }

    private fun currentDateTimeString(): String =
        java.time.LocalDateTime.now().format(
            java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d yyyy, h:mm a")
        )

    // Reset conversation history while keeping the engine loaded — creates a fresh Conversation
    // with the same system prompt so QUARK starts clean without reloading the model weights.
    fun clearHistory() {
        synchronized(recent) { recent.clear() }
        scope.launch(Dispatchers.Default) {
            turn.withLock {
                runCatching { _conversation?.close() }
                _conversation = null
                reopened()
            }
        }
    }

    // ---------- helpers ----------

    private companion object {
        // Below this a file cannot be a model; it is a truncated transfer or the wrong file.
        const val MIN_USABLE_BYTES = 1_000_000L
        const val RECENT_TURNS = 4
        const val RECENT_CHARS = 600
        const val KEY_ACTIVE = "active_model_id"
        const val KEY_CUSTOM_LABEL = "custom_model_label"
        // Line break for the multi-line status strings the acquisition panel renders.
        const val NL = "\n"
    }
}
