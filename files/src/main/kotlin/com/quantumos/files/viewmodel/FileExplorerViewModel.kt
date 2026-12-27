package com.quantumos.files.viewmodel

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quantumos.appshell.SoundRuntime
import com.quantumos.core.SoundCue
import com.quantumos.appshell.PhosphorHueRuntime
import com.quantumos.appshell.QuantumStateRuntime
import com.quantumos.core.AiAssistBridge
import com.quantumos.core.AiAssistResult
import com.quantumos.core.DeploymentRegions
import com.quantumos.core.DistressCheck
import com.quantumos.core.PhosphorHue
import com.quantumos.core.QuarkIntent
import com.quantumos.core.ScriptedLineLibrary
import com.quantumos.quarkbrain.QuarkBrainProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import android.net.Uri
import com.quantumos.files.storage.ArchiveBackend
import com.quantumos.files.storage.READ_ONLY
import com.quantumos.files.storage.SafBackend
import com.quantumos.files.storage.SafeWrite
import com.quantumos.files.storage.StorageBackend
import com.quantumos.files.storage.TextCodec
import com.quantumos.files.storage.TextEncoding
import com.quantumos.files.storage.WriteResult

/*
 * FileExplorerViewModel -- ported from the standalone QuantumFiles repo's viewmodel of the same
 * name (Core Apps Fix-Pass, Decision 86). Real java.io.File domain logic (the four seeded
 * FIELD-LOGS/CAPTURES/COMMS-CACHE/MAPS folders under context.filesDir/QUANTUM, generic mkdir/
 * writeText/deleteRecursively/listFiles calls, the terminal-emulator ls/cd/cat/rm commands) is
 * kept intact -- taxonomy enforcement is explicitly NOT added (Director ruling, fix-pass §5).
 *
 * Both Gemini-backed features from the standalone app -- the "DECRYPT AI" file-analysis call and
 * the QUARK co-pilot chat call -- read a live BuildConfig.GEMINI_API_KEY over INTERNET. Neither is
 * reachable from a docked library module without new secrets plumbing this launcher never had, and
 * this module's build.gradle.kts carries no INTERNET permission / network dependency at all (fix-
 * pass §6). Both call sites are rewired onto the shared com.quantumos.core.AiAssistBridge contract
 * instead. QUARK Brain Promotion (Decision 88): the default arg below now resolves
 * QuarkBrainProvider.bridge(application) -- the real, shared on-device brain -- instead of the
 * NotYetWiredAiAssistBridge placeholder, exactly the one-line swap this class doc used to describe
 * as a to-do. This module still carries no network dependency of its own; the brain's own weights
 * acquisition (if any) happens through the launcher's Assistant View, not from here.
 *
 * AndroidViewModel because file-explorer state needs an Application Context for filesDir access,
 * same as the standalone app (platform rule: state lives in a ViewModel, not composition).
 *
 * Stealth and beacon are the unit's own, reached through QuantumStateRuntime.
 */

enum class QuarkChatState { IDLE, SCAN, HAPPY, WARN }

data class FileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val permissions: String = "RW-X",
    val integrity: Int = 95
)

data class ChatMessage(
    val sender: String,
    val text: String,
    val isUser: Boolean,
    val timestamp: String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
)

