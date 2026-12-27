package com.quantumos.comms

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quantumos.appshell.SettingsStore
import com.quantumos.appshell.SoundRuntime
import com.quantumos.comms.link.DeliveryReport
import com.quantumos.comms.link.FieldNetRadio
import com.quantumos.comms.link.FieldNetState
import com.quantumos.comms.link.FieldWebTerminal
import com.quantumos.comms.link.SendPlan
import com.quantumos.comms.link.WebTerminalState
import com.quantumos.comms.satellite.SatelliteTracker
import com.quantumos.comms.satellite.TrackerState
import com.quantumos.core.CipherFormat
import com.quantumos.core.FieldCallsign
import com.quantumos.core.FieldCipher
import com.quantumos.core.FieldLink
import com.quantumos.core.FieldTransmission
import com.quantumos.core.GroundStation
import com.quantumos.core.LostMessage
import com.quantumos.core.SoundCue
import com.quantumos.core.WebTerminal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * COMMS domain model + state -- ported from the standalone QuantumComms repo's CommsViewModel
 * (Core Apps Fix-Pass, Decision 86). Real, testable Kotlin logic; the platform rule keeps this
 * state here (a ViewModel), not in composition, so it survives fold/unfold/rotate.
 *
 * What changed from the standalone app (see the comms module task brief):
 *  - No Gemini-backed AI chat persona. #HQ-TACTICAL's live AI-reply loop is gone.
 *  - NO SEEDED CHANNELS AT ALL (Director's call, this round). COMMS shipped four channels of canned
 *    callsign traffic -- COMMAND, CIPHER-DEC, BEACON-NET, TELEM-FEED -- plus a control that
 *    fabricated more on demand. They were defensible while COMMS had nothing real to show. FIELD NET
 *    carries actual transmissions between actual units, and once it sat in the same list as the four
 *    it was indistinguishable from them. The Director cut them rather than labelling them: a log
 *    that is sometimes fiction is a log you cannot trust at a glance.
 *  - The dead fiction went with them. `SatelliteLink` / `satellites` (QSAT-ALPHA/BETA/GAMMA) and
 *    `activeBeacons` / `triggerDistressBeacon` / `clearBeacons` were seeded, declared, and read by
 *    NOTHING -- round 8 replaced the satellites with real overhead passes (`satState`, Orbital.kt)
 *    and left the old invented ones in place. Found by grepping for readers rather than assuming.
 *  - No infinite telemetry/uptime simulator loops (house style: zero idle redraw / static at rest).
 *    Satellite links are a static seeded snapshot, not a ticking while(true) fake-drift loop.
 *  - The cipher-decryption terminal is REAL local decoding (Base64 / Morse / ROT13) instead of a
 *    call to an AI backend -- it never needed Gemini's reasoning, only format translation, so this
 *    keeps the feature genuinely functional with no network dependency at all (no INTERNET
 *    permission in comms/build.gradle.kts).
 */


enum class LogType { INFO, WARNING, SECURE, ERROR }

data class SystemLogEntry(
    val message: String,
    val timeMs: Long,
    val type: LogType = LogType.INFO
)

data class CommsUiState(
    /**
     * The open channel, and the only record of which one that is. The screen draws it and a sent
     * line goes to it. There used to be a second copy in the screen, and a line typed on FIELD-NET
     * could go to the one unit whose channel had been open before.
     */
    val selectedChannel: String = Channels.FIELD_NET,
    /** Every saved message, oldest first. Channels are views of this list. */
    val entries: List<LogEntry> = emptyList(),
    val logLoaded: Boolean = false,
    val logFull: Boolean = false,
    /** What is wrong with the saved log, or null. */
    val logFault: String? = null,
    /** The browser link's lines. Never saved: the page shows them to whoever opens it next. */
    val terminalLines: List<LogEntry> = emptyList(),
    val terminalOpen: Boolean = false,
    /** Why the last SEND went nowhere, or that a message arrived only in part. */
    val notice: String? = null,
    val currentInput: String = "",
    val systemLogs: List<SystemLogEntry> = emptyList(),
    // Cipher workspace. `selectedPreloadedCipherIndex` is gone with the fake intercepts it indexed.
    val cipherInputText: String = "",
    val cipherOutputText: String = "",
    val cipherFormat: CipherFormat? = null,      // null = auto-detect on decode
    val cipherPassphrase: String = "",
    val cipherEncodeMode: Boolean = false,
    val cipherOk: Boolean = true,
    /** The format that made the output. The chips can move on to another one; this can't. */
    val cipherOutputFormat: CipherFormat? = null,
    // A bounded, one-shot PLEASE STANDBY beat while the cipher runs -- real work behind a
    // stylish card (house style), not a fake spinner and not a ticking loop.
    val isDecrypting: Boolean = false
)

class CommsViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(CommsUiState())
    val state: StateFlow<CommsUiState> = _state.asStateFlow()

    private val log = MessageLogRuntime.of(app)

    init {
        _state.update {
            it.copy(
                systemLogs = listOf(
                    SystemLogEntry("COMMS terminal initialized.", System.currentTimeMillis()),
                    SystemLogEntry("Field net stowed. Open the net to transmit.", System.currentTimeMillis()),
                )
            )
        }
        viewModelScope.launch {
            log.state.collect { saved ->
                _state.update {
                    it.copy(
                        entries = saved.entries,
                        logLoaded = saved.loaded,
                        logFull = saved.full,
                        logFault = when {
                            saved.saveFailed -> "MESSAGES ARE NOT BEING SAVED \u2014 STORAGE REFUSED THE LOG"
                            saved.damaged -> "PART OF THE SAVED LOG WAS DAMAGED. THE REST IS SHOWN, THE ORIGINAL IS KEPT"
                            else -> null
                        },
                    )
                }
            }
        }
    }

    // ---------- channel selection ----------

    fun selectChannel(channelName: String) {
        untouched = false
        _state.update { it.copy(selectedChannel = channelName, notice = null) }
        addLog("Channel switched to $channelName", LogType.INFO)
    }

    /** False once the Operator has chosen or typed something, which nothing restored may replace. */
    private var untouched = true

    /** After Android ended the app in the background: the channel and the unsent line, together. */
    fun restore(channelName: String?, input: String?) {
        if (!untouched || channelName == null) return
        untouched = false
        _state.update {
            it.copy(
                // The browser link doesn't outlive the app, so there is no terminal to return to.
                selectedChannel = if (channelName == Channels.TERMINAL) Channels.FIELD_NET else channelName,
                currentInput = input.orEmpty(),
            )
        }
    }

    // ---------- transmissions ----------

    fun updateInput(input: String) {
        untouched = false
        _state.update { it.copy(currentInput = input) }
    }

    /**
     * Send what is typed to [channelName], the channel on screen when SEND was pressed.
     *
     * Anything on the field net goes over the radio, and there "sent" is a claim about the physical
     * world that can be false. So the message is shown as SENDING, and becomes SENT only when the
     * link has confirmed every piece to at least one unit. With nobody to send to, the text stays in
     * the box and the screen says why.
     *
     * A PEER CHANNEL DOES NOT MEAN A PRIVATE TRANSMISSION, and the UI says so. BLE notifies every
     * subscriber; the address in the frame routes, it does not conceal.
     */
    fun sendMessage(channelName: String) {
        val input = _state.value.currentInput.trim()
        if (input.isEmpty()) return

        if (channelName == Channels.TERMINAL) {
            // Not a radio message. The page picks it up on its next poll, from a list this unit owns.
            addTerminalLine(callsign, input, outgoing = true)
            _state.update { it.copy(currentInput = "", notice = null) }
            return
        }

        val to = Channels.recipientOf(channelName)
        when (val plan = radio().plan(input, to)) {
            is SendPlan.Refused -> refuse(plan.reason)
            is SendPlan.Ready -> {
                val entry = log.add(
                    from = _fieldNetState.value.callsign,
                    to = to,
                    text = input,
                    outgoing = true,
                    thread = Channels.callsignOf(channelName),
                    delivery = Delivery(SendStatus.SENDING),
                )
                _state.update { it.copy(currentInput = "", notice = null) }
                transmit(entry, plan, Attempt(plan.wireId))
            }
        }
    }

    /** What is known about a message from its earlier tries. Gone once COMMS is closed. */
    private class Attempt(
        val wireId: Int,
        val reached: Set<String> = emptySet(),
        val units: Int = 0,
        val listeners: Int = 0,
    )

    private val attempts = mutableMapOf<Long, Attempt>()

    /** Send a message again, to the units that don't have it yet. */
    fun sendAgain(id: Long) {
        val entry = log.state.value.entries.firstOrNull { it.id == id } ?: return
        if (entry.delivery?.canSendAgain != true) return
        val before = attempts[id]
        val plan = radio().plan(entry.text, entry.to, before?.wireId, before?.reached.orEmpty())
        when (plan) {
            is SendPlan.Refused -> refuse(plan.reason)
            is SendPlan.Ready -> {
                val attempt = before ?: Attempt(plan.wireId)
                log.setDelivery(id, Delivery(SendStatus.SENDING, attempt.units, attempt.listeners))
                _state.update { it.copy(notice = null) }
                transmit(entry, plan, attempt)
            }
        }
    }

    private fun transmit(entry: LogEntry, plan: SendPlan.Ready, before: Attempt) {
        radio().send(plan) { report -> onSettled(entry, before, report) }
    }

    private fun onSettled(entry: LogEntry, before: Attempt, report: DeliveryReport) {
        val now = Attempt(
            wireId = before.wireId,
            reached = before.reached + report.reached,
            units = before.units + report.units,
            listeners = before.listeners + report.listeners,
        )
        attempts[entry.id] = now
        val sent = now.units + now.listeners > 0
        val delivery = Delivery(
            status = if (sent) SendStatus.SENT else SendStatus.FAILED,
            units = now.units,
            listeners = now.listeners,
            missed = if (sent) report.missed else 0,
            reason = when {
                sent -> ""
                entry.to == FieldLink.BROADCAST -> "NO UNIT CONFIRMED IT"
                else -> "${entry.to} DID NOT CONFIRM IT"
            },
        )
        log.setDelivery(entry.id, delivery)
        val complete = sent && report.missed == 0
        SoundRuntime.play(if (complete) SoundCue.CONFIRM_GRANTED else SoundCue.BUZZ_DENIED)
        addLog("Field net: ${delivery.line(entry.to)}.", if (complete) LogType.SECURE else LogType.WARNING)
    }

    private fun refuse(reason: String) {
        // The palette has a sound for "that did not happen", and this is literally that. The text
        // stays in the box.
        SoundRuntime.play(SoundCue.BUZZ_DENIED)
        _state.update { it.copy(notice = "NOT SENT \u2014 $reason") }
        addLog("Field net transmit failed: $reason.", LogType.WARNING)
    }

    // ---------- FIELD NET (BLE GATT, unit to unit) ----------

    private val _fieldNetState = MutableStateFlow(FieldNetState())
    val fieldNetState: StateFlow<FieldNetState> = _fieldNetState.asStateFlow()

    /**
     * Built on first use rather than in `init`.
     *
     * Constructing it touches the Bluetooth manager, and COMMS opens on the CHANNELS tab with the
     * net stowed -- a module that reaches for the radio just because it was opened is the kind of
     * ambient behaviour the house style rules out.
     */
    private var fieldNet: FieldNetRadio? = null

    /*
     * The Operator's own callsign on the net.
     *
     * Held in the SHARED `SettingsStore`, not in a `comms_fieldnet` pref file of its own -- which is
     * where it started this session and lasted about an hour. CONFIG is the settings home, and a
     * setting the settings home cannot see is not consolidated, it is just hidden somewhere new.
     *
     * Read on every access rather than cached, so a change made in CONFIG is picked up without this
     * ViewModel needing to be told. It is one SharedPreferences string read.
     */
    val callsign: String
        get() = FieldCallsign.normalise(
            SettingsStore.loadCallsign(getApplication<Application>()) ?: FieldCallsign.UNSET
        )

    fun setCallsign(raw: String) {
        val cs = FieldCallsign.normalise(raw)
        SettingsStore.saveCallsign(getApplication<Application>(), cs)
        answersTo += cs
        radio().setCallsign(cs)
        addLog("Field net callsign set to $cs.", LogType.INFO)
    }

    /**
     * Every name this unit has had since the net opened. Units that linked before a change still
     * answer to the old one, and their replies are for us.
     */
    private val answersTo = mutableSetOf<String>()

    private fun radio(): FieldNetRadio {
        fieldNet?.let { return it }
        val r = FieldNetRadio(
            context = getApplication<Application>().applicationContext,
            onReceive = { tx, isSelfTest -> onFieldTransmission(tx, isSelfTest) },
            onLost = { lost -> onLostMessage(lost) },
            onLog = { line -> addLog(line, LogType.SECURE) },
        )
        // One collection of the radio's own state into the ViewModel's, so the UI has a single
        // source and the radio never has to know a composable exists.
        viewModelScope.launch { r.state.collect { s -> _fieldNetState.value = s } }
        fieldNet = r
        return r
    }

    fun openFieldNet() {
        answersTo.clear()
        answersTo += callsign
        radio().open(callsign)
    }

    fun closeFieldNet() {
        fieldNet?.close()
    }

    /**
     * COMMS is off the screen: another app, HOME, or a locked unit. The net closes, because a field
     * tool must not go on announcing the Operator when nobody can see that it does.
     */
    fun onHidden() {
        fieldNet?.close(why = "CLOSED WHEN COMMS LEFT THE SCREEN")
    }

    /** Recheck clearance and radio power without opening the net. */
    fun surveyFieldNet() = radio().survey(callsign)

    fun fieldNetPermissions(): Array<String> = radio().requiredPermissions

    fun fieldNetHasClearance(): Boolean = radio().hasClearance()

    /**
     * What the radio reports about itself. Recomputed on demand rather than held in state: it is
     * read when the Operator asks, and holding it live would mean a ticking readout, which the
     * house style rules out.
     */
    fun fieldNetReport(): String = radio().radioReport()

    /**
     * Prove the protocol path without a peer.
     *
     * Exists because the first hardware report was "I opened the net and nothing happened", and
     * nothing on the panel could separate a broken protocol from an absent peer. A loopback that
     * lands in the log means everything except the radio and the far end is working.
     */
    fun fieldNetLoopback() = radio().loopbackSelfTest()

    // ---------- FIELD TERMINAL (browser, over the local network) ----------

    /*
     * THE BROWSER GETS ITS OWN CHANNEL, and that is a deliberate refusal to bridge.
     *
     * The tempting shortcut is to relay: whatever someone types in the browser goes out over the BLE
     * net, and vice versa. That would silently rebroadcast a stranger's words to every linked unit
     * under this unit's own callsign, which is the kind of default nobody would choose if asked. The
     * terminal is a conversation with the person holding the browser -- one more correspondent, in
     * one more channel -- and if the Operator wants something relayed they can retype it, which is
     * the point at which they have decided to.
     */
    private val _webState = MutableStateFlow(WebTerminalState())
    val webTerminalState: StateFlow<WebTerminalState> = _webState.asStateFlow()

    private var webTerminal: FieldWebTerminal? = null

    private fun terminal(): FieldWebTerminal {
        webTerminal?.let { return it }
        val t = FieldWebTerminal(
            context = getApplication<Application>().applicationContext,
            // Read at request time, so the page always shows the live transcript rather than a copy
            // taken when the server started.
            transcript = {
                _state.value.terminalLines.map {
                    WebTerminal.Line(from = it.from, text = it.text, outgoing = it.outgoing)
                }
            },
            onSend = { text -> onTerminalMessage(text) },
            onLog = { line -> addLog(line, LogType.SECURE) },
        )
        viewModelScope.launch { t.state.collect { s -> _webState.value = s } }
        webTerminal = t
        return t
    }

    fun startWebTerminal() {
        _state.update { it.copy(terminalOpen = true) }
        terminal().setCallsign(callsign)
        terminal().start()
    }

    fun stopWebTerminal() {
        webTerminal?.stop()
    }

    private fun addTerminalLine(from: String, text: String, outgoing: Boolean) = _state.update {
        val line = LogEntry(
            // Only has to differ within this list, which only ever grows.
            id = it.terminalLines.size.toLong(),
            timeMs = System.currentTimeMillis(),
            from = from, to = FieldLink.BROADCAST, text = text, outgoing = outgoing,
        )
        it.copy(terminalLines = it.terminalLines + line, terminalOpen = true)
    }

    /**
     * A line typed in a browser.
     *
     * Arrives on a socket thread, so the state update has to be posted rather than applied where it
     * lands -- `MutableStateFlow` is safe to write from anywhere, but the sound cue and the log are
     * not, and mixing the two would be a race nobody would find until it crashed on device.
     */
    private fun onTerminalMessage(text: String) {
        viewModelScope.launch {
            addTerminalLine("TERMINAL", text, outgoing = false)
            SoundRuntime.play(SoundCue.CHIRP_SCAN)
            addLog("Field terminal: a transmission arrived from the browser.", LogType.SECURE)
        }
    }

    /*
     * A transmission shows in TWO places, and that is deliberate rather than duplication.
     *
     * FIELD-NET is the net-wide log: everything anyone said, in order, the way a radio operator's
     * log actually works. The per-callsign channel is the conversation with one unit. An Operator
     * watching three callsigns wants both views and neither substitutes for the other -- the log
     * loses who-said-what-to-whom, and the per-peer view loses the ordering across the net.
     *
     * The channel is created by TRAFFIC, never by a peer merely appearing in the roster. A unit that
     * has been seen but has not spoken is a contact, not a conversation, and manufacturing an empty
     * channel for every device that drifts past would fill the list with rooms nobody is in.
     */
    private fun onFieldTransmission(tx: FieldTransmission, isSelfTest: Boolean) {
        /*
         * WHAT ADDRESSING CHANGED HERE, and what it deliberately did not.
         *
         * A transmission addressed to a THIRD unit is dropped from this unit's log. The radio still
         * physically received it -- BLE notifies every subscriber and nothing can change that -- so
         * this is the OS declining to display traffic that was not for it, which is courtesy and
         * tidiness, NOT privacy. Anyone with a generic BLE tool still reads everything on the net,
         * and the UI says so rather than letting the Operator infer a confidentiality that does not
         * exist. `FieldCipher` is what conceals; this is what routes.
         *
         * Broadcast traffic still lands in BOTH the net-wide log and the sender's channel, because
         * "everyone" includes us and a broadcast is still something that unit said.
         */
        if (!tx.isBroadcast && tx.recipient != _fieldNetState.value.callsign && tx.recipient !in answersTo) {
            addLog("Field net: traffic for ${tx.recipient} passed over.", LogType.INFO)
            return
        }

        val isNew = log.state.value.entries.none { it.thread == tx.callsign }
        log.add(
            from = tx.callsign,
            to = tx.recipient,
            text = tx.text,
            outgoing = false,
            // A self-test is this unit talking to itself, and opens no conversation.
            thread = if (isSelfTest) null else tx.callsign,
        )
        if (isNew && !isSelfTest) addLog("Channel opened for ${tx.callsign}.", LogType.SECURE)
        // Incoming traffic gets the scan chirp, not the select clunk: this is the unit REPORTING
        // rather than the Operator acting, and those are different categories of event in the
        // palette. It is also the only sound in COMMS the Operator did not cause.
        SoundRuntime.play(SoundCue.CHIRP_SCAN)
        addLog("Field net transmission received from ${tx.callsign}.", LogType.SECURE)
    }

    private fun onLostMessage(lost: LostMessage) {
        val from = lost.callsign ?: "AN UNKNOWN UNIT"
        val line = if (lost.tooLong) "MESSAGE FROM $from REFUSED: TOO LONG. ASK FOR IT IN PARTS"
        else "INCOMPLETE MESSAGE FROM $from: ${lost.have} OF ${lost.total} PIECES ARRIVED"
        _state.update { it.copy(notice = line) }
        SoundRuntime.play(SoundCue.BUZZ_DENIED)
        addLog("$line.", LogType.WARNING)
    }

    /**
     * Close a unit's channel. Its messages stay in the net-wide log, and only a new message from
     * that unit opens the channel again. The net-wide log itself can't be closed.
     */
    fun closeChannel(channelName: String) {
        val unit = Channels.callsignOf(channelName) ?: return
        log.closeThread(unit)
        _state.update {
            if (it.selectedChannel == channelName) it.copy(selectedChannel = Channels.FIELD_NET) else it
        }
        addLog("Channel $channelName closed.", LogType.INFO)
    }

    /** Erases every saved message, the unit channels included. The screen asks first. */
    fun clearLog() {
        if (!_state.value.logLoaded) return
        log.clear()
        attempts.clear()
        _state.update { it.copy(selectedChannel = Channels.FIELD_NET, notice = null) }
        addLog("Message log erased.", LogType.INFO)
    }

    override fun onCleared() {
        super.onCleared()
        // The net is live only while COMMS is. A background field net would advertise the Operator
        // continuously, which is the opposite of what this tool should do -- and a web terminal left
        // listening on a caf\u00e9 network is the same mistake with a wider audience.
        fieldNet?.dispose()
        webTerminal?.stop()
    }

    // ---------- cipher decryption terminal -- REAL local decoding, no network/AI call ----------

    /*
     * ---------- satellites (round 8) ----------
     *
     * Replaces the invented QSAT-ALPHA / BETA / GAMMA links with real overhead passes for the ISS
     * and the NOAA/Meteor weather birds, computed from real orbital elements and the Operator's own
     * position. The orbital mathematics is in :core; the acquisition and staleness policy is in
     * SatelliteTracker; this holds the state.
     */
    private val tracker = SatelliteTracker(app.applicationContext)

    private val _satState = MutableStateFlow<TrackerState>(TrackerState.Idle)
    val satState: StateFlow<TrackerState> = _satState.asStateFlow()

    fun acquireElements() {
        if (_satState.value is TrackerState.Fetching) return
        viewModelScope.launch {
            _satState.value = TrackerState.Fetching
            addLog("Requesting orbital elements...", LogType.SECURE)
            val now = System.currentTimeMillis()
            val result = tracker.refresh(now)
            _satState.value = if (result is TrackerState.Ready) {
                addLog("Elements acquired for ${result.count} objects.", LogType.INFO)
                predictNow()
            } else {
                addLog("Element acquisition failed.", LogType.WARNING)
                result
            }
        }
    }

    fun predictNow(): TrackerState {
        val pos = lastKnownPosition()
        if (pos == null) {
            val s = TrackerState.Unavailable("NO POSITION FIX — OPEN MAPS ONCE TO ACQUIRE ONE")
            _satState.value = s
            return s
        }
        val s = tracker.predict(GroundStation(pos.first, pos.second), System.currentTimeMillis())
        _satState.value = s
        return s
    }

    private fun lastKnownPosition(): Pair<Double, Double>? {
        val ctx = getApplication<Application>().applicationContext
        val granted = ContextCompat.checkSelfPermission(
            ctx, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        return runCatching {
            lm.getProviders(true)
                .mapNotNull { lm.getLastKnownLocation(it) }
                .maxByOrNull { it.time }
                ?.let { it.latitude to it.longitude }
        }.getOrNull()
    }

    fun updateCipherInput(input: String) = _state.update { it.copy(cipherInputText = input) }

    fun updateCipherPassphrase(v: String) = _state.update { it.copy(cipherPassphrase = v) }

    /** null = auto-detect. Auto is only meaningful when decoding; encoding must name a format. */
    fun selectCipherFormat(format: CipherFormat?) = _state.update {
        it.copy(cipherFormat = format, cipherOutputText = "")
    }

    fun setCipherEncodeMode(encode: Boolean) = _state.update {
        // Encoding has to name a format -- there is nothing to auto-detect when producing output.
        it.copy(
            cipherEncodeMode = encode,
            cipherFormat = if (encode) (it.cipherFormat ?: CipherFormat.BASE64) else it.cipherFormat,
            cipherOutputText = "",
        )
    }

    /** Put the result back in the input box, so decode-then-re-encode is one tap rather than a copy. */
    fun promoteCipherOutput() = _state.update {
        if (it.cipherOutputText.isBlank() || !it.cipherOk) it
        else it.copy(cipherInputText = it.cipherOutputText, cipherOutputText = "")
    }

    /*
     * The one real transform in COMMS.
     *
     * Previously `decryptCipher()`: decode-only, and only for a payload carrying a `Cipher:` /
     * `Morse:` / `Rot13:` tag, which in practice meant the three hardcoded INTERCEPT strings the app
     * shipped with. The Operator could not put their own text in and get anything out, which is what
     * made this a prop rather than a tool.
     *
     * Now both directions, five formats, on whatever the Operator types -- routed through
     * :core's FieldCipher so the codecs are the SAME ones SIGNAL's decoder uses. The module's own
     * copies of Base64/ROT13/Morse are deleted.
     */
    fun runCipher() {
        val raw = _state.value.cipherInputText.trim()
        if (raw.isEmpty() || _state.value.isDecrypting) return
        val st = _state.value
        viewModelScope.launch {
            addLog(
                if (st.cipherEncodeMode) "Encoding payload..." else "Initiating decryption sweep...",
                LogType.SECURE
            )
            _state.update { it.copy(isDecrypting = true, cipherOutputText = "") }
            delay(500)   // a bounded, one-shot PLEASE STANDBY beat -- never a loop

            // Off the screen's thread: making a key from a passphrase is slow on purpose.
            val result = withContext(Dispatchers.Default) {
                if (st.cipherEncodeMode) {
                    FieldCipher.encode(st.cipherFormat ?: CipherFormat.BASE64, raw, st.cipherPassphrase)
                } else {
                    FieldCipher.decode(raw, st.cipherFormat, st.cipherPassphrase)
                }
            }

            // The Operator may have changed the job meanwhile. Showing the old answer then put plain
            // BASE64 under an AES-256-GCM label.
            val current = _state.value
            if (current.cipherEncodeMode != st.cipherEncodeMode || current.cipherFormat != st.cipherFormat ||
                current.cipherPassphrase != st.cipherPassphrase || current.cipherInputText != st.cipherInputText
            ) {
                _state.update { it.copy(isDecrypting = false) }
                addLog("Cipher operation dropped: its input changed.", LogType.WARNING)
                return@launch
            }

            /*
             * The signature pair, used for what they were specified for.
             *
             * A cipher either opened or it did not, and that is the closest thing this OS has to an
             * access decision -- which is precisely what the house palette's granted two-note and
             * denied buzz are FOR. Every other use of them elsewhere is an analogy; this one is the
             * literal case.
             */
            SoundRuntime.play(
                if (result.success) SoundCue.CONFIRM_GRANTED else SoundCue.BUZZ_DENIED
            )

            _state.update {
                it.copy(
                    isDecrypting = false,
                    cipherOutputText = result.output,
                    cipherOk = result.success,
                    // On auto-detect, report back WHICH format matched, beside the output. AUTO
                    // itself stays selected, so the next payload can be of another kind.
                    cipherOutputFormat = result.format,
                )
            }
            addLog(
                when {
                    !result.success -> "Cipher operation failed."
                    st.cipherEncodeMode -> "Payload encoded (${result.format?.label})."
                    else -> "Decryption matrix resolved (${result.format?.label})."
                },
                if (result.success) LogType.INFO else LogType.WARNING,
            )
        }
    }

    // ---------- system log ----------

    private fun addLog(message: String, type: LogType) {
        val entry = SystemLogEntry(message, System.currentTimeMillis(), type)
        _state.update { it.copy(systemLogs = (listOf(entry) + it.systemLogs).take(60)) }
    }
}
