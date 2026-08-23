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

/*
 * COMMS domain model + state -- ported from the standalone QuantumComms repo's CommsViewModel
 * (Core Apps Fix-Pass, Decision 86). Real, testable Kotlin logic; the platform rule keeps this
 * state here (a ViewModel), not in composition, so it survives fold/unfold/rotate.
 *
 * What changed from the standalone app (see the comms module task brief):
 *  - No Gemini-backed AI chat persona. #HQ-TACTICAL's live AI-reply loop is gone; every channel now
 *    shows seeded/scripted callsign traffic, appended to only by the Operator's own outgoing
 *    transmissions (sendMessage) or the manual simulateIncomingTransmission() test affordance --
 *    never a live back-and-forth chat behavior.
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

data class SatelliteLink(
    val name: String,
    val status: String,
    val connectionDb: Int
)

data class CommsUiState(
    val selectedChannel: String = "COMMAND",
    val channels: List<Channel> = emptyList(),
    val transmissions: Map<String, List<Transmission>> = emptyMap(),
    val currentInput: String = "",
    val systemLogs: List<SystemLogEntry> = emptyList(),
    val activeBeacons: List<String> = emptyList(),
    val satellites: List<SatelliteLink> = emptyList(),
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
            Channel("COMMAND", "HQ-6", "COMMAND NET"),
            Channel("CIPHER-DEC", "DECRYPT-NET", "DECRYPTION TERMINAL"),
            Channel("BEACON-NET", "BEACON-NET", "DISTRESS COORDINATION"),
            Channel("TELEM-FEED", "SENSORS-7", "PASSIVE SENSOR FEED")
        )

        val initTransmissions = mapOf(
            "COMMAND" to listOf(
                Transmission("HQ-6", "Command net open. All units report status on the hour.", now(), false, "COMMAND"),
                Transmission("RECON-2", "RECON-2 in position, north ridge. Quiet so far.", now(), false, "COMMAND"),
                Transmission("HQ-6", "Copy RECON-2. Hold and report any movement.", now(), false, "COMMAND")
            ),
            "CIPHER-DEC" to listOf(
                Transmission("DECRYPT-NET", "Decryption terminal online. Select an intercepted signal or paste a payload below.", now(), false, "CIPHER-DEC")
            ),
            "BEACON-NET" to listOf(
                Transmission("BEACON-NET", "Beacon coordination net active. Monitoring 3 orbital arrays overhead.", now(), false, "BEACON-NET")
            ),
            "TELEM-FEED" to listOf(
                Transmission("SENSORS-7", "Passive scan complete. Ambient temp 28.4C. Radiation: background only.", now(), false, "TELEM-FEED")
            )
        )

        val initSatellites = listOf(
            SatelliteLink("QSAT-ALPHA", "LOCKED", -62),
            SatelliteLink("QSAT-BETA", "ACQUIRING", -94),
            SatelliteLink("QSAT-GAMMA", "ORBITING", -72)
        )

        _state.update {
            it.copy(
                // Seeded traffic triggers one pulse on load (the dot's permitted "at rest" state is
                // silent; a fresh channel with unread seed traffic pulses once, then settles).
                channels = initChannels.map { c -> c.copy(pulseTrigger = 1) },
                transmissions = initTransmissions,
                satellites = initSatellites,
                systemLogs = listOf(
                    SystemLogEntry("COMMS terminal initialized.", now(), LogType.INFO),
                    SystemLogEntry("Callsign channels loaded.", now(), LogType.INFO),
                    SystemLogEntry("Link verified. Protocol secure.", now(), LogType.SECURE)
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
        appendTransmission(channelName, Transmission("OPERATOR", input, now(), true, channelName))
        _state.update { it.copy(currentInput = "") }
        addLog("Transmission uplinked on $channelName: \"$input\"", LogType.INFO)
    }

    /*
     * Manual, Operator-triggered test affordance for the live-pulse dot (Core Apps Fix-Pass identity
     * fix). Deliberately NOT a timer/loop -- one tap, one bounded event, exactly like every other
     * appended transmission. Fires seeded canned traffic from the channel's own callsign.
     */
    fun simulateIncomingTransmission(channelName: String) {
        val channel = _state.value.channels.firstOrNull { it.name == channelName } ?: return
        appendTransmission(
            channelName,
            Transmission(channel.callsign, "Signal check -- ${channel.callsign} reads you five by five.", now(), false, channelName)
        )
        addLog("Incoming transmission received on $channelName.", LogType.SECURE)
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

    // ---------- beacon net (a bounded, single action -- not a simulator loop) ----------

    fun triggerDistressBeacon() {
        val id = "B-${(100..999).random()}"
        _state.update { it.copy(activeBeacons = it.activeBeacons + id) }
        addLog("HIGH-PRIORITY DISTRESS BEACON DEPLOYED: call ID $id", LogType.ERROR)
        // One bounded follow-up beat confirming satellite routing -- a single delay, not a loop.
        viewModelScope.launch {
            delay(1000)
            addLog("Distress beacon $id routed through QSAT-ALPHA satellite.", LogType.SECURE)
        }
    }

    fun clearBeacons() {
        _state.update { it.copy(activeBeacons = emptyList()) }
        addLog("All active beacons deactivated.", LogType.INFO)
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

    }
}