class FileExplorerViewModel @JvmOverloads constructor(
    application: Application,
    private val aiAssistBridge: AiAssistBridge = QuarkBrainProvider.bridge(application)
) : AndroidViewModel(application) {

    // --- System UI / theme state ---
    // activeHue mirrors PhosphorHueRuntime (Core Apps Polish Pass, Item 2) -- the one process-wide
    // live source of truth every docked module + CONFIG + the launcher shares, kept as Compose
    // snapshot state (rather than a StateFlow FILES' own screens collect) so `viewModel.activeHue`
    // keeps working exactly as every existing call site already reads it.
    var activeHue by mutableStateOf(PhosphorHue.GREEN)
        private set
    private val stealthMode: Boolean get() = QuantumStateRuntime.masterState.value.environment.isStealthMode
    private val beaconActive: Boolean get() = QuantumStateRuntime.masterState.value.environment.isBeaconActive

    // --- Device vitals (local simulation, same as the standalone app) ---
    var batteryLevel by mutableStateOf(100)
        private set
    var signalStrength by mutableStateOf(85)
        private set
    var coreTemperature by mutableStateOf(37)
        private set
    var uptimeString by mutableStateOf("00:00:00")
    private var uptimeJob: Job? = null
        private set
    var readinessScore by mutableStateOf(100)
        private set

    // --- File explorer state ---
    private val context = getApplication<Application>().applicationContext
    private val rootDirectory = File(context.filesDir, "QUANTUM")

    /*
     * Two storage roots (round 7, Director call).
     *
     * ARCHIVE is the original app-private corpus, unchanged -- FILES still OPENS on it, so first
     * launch is exactly as it was and no permission is demanded before the module is useful.
     * DEVICE is real storage through the Storage Access Framework, and only exists once the Operator
     * has granted a tree.
     *
     * Everything below this point talks to a `StorageBackend` and never to `java.io.File` again.
     * That is not tidiness: shared storage on Android 11+ is simply not reachable as a file path, so
     * the two roots cannot share one implementation. See StorageBackend.kt.
     */
    private val prefs = context.getSharedPreferences("files_module", Context.MODE_PRIVATE)

    private val archive = ArchiveBackend(rootDirectory)

    private val rescueDir = File(rootDirectory, "RESCUED")

    private var safBackend: SafBackend = SafBackend(context, loadGrantedTree(), rescueDir)

    private val _deviceRootGranted = MutableStateFlow(safBackend.isAvailable)
    val deviceRootGranted: StateFlow<Boolean> = _deviceRootGranted.asStateFlow()

    private val _useDeviceRoot = MutableStateFlow(false)
    val useDeviceRoot: StateFlow<Boolean> = _useDeviceRoot.asStateFlow()

    private val backend: StorageBackend
        get() = if (_useDeviceRoot.value && safBackend.isAvailable) safBackend else archive

    val activeRootLabel: String get() = backend.label

    /** Asked once for each folder that's opened. Asking while drawing means asking storage each time. */
    var activeRootWritable by mutableStateOf(true)
        private set

    private fun loadGrantedTree(): Uri? =
        prefs.getString(KEY_TREE, null)?.let { runCatching { Uri.parse(it) }.getOrNull() }

    /*
     * Called after the system folder picker returns. The persistable permission grant is the whole
     * point: without `takePersistableUriPermission` the tree is readable for this process only and
     * FILES would forget the Operator's storage every cold start.
     */
    fun onDeviceTreeGranted(uri: Uri) = orAskFirst {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        prefs.edit().putString(KEY_TREE, uri.toString()).apply()
        safBackend = SafBackend(context, uri, rescueDir)
        _deviceRootGranted.value = safBackend.isAvailable
        if (safBackend.isAvailable) {
            _useDeviceRoot.value = true
            _currentPath.value = backend.rootId()
            forgetDocument()
            loadFiles()
            logTerminal("DEVICE ROOT MOUNTED" + if (!safBackend.isWritable) " (READ-ONLY)" else "")
            triggerQuarkFeedback(QuarkChatState.HAPPY, "Device storage mounted, Operator.")
        } else {
            triggerQuarkFeedback(QuarkChatState.WARN, "That location could not be mounted.")
        }
    }

    fun setUseDeviceRoot(useDevice: Boolean) {
        if (useDevice && !safBackend.isAvailable) return
        orAskFirst {
            _useDeviceRoot.value = useDevice
            _currentPath.value = backend.rootId()
            forgetDocument()
            loadFiles()
        }
    }

    private val _currentPath = MutableStateFlow("")
    val currentPath: StateFlow<String> = _currentPath.asStateFlow()

    /** Breadcrumb for the header — the backend owns how a location is spelled. */
    var displayPath by mutableStateOf("")
        private set

    /** Whether there is anywhere to go up TO. The backend owns the root containment rule. */
    val canNavigateUp: Boolean get() = backend.parentOf(_currentPath.value) != null

    private val _files = MutableStateFlow<List<FileItem>>(emptyList())
    val files: StateFlow<List<FileItem>> = _files.asStateFlow()

    var selectedFile by mutableStateOf<FileItem?>(null)
        private set
    var fileContentText by mutableStateOf("")
    var isEditingFile by mutableStateOf(false)
        private set

    /** Reading a folder. Without it, a slow folder reads as an empty one. */
    var isListing by mutableStateOf(false)
        private set

    /** Whether the open document can be written back exactly. */
    var isDocumentEditable by mutableStateOf(false)
        private set
    var isSaving by mutableStateOf(false)
        private set

    /** Why the last save didn't happen. The edits are still on screen while this is set. */
    var saveProblem by mutableStateOf<String?>(null)
        private set

    /** Shown over the grid until the next folder or file is opened. */
    var openProblem by mutableStateOf<String?>(null)
        private set

    // The folder that _files shows. A different one starts empty, never with the last one's files.
    private var listedDir: String? = null
    private var listing: Job? = null
    private var opening: Job? = null
    private var batteryReceiver: BroadcastReceiver? = null

    // What storage holds for the open document, to tell whether there is anything to lose.
    private var savedText = ""
    private var savedEncoding = TextCodec.UTF8
    val hasUnsavedEdits: Boolean get() = isEditingFile && fileContentText != savedText

    /** The note being typed in ALLOCATE FILE. It stays until its file exists. */
    var newNoteName by mutableStateOf("")
    var newNoteText by mutableStateOf("")
    var isNoteOpen by mutableStateOf(false)
    private val hasUnsavedNote: Boolean get() = newNoteText.isNotBlank()

    /** Why ALLOCATE FILE was refused. The note is still in the dialog while this is set. */
    var noteProblem by mutableStateOf<String?>(null)
        private set

    /** Something only the Operator can decide. The screen shows it over everything else. */
    class Question(
        val title: String,
        val message: String,
        val no: String,
        val yes: String,
        val onNo: () -> Unit,
        val onYes: () -> Unit,
    )

    var question by mutableStateOf<Question?>(null)
        private set

    /** One question at a time: a second one must not take the place of the one being answered. */
    private fun ask(
        title: String, message: String, no: String, yes: String, onNo: () -> Unit = {}, onYes: () -> Unit,
    ) {
        if (question == null) question = Question(title, message, no, yes, onNo, onYes)
        else logTerminal("Not done: another question is waiting for an answer.")
    }

    fun answer(yes: Boolean) {
        val asked = question ?: return
        question = null
        if (yes) asked.onYes() else asked.onNo()
    }

    /** Runs [action], or asks first when it would throw edits away. */
    fun orAskFirst(action: () -> Unit) {
        if (!hasUnsavedEdits) return action()
        ask(
            "UNSAVED EDITS", "'${selectedFile?.name.orEmpty()}' HAS EDITS THAT AREN'T SAVED. DISCARD THEM?",
            no = "KEEP EDITING", yes = "DISCARD",
        ) {
            fileContentText = savedText
            dropDraft(DOCUMENT)
            action()
        }
    }

    val hasSomethingToLose: Boolean get() = hasUnsavedEdits || hasUnsavedNote

    /** For leaving FILES, which would lose a typed note as well. */
    fun orAskBeforeLeaving(leave: () -> Unit) = orAskFirst {
        if (!hasUnsavedNote) {
            leave()
        } else {
            ask(
                "UNSAVED NOTE", "A NOTE IN ALLOCATE FILE ISN'T SAVED. DISCARD IT?",
                no = "KEEP WRITING", yes = "DISCARD", onNo = { isNoteOpen = true },
            ) {
                forgetNote()
                leave()
            }
        }
    }

    private fun forgetNote() {
        newNoteName = ""
        newNoteText = ""
        isNoteOpen = false
        dropDraft(NOTE)
    }

    private fun forgetDocument() {
        opening?.cancel()
        selectedFile = null
        fileContentText = ""
        savedText = ""
        savedEncoding = TextCodec.UTF8
        isEditingFile = false
        saveProblem = null
        drafts.remove(DOCUMENT)
    }

    // Copies of unsaved text, because Android may close the app while it's in the background.
    private val drafts = HashMap<String, File>()

    /** The screen is no longer visible. Text that isn't saved goes to ARCHIVE/RESCUED. */
    fun keepDrafts() {
        if (hasUnsavedEdits) keepDraft(DOCUMENT, selectedFile?.name ?: "file", fileContentText)
        if (hasUnsavedNote) keepDraft(NOTE, newNoteName.trim().takeIf { TerminalArgs.isPlainName(it) } ?: "note", newNoteText)
    }

    private fun keepDraft(slot: String, name: String, text: String) {
        val file = drafts[slot]
            ?: File(rescueDir.apply { mkdirs() }, "${System.currentTimeMillis()}-draft-${name.takeLast(60)}")
        if (SafeWrite.replace(file, text.toByteArray())) drafts[slot] = file
    }

    private fun dropDraft(slot: String) {
        drafts.remove(slot)?.delete()
    }

    /** How many texts wait in ARCHIVE/RESCUED from an earlier time. */
    var rescuedCount by mutableStateOf(0)
        private set

    // --- Command terminal state ---
    private val _terminalHistory = MutableStateFlow<List<String>>(emptyList())
    val terminalHistory: StateFlow<List<String>> = _terminalHistory.asStateFlow()
    var terminalInput by mutableStateOf("")

    // --- AI assist state (bridge-backed; see class doc) ---
    var aiLoading by mutableStateOf(false)
        private set
    // Set only for a genuine AiAssistResult.Answer -- null while the bridge is not yet wired.
    var aiResultText by mutableStateOf<String?>(null)
        private set
    // Set for AiAssistResult.Unavailable -- rendered as a clearly-styled offline/standby state.
    var aiUnavailableReason by mutableStateOf<String?>(null)
        private set
    /** Help lines for a document that asked for them. Nothing the model says later may cover these. */
    var aiHelp by mutableStateOf<String?>(null)
        private set
    var thinkingLogState by mutableStateOf<String?>(null)
        private set

    // --- QUARK co-pilot chat state (Files' own in-app dialogue, distinct from the real launcher
    // QUARK assistant -- also bridge-backed, see class doc) ---
    var quarkState by mutableStateOf(QuarkChatState.IDLE)
        private set
    private val _quarkConversation = MutableStateFlow<List<ChatMessage>>(emptyList())
    val quarkConversation: StateFlow<List<ChatMessage>> = _quarkConversation.asStateFlow()

    init {
        setupDirectories()
        rescuedCount = rescueDir.list()?.size ?: 0
        navigateToDir("")
        monitorBattery()
        logTerminal("QuantumOS FILES access system loaded.")
        logTerminal("Terminal initialized. Type 'help' for field protocols.")

        PhosphorHueRuntime.init(application)
        activeHue = PhosphorHueRuntime.activeHue.value
        viewModelScope.launch {
            PhosphorHueRuntime.activeHue.collect { activeHue = it }
        }
    }

    // --- Navigation & core file system ---
    private fun setupDirectories() {
        if (!rootDirectory.exists()) {
            rootDirectory.mkdirs()
        }

        // Taxonomy: the four seeded folders, exactly as-is (fix-pass §5 -- Director ruling, not an
        // oversight). No enforcement that content stays inside these buckets.
        val folders = listOf("FIELD-LOGS", "CAPTURES", "COMMS-CACHE", "MAPS")
        folders.forEach { folderName ->
            val folder = File(rootDirectory, folderName)
            if (!folder.exists()) {
                folder.mkdirs()
            }
        }

        createPrepopulatedFile(
            "FIELD-LOGS/operator_journal_01.txt",
            "LOG DATE: 2026-07-08 // OPERATOR KEY: 0x24F\n" +
                "Day 114. Sector C-4 is completely dark. Sector power-grid failed.\n" +
                "Found weird organic residue near anomaly 44. QUARK scans confirm molecular decay.\n" +
                "Thermal emissions are highly unstable. Advise complete avoidance of sector C-4."
        )

        createPrepopulatedFile(
            "FIELD-LOGS/anomaly_44_threat_report.txt",
            "CLASSIFIED // FIELD RECON INTELLIGENCE\n" +
                "ANOMALY-44 threat vector: HIGH.\n" +
                "Core temperature is fluctuating by 40 degrees Celsius per hour.\n" +
                "Radio emissions match the Kokoro frequency modulation. DO NOT ENGAGE.\n" +
                "Operatives must switch to STEALTH MODE immediately when entering the visual cone."
        )

        createPrepopulatedFile(
            "CAPTURES/signal_dump_b3.log",
            "TIME_STAMP: 23:25:10 // FREQUENCY: 443.20MHz\n" +
                "0xFF34AA99: SIGNAL STRENGTH DEGRADED.\n" +
                "Retrying relay bridge... 12% decrypted...\n" +
                "Decrypted phrase fragment: 'we kept the watch... the light is on.'\n" +
                "Source matches encrypted field beacon. Origin coordinates unresolved."
        )

        createPrepopulatedFile(
            "CAPTURES/telemetry_c1.dat",
            "SECTOR_GRID // RAD_RECON_LEVELS\n" +
                "01001001 01010100 00100000 01001001 01010011 00100000 01000001 01001100 01001001 01010110 01000101\n" +
                "INTEGRITY: 88%\n" +
                "RADIATION: 120mSv/h\n" +
                "WARNING: Extreme magnetic fields. Compass lock disabled."
        )

        createPrepopulatedFile(
            "COMMS-CACHE/crew_intercept_02.txt",
            "DECRYPTED INTERCEPT // SENSITIVE\n" +
                "Transmission intercepted at 23:25 UTC.\n" +
                "'If you can hear us, keep your phosphor brightness down. The Watcher sees the green glow.\n" +
                "Switch your terminal to AMBER or CYAN on your Vitality Panel immediately to minimize signature.'"
        )

        createPrepopulatedFile(
            "MAPS/sector_b3_tactical.json",
            "{\n" +
                "  \"sector\": \"B3\",\n" +
                "  \"waypoints\": [\n" +
                "    {\"lat\": 35.6895, \"lng\": 139.6917, \"label\": \"ANOMALY-44-RECON\"},\n" +
                "    {\"lat\": 35.6123, \"lng\": 139.7543, \"label\": \"FIELD-BASE-ALPHA\"}\n" +
                "  ],\n" +
                "  \"radiation_level\": \"120mSv/h\",\n" +
                "  \"integrity\": \"NOMINAL\"\n" +
                "}"
        )
    }

    private fun createPrepopulatedFile(relativePath: String, content: String) {
        val file = File(rootDirectory, relativePath)
        if (!file.exists()) {
            file.writeText(content)
        }
    }

    fun navigateToDir(subPath: String) {
        // The id is the backend's own; SAF needs the way back recorded because a document URI
        // carries no parent pointer.
        val from = _currentPath.value
        (backend as? SafBackend)?.rememberParent(subPath, from)
        _currentPath.value = subPath
        loadFiles()
    }

    fun navigateUp() {
        val parent = backend.parentOf(_currentPath.value) ?: return
        orAskFirst {
            _currentPath.value = parent
            // A document belongs to the sector it was opened from. Leaving it loaded after moving up
            // leaves the two-pane layout showing a file that is no longer in the list beside it.
            forgetDocument()
            loadFiles()
        }
    }

    /**
     * Put the open document down and go back to the sector grid.
     *
     * FOUND ON THE FOLD 6 AT CHECKPOINT BETA, and it was a dead end rather than a rough edge. On a
     * single-pane surface `ExplorerView` is literally `if (selected != null) document else grid`, so
     * opening a file REPLACED the grid — and the document had EDIT, DECRYPT AI, SAVE and ABORT but
     * nothing that meant "done". FILES had no BackHandler either (the docking convention hands back
     * to the Shell), so the system gesture finished the whole Activity and dropped the Operator on
     * HOME. Every route out of a document left the module entirely.
     *
     * Deliberately clears the text as well as the selection: `fileContentText` is the edit buffer,
     * and leaving the previous file's contents in it means the next open renders stale text for the
     * instant before the read lands.
     */
    fun closeFile() = orAskFirst { forgetDocument() }

    fun startEditing() {
        if (selectedFile != null && isDocumentEditable) isEditingFile = true
    }

    /** Go back to reading, asking first if there are edits. The document stays open. */
    fun abortEdits() = orAskFirst {
        if (isSaving) return@orAskFirst
        fileContentText = savedText
        isEditingFile = false
        saveProblem = null
    }

    private fun loadFiles() {
        val from = backend
        val dir = _currentPath.value
        listing?.cancel()
        openProblem = null
        if (dir != listedDir) {
            _files.value = emptyList()
            opening?.cancel()
        }
        isListing = true
        listing = viewModelScope.launch {
            val (path, writable, entries) = withContext(Dispatchers.IO) {
                Triple(from.displayPath(dir), from.isWritable, from.list(dir))
            }
            displayPath = path
            activeRootWritable = writable
            _files.value = entries
            rescuedCount = withContext(Dispatchers.IO) { rescueDir.list()?.size ?: 0 }
            listedDir = dir
            isListing = false
        }
    }

    // --- File manipulation operations ---
    /** Null when it was made, else the reason. */
    suspend fun createDirectory(name: String): String? = make(name) { to, dir -> to.createDir(dir, name) }

    suspend fun createNewFile(name: String, content: String): String? =
        make(name) { to, dir -> to.createFile(dir, name, content) }

    private suspend fun make(name: String, how: (StorageBackend, String) -> Boolean): String? {
        val to = backend
        val dir = _currentPath.value
        val problem = if (!TerminalArgs.isPlainName(name)) "'$name' CAN'T BE USED AS A NAME"
        else withContext(Dispatchers.IO) {
            when {
                !to.isWritable -> "THIS ROOT IS READ-ONLY"
                to.childId(dir, name) != null -> "'$name' EXISTS ALREADY"
                !how(to, dir) -> "STORAGE REFUSED '$name'"
                else -> null
            }
        }
        if (problem == null) {
            loadFiles()
            logTerminal("CREATED: $name")
            triggerQuarkFeedback(QuarkChatState.HAPPY, "Created '$name' successfully.")
        } else {
            logTerminal("NOT CREATED: $problem")
            triggerQuarkFeedback(QuarkChatState.WARN, "Could not create '$name'.")
        }
        return problem
    }

    fun saveNewNote() {
        if (isSaving || newNoteName.isBlank()) return
        val text = newNoteText
        isSaving = true
        viewModelScope.launch {
            noteProblem = createNewFile(newNoteName.trim(), text)
            isSaving = false
            if (noteProblem == null && newNoteText == text) forgetNote()
        }
    }

    fun closeNote() {
        isNoteOpen = false
        noteProblem = null
    }

    /** Saves the open document. The editor closes only once the file is known to hold the text. */
    fun saveOpenFile() = saveOpenFileAs(savedEncoding)

    private fun saveOpenFileAs(encoding: TextEncoding) {
        val document = selectedFile ?: return
        if (isSaving) return
        val content = fileContentText
        val bytes = TextCodec.encode(content, encoding)
        if (bytes == null && encoding.charset == Charsets.UTF_8) {
            saveProblem = "IT HOLDS HALF A CHARACTER"
            return
        }
        if (bytes == null) {
            ask(
                "OTHER LETTERS",
                "THIS FILE IS ${encoding.label}, WHICH CAN'T WRITE EVERY CHARACTER YOU TYPED. SAVE IT AS UTF-8?",
                no = "KEEP EDITING", yes = "SAVE AS UTF-8",
            ) { saveOpenFileAs(TextCodec.UTF8) }
            return
        }
        isSaving = true
        viewModelScope.launch {
            val problem = write(document, bytes)
            isSaving = false
            if (selectedFile?.path != document.path) return@launch
            saveProblem = problem
            if (problem != null) return@launch
            savedText = content
            savedEncoding = encoding
            dropDraft(DOCUMENT)
            // Typing may have gone on while it was being written.
            if (fileContentText == content) isEditingFile = false
        }
    }

    // Files that a broken save left damaged. A second refusal must not call them untouched.
    private val damaged = Collections.synchronizedSet(HashSet<String>())

    /** Null when [fileItem] now holds [content], else the reason. */
    private suspend fun write(fileItem: FileItem, content: ByteArray): String? {
        val to = backend
        val problem = withContext(Dispatchers.IO) {
            if (!to.isWritable || fileItem.permissions == READ_ONLY) return@withContext "THIS FILE IS READ-ONLY"
            when (to.writeBytes(fileItem.path, content)) {
                WriteResult.SAVED -> null.also { damaged -= fileItem.path }
                WriteResult.UNCHANGED -> if (fileItem.path in damaged) BROKEN else "STORAGE REFUSED IT, THE OLD VERSION IS UNTOUCHED"
                WriteResult.DAMAGED -> BROKEN.also { damaged += fileItem.path }
            }
        }
        if (problem == null) {
            loadFiles()
            logTerminal("EDITED FILE: ${fileItem.name} (${content.size} Bytes)")
            triggerQuarkFeedback(QuarkChatState.HAPPY, "Updated sectors for '${fileItem.name}' file.")
        } else {
            logTerminal("NOT SAVED: ${fileItem.name}. $problem")
            triggerQuarkFeedback(QuarkChatState.WARN, "Write refused for '${fileItem.name}'.")
        }
        return problem
    }

    /** `edit` in the terminal replaces a whole file, so it takes only real text and asks first. */
    private fun askToReplace(fileItem: FileItem, text: String) {
        val from = backend
        viewModelScope.launch {
            val old = withContext(Dispatchers.IO) { from.readDocument(fileItem.path) }
            val bytes = old?.takeIf { it.exact }?.let { TextCodec.encode(text, it.encoding) }
            if (bytes == null) {
                logTerminal("NOT SAVED: '${fileItem.name}' isn't text, or can't hold these characters.")
                return@launch
            }
            ask(
                "REPLACE TEXT", "REPLACE EVERYTHING IN '${fileItem.name}' (${old.text.length} CHARACTERS)?",
                no = "ABORT", yes = "REPLACE", onNo = { logTerminal("Edit of '${fileItem.name}' called off.") },
            ) {
                viewModelScope.launch {
                    if (write(fileItem, bytes) == null && fileItem.path == selectedFile?.path) openFile(fileItem)
                }
            }
        }
    }

    /** Erasing is for good, so every way to it ends here. */
    fun askToDelete(fileItem: FileItem) {
        ask(
            "PURGE SECTOR",
            "PERMANENTLY ERASE '${fileItem.name}'" + (if (fileItem.isDirectory) " AND EVERYTHING IN IT" else "") +
                " FROM $displayPath? THIS CANNOT BE UNDONE.",
            no = "ABORT", yes = "PURGE", onNo = { logTerminal("Purge of '${fileItem.name}' called off.") },
        ) { deleteFileItem(fileItem) }
    }

    private fun deleteFileItem(fileItem: FileItem) {
        val from = backend
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { from.isWritable && from.delete(fileItem.path) }
            if (deleted) {
                loadFiles()
                if (selectedFile?.path == fileItem.path) forgetDocument()
                logTerminal("DELETED: ${fileItem.name}")
                triggerQuarkFeedback(QuarkChatState.WARN, "Deleted object and purged sectors for '${fileItem.name}'.")
            } else {
                logTerminal("NOT DELETED: ${fileItem.name}")
                triggerQuarkFeedback(QuarkChatState.WARN, "Could not delete '${fileItem.name}'.")
            }
        }
    }

    fun openFile(fileItem: FileItem) {
        if (fileItem.isDirectory) return
        orAskFirst {
            val from = backend
            opening?.cancel()
            opening = viewModelScope.launch {
                val (document, writable) = withContext(Dispatchers.IO) {
                    from.readDocument(fileItem.path) to (from.isWritable && fileItem.permissions != READ_ONLY)
                }
                opening = null // Done waiting, so forgetDocument() below must not stop this.
                if (hasUnsavedEdits) return@launch // Typing began while a slow file was being read.
                if (document != null) {
                    openProblem = null
                    forgetDocument()
                    fileContentText = document.text
                    savedText = document.text
                    savedEncoding = document.encoding
                    isDocumentEditable =
                        document.exact && writable && document.text.length <= TextCodec.MAX_EDIT_CHARS
                    selectedFile = fileItem
                    triggerQuarkFeedback(QuarkChatState.IDLE, "Viewing file: ${fileItem.name}")
                } else {
                    // Real storage holds things that are not text. Say so rather than showing mojibake.
                    openProblem = "NOT TEXT, OR TOO BIG TO OPEN: ${fileItem.name}"
                    triggerQuarkFeedback(QuarkChatState.WARN, "'${fileItem.name}' is not readable as text.")
                }
            }
        }
    }

    // --- Global theme & controls ---
    fun selectHue(hue: PhosphorHue) {
        PhosphorHueRuntime.setHue(getApplication(), hue)   // activeHue updates via the init{} collector
        logTerminal("SYS_CONF: Phosphor hue changed to $hue.")
        triggerQuarkFeedback(QuarkChatState.HAPPY, "Phosphor frequency retuned to $hue.")
    }

    /** The unit's own STEALTH, not a copy of it. */
    fun toggleStealth() {
        if (!QuantumStateRuntime.isLive) {
            logTerminal("STEALTH: NOT AVAILABLE. OPEN HOME FIRST.")
            return
        }
        QuantumStateRuntime.toggleStealthMode()
        logTerminal("STEALTH: SWITCHED. VITALITY SHOWS ITS STATE.")
        recalculateReadiness()
    }

    /** The unit's own BEACON. Nothing is said about it before the lamp has answered. */
    fun toggleBeacon() {
        if (!QuantumStateRuntime.isLive) {
            logTerminal("BEACON: NOT AVAILABLE. OPEN HOME FIRST.")
            return
        }
        logTerminal("BEACON: ASKED. PLEASE STANDBY.")
        QuantumStateRuntime.askBeacon { status ->
            logTerminal("BEACON: ${status.readout}")
            recalculateReadiness()
        }
    }

    // --- Device vitals logic ---
    /*
     * The uptime readout ticks ONLY while FILES is actually in front -- FilesActivity drives this
     * from onResume/onPause. It writes a Compose state every second, so left unconditional (as it
     * was) it forced a 1 Hz recomposition for as long as this ViewModel lived, including while the
     * Operator was looking at a completely different module -- against the house rule that the unit
     * is static at rest with zero idle redraw. Gated rather than deleted: a clock the Operator is
     * LOOKING at should tick; one nobody is looking at should not exist.
     */
    fun startVitals() {
        if (uptimeJob?.isActive == true) return
        uptimeJob = viewModelScope.launch {
            while (true) {
                val ms = SystemClock.elapsedRealtime()
                val sec = (ms / 1000) % 60
                val min = (ms / (1000 * 60)) % 60
                val hr = (ms / (1000 * 60 * 60)) % 24
                uptimeString = String.format(Locale.US, "%02d:%02d:%02d", hr, min, sec)
                delay(1000)
            }
        }
    }

    /** Stop the uptime tick when FILES goes to the background. Idempotent. */
    fun stopVitals() {
        uptimeJob?.cancel()
        uptimeJob = null
    }

    private fun monitorBattery() {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                intent?.let {
                    val level = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = it.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level != -1 && scale != -1) {
                        batteryLevel = (level * 100 / scale.toFloat()).toInt()
                    }
                    // Real thermal reading, from the same broadcast, in tenths of a degree C --
                    // the exact source and conversion QuantumRuntime.readBattery() already uses, so
                    // FILES and the launcher cannot disagree about the unit's temperature. This
                    // replaces a `35 + Random.nextInt(5)` loop that invented a number every 8s "to
                    // make it dynamic and rustic": fabricated telemetry, contradicting both B4
                    // (QUARK reads the real unit) and COMMS' own rule that vitals are a static
                    // seeded snapshot, not a ticking while(true) fake-drift loop. Being broadcast-
                    // driven it also costs nothing at rest, which the loop did not.
                    val rawTemp = it.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
                    if (rawTemp > 0) coreTemperature = (rawTemp / 10f).toInt()
                    recalculateReadiness()
                }
            }
        }
        context.registerReceiver(receiver, filter)
        batteryReceiver = receiver
    }

    override fun onCleared() {
        batteryReceiver?.let { context.unregisterReceiver(it) }
        super.onCleared()
    }

    private fun recalculateReadiness() {
        // Power (battery) weighted heaviest, then signal, then temp, and affected by beacon/stealth.
        val baseScore = (batteryLevel * 0.5f + signalStrength * 0.3f + (100 - (coreTemperature - 30) * 5) * 0.2f).toInt()
        var finalScore = baseScore.coerceIn(10, 100)
        if (beaconActive) {
            finalScore -= 15
        }
        if (stealthMode) {
            finalScore += 5
        }
        readinessScore = finalScore.coerceIn(5, 100)
    }

    // --- Command terminal interface ---
    fun executeTerminalCommand(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        logTerminal("> $trimmed")
        terminalInput = ""

        val parts = trimmed.split("\\s+".toRegex())
        val command = parts[0].lowercase(Locale.US)
        val args = parts.drop(1)
        // Everything after the command, spaces kept. A file name can hold spaces.
        val rest = trimmed.substring(parts[0].length).trim()

        viewModelScope.launch { commands.withLock {
            // Right after `cd` the new folder may still be on its way. Nothing acts on the old one.
            listing?.join()
            when (command) {
                "help" -> {
                    logTerminal("QUANTUM SHELL RECON COMMANDS:")
                    logTerminal("  ls                  - List files & directories")
                    logTerminal("  cd <dir>            - Change path (use 'cd ..' to go up)")
                    logTerminal("  cat <file>          - Print file contents")
                    logTerminal("  create <file> <txt> - Create text document")
                    logTerminal("  edit <file> <txt>   - Replace document data (asks first)")
                    logTerminal("  rm <file>           - Erase document or folder (asks first)")
                    logTerminal("  decrypt <file>      - Request QUARK AI analysis")
                    logTerminal("  quark <question>    - Prompt QUARK co-pilot dialogue")
                    logTerminal("  phosphor <color>    - Switch theme (green, amber, cyan)")
                    logTerminal("  stealth             - Toggle low emissions stealth")
                    logTerminal("  beacon              - Toggle emergency beacon signal")
                    logTerminal("  clear               - Clear terminal output buffer")
                }
                "ls" -> {
                    val list = files.value
                    if (list.isEmpty()) {
                        logTerminal("Directory is empty.")
                    } else {
                        list.forEach {
                            val typeMark = if (it.isDirectory) "<DIR>" else "     "
                            val sizeStr = if (it.isDirectory) "      " else "${it.size}B"
                            logTerminal("  [${it.permissions}]  $typeMark  $sizeStr  ${it.name}")
                        }
                    }
                }
                "cd" -> {
                    if (args.isEmpty()) {
                        navigateToDir(backend.rootId())
                    } else if (args[0] == "..") {
                        navigateUp()
                    } else {
                        // Resolve the NAME against the current directory rather than treating it as
                        // a root-relative path. That is what makes `cd` work on the DEVICE root at
                        // all (document URIs cannot be built by joining strings) -- and it fixes a
                        // pre-existing archive bug where `cd sub` only ever worked from the root,
                        // because the argument was resolved against the root every time.
                        val from = backend
                        val dir = _currentPath.value
                        val childId = withContext(Dispatchers.IO) { from.childId(dir, TerminalArgs.unquote(rest)) }
                        if (childId == null) {
                            logTerminal("Error: no such directory.")
                        } else {
                            navigateToDir(childId)
                        }
                    }
                }
                "cat" -> {
                    val fileItem = entry(rest)
                    if (fileItem == null || fileItem.isDirectory) {
                        logTerminal("Error: no single file by that name.")
                    } else {
                        // Through the backend: on the DEVICE root there is no file path to open.
                        val text = documentText(fileItem)
                        if (text == null) {
                            logTerminal("Error: not readable as text.")
                        } else {
                            val lines = TextCodec.linesToShow(text)
                            logTerminal(
                                listOf("--- PRINTING: ${fileItem.name} ---") + lines.take(CAT_LINES) +
                                    if (lines.size > CAT_LINES) "--- ${lines.size - CAT_LINES} MORE LINES, OPEN IT IN EXPLORER ---"
                                    else "---------------------------------"
                            )
                        }
                    }
                }
                "create" -> {
                    val typed = TerminalArgs.nameAndText(emptyList(), rest)
                    if (typed == null) {
                        logTerminal("Syntax: create <filename.txt> <content text...>")
                    } else {
                        createNewFile(typed.first, typed.second)
                    }
                }
                "edit" -> {
                    val typed = TerminalArgs.nameAndText(files.value.map { it.name }, rest)
                    val fileItem = typed?.let { entry(it.first) }
                    when {
                        typed == null -> logTerminal("Syntax: edit <filename.txt> <new content text...>")
                        fileItem == null || fileItem.isDirectory -> logTerminal("Error: no single file by that name.")
                        fileItem.path == selectedFile?.path && isEditingFile ->
                            logTerminal("Error: '${fileItem.name}' is open in the editor.")
                        else -> askToReplace(fileItem, typed.second)
                    }
                }
                "rm" -> {
                    val fileItem = entry(rest)
                    if (rest.isBlank()) {
                        logTerminal("Error: Specify target file.")
                    } else if (fileItem == null) {
                        logTerminal("Error: no single entry by that name.")
                    } else {
                        logTerminal("Confirm the purge of '${fileItem.name}' on screen.")
                        askToDelete(fileItem)
                    }
                }
                "decrypt" -> {
                    val fileItem = entry(rest)
                    if (fileItem == null || fileItem.isDirectory) {
                        logTerminal("Error: no single document by that name.")
                    } else {
                        val text = documentText(fileItem)
                        if (text == null) {
                            logTerminal("Error: not readable as text.")
                        } else {
                            logTerminal("DECRYPT COMMAND DETECTED. QUERYING AI ASSIST BRIDGE...")
                            triggerDeepDecrypt(fileItem, text)
                        }
                    }
                }
                "quark" -> {
                    if (args.isEmpty()) {
                        logTerminal("QUARK: 'Operator, please enter a valid query.'")
                    } else {
                        val query = args.joinToString(" ")
                        logTerminal("QUARK: Querying AI assist bridge...")
                        talkToQuark(query) { reply -> logTerminal(reply.lines().map { "QUARK: $it" }) }
                    }
                }
                "phosphor" -> {
                    if (args.isEmpty()) {
                        logTerminal("Current Phosphor Hue: $activeHue")
                    } else {
                        when (args[0].lowercase(Locale.US)) {
                            "green" -> selectHue(PhosphorHue.GREEN)
                            "amber" -> selectHue(PhosphorHue.AMBER)
                            "cyan" -> selectHue(PhosphorHue.CYAN)
                            else -> logTerminal("Unknown hue. Use green, amber, or cyan.")
                        }
                    }
                }
                "stealth" -> toggleStealth()
                "beacon" -> toggleBeacon()
                "clear" -> _terminalHistory.value = emptyList()
                else -> {
                    logTerminal("Protocol command un-resolved. Type 'help' for support.")
                    triggerQuarkFeedback(QuarkChatState.WARN, "Terminal reported command failure.")
                }
            }
        } }
    }

    /** One command after the other, in the order they were typed. */
    private val commands = Mutex()

    /** The entry of this folder that [typed] names, or null when that isn't exactly one. */
    private fun entry(typed: String): FileItem? =
        TerminalArgs.match(files.value.map { it.name }, typed)?.let { name -> files.value.first { it.name == name } }

    private suspend fun documentText(fileItem: FileItem): String? {
        val from = backend
        return withContext(Dispatchers.IO) { from.readDocument(fileItem.path)?.text }
    }

    private fun logTerminal(line: String) = logTerminal(listOf(line))

    private fun logTerminal(lines: List<String>) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        _terminalHistory.value = _terminalHistory.value + lines.map { "[$time] $it" }
    }

    // --- AI assist bridge calls (Core Apps Fix-Pass, Decision 86 -- see class doc) ---
    /*
     * FILES speaks through QUARK, so it sounds like her too.
     *
     * TWENTY-TWO CALL SITES route through this one function, which is why the cue belongs HERE and
     * not at each of them. Her three wordless chirps have been in the sound bank since M6 and this
     * module never played one; wiring the vocabulary rather than the call sites is the same move that
     * gave every button in the OS a click at once.
     *
     * The mapping is direct because the states already match the palette: her posture IS the cue.
     * SCAN is deliberately silent here -- it means "working", it is set repeatedly during a deep
     * decrypt's stepped log, and chirping on each step would turn a status into a stutter.
     */
    private fun triggerQuarkFeedback(state: QuarkChatState, message: String) {
        quarkState = state
        when (state) {
            QuarkChatState.HAPPY -> SoundRuntime.play(SoundCue.CHIRP_HAPPY)
            QuarkChatState.WARN -> SoundRuntime.play(SoundCue.CHIRP_WARN)
            else -> Unit
        }
        _quarkConversation.value = _quarkConversation.value + ChatMessage("QUARK", message, false)
    }

    /** The banked reply and the help lines. FILES doesn't know the deployment region, so it shows both. */
    private fun helpLines(): String {
        val reply = ScriptedLineLibrary().respond(QuarkIntent.DISTRESS, mapOf("operator" to "Operator")).text
        return "$reply\n\nJAPAN\n${DeploymentRegions.JAPAN}\nHONG KONG\n${DeploymentRegions.HONG_KONG}"
    }

    fun triggerDeepDecrypt(fileItem: FileItem, fileContent: String) {
        viewModelScope.launch {
            // A note can say it as well as a message can, and it never goes to the model either.
            val distress = withContext(Dispatchers.Default) {
                DistressCheck.matches(fileItem.name) || DistressCheck.matches(fileContent)
            }
            if (distress) {
                val help = helpLines()
                aiHelp = help
                logTerminal(listOf("'${fileItem.name}' WAS NOT SENT TO THE MODEL.") + help.lines())
                return@launch
            }
            aiHelp = null
            aiLoading = true
            quarkState = QuarkChatState.SCAN
            aiResultText = null
            aiUnavailableReason = null
            thinkingLogState = ""

            // Stepped, mechanical "please standby" beat -- not a continuous spinner (house style).
            val logs = listOf(
                "CONNECTING COGNITIVE NODES...",
                "ACQUIRING NEURAL SYNC GRID...",
                "LOADING ENVELOPE STRUCT...",
                "QUERYING AI ASSIST BRIDGE..."
            )
            for (log in logs) {
                thinkingLogState = log
                logTerminal("NEURAL REASONER: $log")
                delay(450)
            }

            val prompt = "Analyze the contents of file: ${fileItem.name} (integrity: ${fileItem.integrity}%)\n" +
                "FILE CONTENT:\n\"\"\"\n$fileContent\n\"\"\"\nExecute tactical analysis."
            val result = aiAssistBridge.askApart(prompt)

            thinkingLogState = "DECRYPT REQUEST RESOLVED."
            when (result) {
                is AiAssistResult.Answer -> aiResultText = result.text
                is AiAssistResult.Unavailable -> aiUnavailableReason = result.reason
            }
            aiLoading = false
            quarkState = QuarkChatState.HAPPY
            logTerminal("DECRYPT REQUEST FOR '${fileItem.name}' RESOLVED.")
        }
    }

    fun talkToQuark(message: String, onReply: (String) -> Unit = {}) {
        val userMsg = ChatMessage("Operator", message, true)
        _quarkConversation.value = _quarkConversation.value + userMsg

        // The same rule as on her own screen: this never goes to the model.
        if (DistressCheck.matches(message)) {
            val help = helpLines()
            _quarkConversation.value = _quarkConversation.value + ChatMessage("QUARK", help, false)
            onReply(help)
            return
        }

        viewModelScope.launch {
            aiLoading = true
            quarkState = QuarkChatState.SCAN
            thinkingLogState = "QUARK IS THINKING..."

            val fileContext = files.value.filterNot { DistressCheck.matches(it.name) }.joinToString("\n") { "File: ${it.name}, directory: ${it.isDirectory}, size: ${it.size}B" }
            val prompt = "Operator asks: $message\n\nCURRENT WORKING DIR SYSTEM PROFILE:\n$fileContext"
            val result = aiAssistBridge.ask(prompt)
            val responseText = when (result) {
                is AiAssistResult.Answer -> result.text
                is AiAssistResult.Unavailable -> result.reason
            }

            thinkingLogState = null
            aiLoading = false
            quarkState = QuarkChatState.HAPPY
            _quarkConversation.value = _quarkConversation.value + ChatMessage("QUARK", responseText, false)
            onReply(responseText)
        }
    }

    private companion object {
        const val KEY_TREE = "device_tree_uri"
        const val BROKEN = "STORAGE BROKE OFF, THE OLD VERSION IS IN ARCHIVE/RESCUED"
        const val DOCUMENT = "document"
        const val NOTE = "note"
        const val CAT_LINES = 500
    }

}
