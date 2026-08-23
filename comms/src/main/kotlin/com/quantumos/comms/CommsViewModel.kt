package com.quantumos.comms

import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.quantumos.core.FieldCipher
import com.quantumos.core.CipherFormat
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.quantumos.comms.satellite.SatelliteTracker
import com.quantumos.comms.satellite.TrackerState
import com.quantumos.core.GroundStation
import com.quantumos.comms.link.FieldNetRadio
import com.quantumos.comms.link.FieldNetState
import com.quantumos.comms.link.FieldWebTerminal
import com.quantumos.comms.link.WebTerminalState
import com.quantumos.core.WebTerminal
import com.quantumos.comms.link.FieldNetStatus
import com.quantumos.core.FieldCallsign
import com.quantumos.core.FieldLink
import com.quantumos.appshell.SettingsStore
import com.quantumos.appshell.SoundRuntime
import com.quantumos.core.SoundCue
import com.quantumos.core.FieldTransmission
import kotlinx.coroutines.flow.StateFlow as KStateFlow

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

data class Channel(
    val name: String,
    val callsign: String,
    val functionLine: String,
    /**
     * False for the net-wide log, true for a channel opened by a peer transmitting.
     *
     * Decides two things and they are both about honesty. A peer channel can be DELETED, because the
     * Operator made it by talking to someone and may be done with them; the net-wide log cannot,
     * because deleting it would leave COMMS with no way to send at all. And a peer channel can go
     * STALE — the unit that opened it walks out of range — which is a state the roster knows about
     * and the channel list should show rather than pretending the contact is still there.
     */
    val isPeer: Boolean = false,
    // Bumped each time a new transmission lands on this channel; drives the one-shot live-pulse
    // dot in the channel list (Core Apps Fix-Pass identity fix). Never a ticking/looping value.
    val pulseTrigger: Int = 0
)

data class Transmission(
    val sender: String,
    val text: String,
    val timestamp: String,
    val isOutgoing: Boolean,
    val channelName: String
)

data class SystemLogEntry(
    val message: String,
    val timestamp: String,
    val type: LogType = LogType.INFO
)

data class CommsUiState(
    /**
     * The channel a transmission is sent on.
     *
     * There is exactly one now, so this is effectively a constant -- and it is kept rather than
     * inlined because it is what `sendMessage` reads, and because a peer-per-channel field net is
     * the obvious next shape for this module. Note that nothing was ever SETTING it: the UI never
     * called `selectChannel`, so every transmission the Operator sent landed on COMMAND whatever
     * channel was open. Invisible while every channel was seeded fiction and every send succeeded.
     */
    val selectedChannel: String = CommsViewModel.FIELD_NET,
    val channels: List<Channel> = emptyList(),
    val transmissions: Map<String, List<Transmission>> = emptyMap(),
    val currentInput: String = "",
    val systemLogs: List<SystemLogEntry> = emptyList(),
    // Cipher workspace. `selectedPreloadedCipherIndex` is gone with the fake intercepts it indexed.
    val cipherInputText: String = "",
    val cipherOutputText: String = "",
    val cipherFormat: CipherFormat? = null,      // null = auto-detect on decode
    val cipherPassphrase: String = "",
    val cipherEncodeMode: Boolean = false,
    val cipherOk: Boolean = true,
    // A bounded, one-shot PLEASE STANDBY beat while the cipher runs -- real work behind a
    // stylish card (house style), not a fake spinner and not a ticking loop.
    val isDecrypting: Boolean = false
)

class CommsViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(CommsUiState())
    val state: StateFlow<CommsUiState> = _state.asStateFlow()

    init {
        val initChannels = listOf(
            // The only channel, and the only traffic in the OS that is not seeded. It starts empty
            // and says so, rather than opening with plausible chatter nobody sent.
            Channel(FIELD_NET, "FIELD-NET", "UNIT TO UNIT LINK")
        )

        _state.update {
            it.copy(
                // pulseTrigger 0, not 1: the dot pulses for traffic that ARRIVED, and an empty
                // channel has had none. The seeded channels used to open mid-pulse because they
                // shipped with unread fiction in them.
                channels = initChannels,
                transmissions = mapOf(FIELD_NET to emptyList()),
                systemLogs = listOf(
                    SystemLogEntry("COMMS terminal initialized.", now(), LogType.INFO),
                    SystemLogEntry("Field net stowed. Open the net to transmit.", now(), LogType.INFO)
                )
            )
        }
    }

    // ---------- channel selection ----------

    fun selectChannel(channelName: String) {
        _state.update { it.copy(selectedChannel = channelName) }
        addLog("Channel switched to $channelName", LogType.INFO)
    }

    // ---------- transmissions ----------

    fun updateInput(input: String) = _state.update { it.copy(currentInput = input) }

    fun sendMessage() {
        val input = _state.value.currentInput.trim()
        if (input.isEmpty()) return
        val channelName = _state.value.selectedChannel

        /*
         * FIELD NET is the one channel where "sent" is a claim about the physical world, so it is
         * the one channel where the send can FAIL. Every other channel appends unconditionally
         * because there is nothing out there to fail against.
         *
         * The failure is reported and the message is NOT appended. Appending it would render exactly
         * like a delivered transmission -- the confidently-wrong readout that RADIO's reception
         * meter was rebuilt to avoid, applied to something the Operator might act on.
         */
        /*
         * Anything on the field net -- the net-wide log or a peer channel -- goes over the radio,
         * and is the one place in COMMS where "sent" is a claim about the physical world and can
         * therefore be false. A failed transmit is NOT appended: it would render identically to a
         * delivered one.
         *
         * A PEER CHANNEL DOES NOT MEAN A PRIVATE TRANSMISSION, and the UI says so rather than
         * letting the Operator infer otherwise. BLE GATT here notifies every subscriber and writes
         * to every linked unit; there is no addressing in the frame and adding one would be a
         * protocol change, not a UI change. So a reply typed in RECON-2's channel reaches everyone
         * on the net. Pretending otherwise would be the most consequential lie this module could
         * tell -- see the channel header in ChannelsScreen, which states it plainly.
         */
        /*
         * The terminal channel does NOT go over the radio. It is a conversation with a browser, and
         * the page picks it up on its next poll -- so "sent" here is a claim about a list this unit
         * owns, and cannot fail the way a transmission can.
         */
        if (channelName == TERMINAL) {
            appendTransmission(
                TERMINAL,
                Transmission(callsign, input, now(), isOutgoing = true, channelName = TERMINAL)
            )
            _state.update { it.copy(currentInput = "") }
            return
        }

        val peerCallsign = callsignOf(channelName)
        if (channelName == FIELD_NET || peerCallsign != null) {
            val radio = fieldNet
            // A peer channel now ADDRESSES its transmission; the net-wide log broadcasts. That is
            // what turns a per-callsign channel from a view of a broadcast into a real conversation.
            val to = peerCallsign ?: FieldLink.BROADCAST
            if (radio == null || !radio.transmit(input, to)) {
                // The palette has a sound for "that did not happen" and this is the one place in
                // COMMS where it is literally true. A failed transmit is otherwise the quietest
                // possible failure: the text stays in the box and nothing else moves.
                SoundRuntime.play(SoundCue.BUZZ_DENIED)
                addLog("Field net transmit failed: no unit is linked.", LogType.WARNING)
                return
            }
            SoundRuntime.play(SoundCue.CONFIRM_GRANTED)
            val mine = _fieldNetState.value.callsign
            val outgoing = Transmission(mine, input, now(), true, channelName)
            appendTransmission(channelName, outgoing)
            // Everything the Operator sends is also in the net-wide log, for the same reason
            // everything received is: the log is the record of the net, not of one conversation.
            if (channelName != FIELD_NET) {
                appendTransmission(
                    FIELD_NET,
                    Transmission(mine, input, now(), true, FIELD_NET)
                )
            }
            _state.update { it.copy(currentInput = "") }
            addLog("Field net transmission sent to ${_fieldNetState.value.linkedCount} unit(s).", LogType.SECURE)
            return
        }

        appendTransmission(channelName, Transmission("OPERATOR", input, now(), true, channelName))
        _state.update { it.copy(currentInput = "") }
        addLog("Transmission uplinked on $channelName: \"$input\"", LogType.INFO)
    }

    // ---------- FIELD NET (BLE GATT, unit to unit) ----------

    private val _fieldNetState = MutableStateFlow(FieldNetState())
    val fieldNetState: KStateFlow<FieldNetState> = _fieldNetState.asStateFlow()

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
        _fieldNetState.update { it.copy(callsign = cs) }
        addLog("Field net callsign set to $cs.", LogType.INFO)
    }

    private fun radio(): FieldNetRadio {
        fieldNet?.let { return it }
        val r = FieldNetRadio(
            context = getApplication<Application>().applicationContext,
            onReceive = { tx -> onFieldTransmission(tx) },
            onLog = { line -> addLog(line, LogType.SECURE) },
        )
        // One collection of the radio's own state into the ViewModel's, so the UI has a single
        // source and the radio never has to know a composable exists.
        viewModelScope.launch { r.state.collect { s -> _fieldNetState.value = s } }
        fieldNet = r
        return r
    }

    fun openFieldNet() = radio().open(callsign)

    fun closeFieldNet() {
        fieldNet?.close()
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
    val webTerminalState: KStateFlow<WebTerminalState> = _webState.asStateFlow()

    private var webTerminal: FieldWebTerminal? = null

    private fun terminal(): FieldWebTerminal {
        webTerminal?.let { return it }
        val t = FieldWebTerminal(
            context = getApplication<Application>().applicationContext,
            // Read at request time, so the page always shows the live transcript rather than a copy
            // taken when the server started.
            transcript = {
                _state.value.transmissions[TERMINAL].orEmpty().map {
                    WebTerminal.Line(from = it.sender, text = it.text, outgoing = it.isOutgoing)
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
        ensureTerminalChannel()
        terminal().setCallsign(callsign)
        terminal().start()
    }

    fun stopWebTerminal() {
        webTerminal?.stop()
    }

    private fun ensureTerminalChannel() {
        if (_state.value.channels.any { it.name == TERMINAL }) return
        _state.update {
            it.copy(
                channels = it.channels + Channel(
                    name = TERMINAL,
                    callsign = "TERMINAL",
                    functionLine = "BROWSER LINK",
                    isPeer = true,
                ),
                transmissions = it.transmissions + (TERMINAL to emptyList()),
            )
        }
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
            ensureTerminalChannel()
            appendTransmission(
                TERMINAL,
                Transmission("TERMINAL", text, now(), isOutgoing = false, channelName = TERMINAL)
            )
            SoundRuntime.play(SoundCue.CHIRP_SCAN)
            addLog("Field terminal: a transmission arrived from the browser.", LogType.SECURE)
        }
    }

    /*
     * A transmission lands in TWO places, and that is deliberate rather than duplication.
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
    private fun onFieldTransmission(tx: FieldTransmission) {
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
        val mine = _fieldNetState.value.callsign
        if (!tx.isBroadcast && tx.recipient != mine) {
            addLog("Field net: traffic for ${tx.recipient} passed over.", LogType.INFO)
            return
        }

        appendTransmission(
            FIELD_NET,
            Transmission(tx.callsign, tx.text, now(), isOutgoing = false, channelName = FIELD_NET)
        )
        val channel = peerChannelName(tx.callsign)
        ensurePeerChannel(tx.callsign)
        appendTransmission(
            channel,
            Transmission(tx.callsign, tx.text, now(), isOutgoing = false, channelName = channel)
        )
        // Incoming traffic gets the scan chirp, not the select clunk: this is the unit REPORTING
        // rather than the Operator acting, and those are different categories of event in the
        // palette. It is also the only sound in COMMS the Operator did not cause.
        SoundRuntime.play(SoundCue.CHIRP_SCAN)
        addLog("Field net transmission received from ${tx.callsign}.", LogType.SECURE)
    }

    /** Channel name for a callsign. Prefixed so it can never collide with [FIELD_NET]. */
    private fun peerChannelName(callsign: String) = "$PEER_PREFIX$callsign"

    /** The callsign a peer channel belongs to, or null if this is not a peer channel. */
    fun callsignOf(channelName: String): String? =
        channelName.removePrefix(PEER_PREFIX).takeIf { channelName.startsWith(PEER_PREFIX) }

    private fun ensurePeerChannel(callsign: String) {
        val name = peerChannelName(callsign)
        if (_state.value.channels.any { it.name == name }) return
        _state.update {
            it.copy(
                channels = it.channels + Channel(
                    name = name,
                    callsign = callsign,
                    functionLine = "DIRECT LINK",
                    isPeer = true,
                ),
                transmissions = it.transmissions + (name to emptyList()),
            )
        }
        addLog("Channel opened for $callsign.", LogType.SECURE)
    }

    /**
     * Close a peer channel.
     *
     * Refuses to touch [FIELD_NET]: it is the only channel that can always send, and an Operator who
     * deleted it would be left with a COMMS module that cannot transmit and no way to get it back
     * short of clearing app data. Guarded here rather than only in the UI, because a guard that
     * lives only in the thing being guarded is not a guard.
     *
     * The transmissions go with it. Keeping them would mean a deleted channel silently reappearing
     * with its history the next time that unit said anything, which is not what "delete" means.
     */
    fun deleteChannel(channelName: String): Boolean {
        if (channelName == FIELD_NET) return false
        if (_state.value.channels.none { it.name == channelName }) return false
        _state.update {
            it.copy(
                channels = it.channels.filterNot { c -> c.name == channelName },
                transmissions = it.transmissions - channelName,
                selectedChannel = if (it.selectedChannel == channelName) FIELD_NET else it.selectedChannel,
            )
        }
        addLog("Channel $channelName closed.", LogType.INFO)
        return true
    }

    override fun onCleared() {
        super.onCleared()
        // The net is live only while COMMS is. A background field net would advertise the Operator
        // continuously, which is the opposite of what this tool should do -- and a web terminal left
        // listening on a caf\u00e9 network is the same mistake with a wider audience.
        fieldNet?.close()
        webTerminal?.stop()
    }

    private fun appendTransmission(channelName: String, tx: Transmission) {
        val updatedList = (_state.value.transmissions[channelName] ?: emptyList()) + tx
        val updatedMap = _state.value.transmissions.toMutableMap()
        updatedMap[channelName] = updatedList
        _state.update {
            it.copy(
                transmissions = updatedMap,
                channels = it.channels.map { c ->
                    if (c.name == channelName) c.copy(pulseTrigger = c.pulseTrigger + 1) else c
                }
            )
        }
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
            ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION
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
        if (it.cipherOutputText.isBlank()) it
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

            val result = if (st.cipherEncodeMode) {
                FieldCipher.encode(st.cipherFormat ?: CipherFormat.BASE64, raw, st.cipherPassphrase)
            } else {
                FieldCipher.decode(raw, st.cipherFormat, st.cipherPassphrase)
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
                    // On auto-detect, report back WHICH format matched -- the Operator asked a
                    // question and the answer is part of the result, not a detail to swallow.
                    cipherFormat = if (!st.cipherEncodeMode && st.cipherFormat == null) result.format
                                   else it.cipherFormat,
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
        val entry = SystemLogEntry(message, now(), type)
        _state.update { it.copy(systemLogs = (listOf(entry) + it.systemLogs).take(60)) }
    }

    private fun now(): String = TIME_FORMAT.format(Date())

    companion object {
        private val TIME_FORMAT = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        /** The net-wide log. Always present, never deletable. */
        const val FIELD_NET = "FIELD-NET"

        /** The browser link's channel. Not a field-net peer, so it does not carry the unit prefix. */
        const val TERMINAL = "TERMINAL"

        /**
         * Prefix for per-callsign channels.
         *
         * Callsigns are constrained to `A-Z 0-9 -` by `FieldCallsign`, so a prefix ending in `/`
         * cannot collide with one however the peer names itself -- including a peer that calls
         * itself FIELD-NET, which is otherwise an obvious way to hijack the log.
         */
        const val PEER_PREFIX = "UNIT/"

    }
}
