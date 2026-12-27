package com.quantumos.radio

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.quantumos.core.RadioCatalog
import com.quantumos.core.RadioStation
import com.quantumos.radio.stream.ReceptionState
import com.quantumos.radio.stream.StreamPlayer
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import com.quantumos.core.RadioBand
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.quantumos.core.WxFix
import com.quantumos.core.WxPlanner
import com.quantumos.core.WxState
import com.quantumos.radio.stream.PinnedStations
import com.quantumos.radio.stream.RadioDirectory
import com.quantumos.radio.stream.WeatherClient
import com.quantumos.appshell.SettingsStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/*
 * RadioViewModel -- ported from the standalone repo's com.example.radio.RadioViewModel (Core Apps
 * Fix-Pass, Decision 86). Tuning/band/preset/reception/volume/stealth logic carries over unchanged --
 * it was already correct. DELETED per the Director ruling (not ported, not optional):
 *  - phosphorTheme / cyclePhosphorTheme: the docked module now takes its active phosphor hue from a
 *    local PhosphorHue selection in RadioActivity (matching how Optics/Nav do it), not a private
 *    PhosphorTheme enum duplicating :core's PhosphorHue.
 *  - isDecoding / decodeLog / decodedResult / customInput / isDecoderPaneOpen / setCustomInput /
 *    setDecoderPaneOpen / startSignalDecoding(): the whole cryptographic signal-decoder feature.
 *    RADIO is a pure content-receiver; see docs/future-signal/radio-decoder.md for where the original
 *    implementation still lives (untouched, in the standalone rollback repo).
 *
 * State that must survive fold/unfold/rotate lives here in a ViewModel, per this repo's platform rule
 * (CLAUDE.md), not in composition.
 */

// RadioBand moved to :core (round 7). The station catalogue needs it and :core is where domain
// types live per CLAUDE.md; two copies of the same three-value enum in two modules is the same
// duplication this OS keeps having to undo. Imported above.


data class RadioPreset(
    val frequency: String,
    val name: String,
    val description: String,
    val isEncrypted: Boolean = false
)

class RadioViewModel(app: Application) : AndroidViewModel(app) {


    // Current Band (FM, AM, WX)
    private val _currentBand = MutableStateFlow(RadioBand.FM)
    val currentBand: StateFlow<RadioBand> = _currentBand.asStateFlow()

    // Current Frequency (Double represented as String for smooth tuning and display)
    private val _frequency = MutableStateFlow("94.5")
    val frequency: StateFlow<String> = _frequency.asStateFlow()

    // Mechanical Volume level (0 - 100)
    private val _volume = MutableStateFlow(65)
    val volume: StateFlow<Int> = _volume.asStateFlow()

    // Stealth Mode (dims screen, mutes audio, maintains color saturation)
    private val _stealthMode = MutableStateFlow(false)
    val stealthMode: StateFlow<Boolean> = _stealthMode.asStateFlow()

    // Preset list per band with post-apocalyptic used-future flavor. Carries over as-is (already
    // correct per the earlier audit). isEncrypted is a content descriptor only -- it flags a station
    // as a known-encrypted transmission RADIO can tune to but not decode; it does not imply RADIO
    // itself performs any decoding (that capability was removed -- see radio-decoder.md).
    val fmPresets = listOf(
        RadioPreset("90.1", "RANGER HQ", "Tactical battlefield updates", false),
        RadioPreset("94.5", "GLOW AMBIENT", "Eerie pre-war radio broadcast", false),
        RadioPreset("101.3", "APOCALYPSE NEWS", "Independent survivalist bulletins", false),
        RadioPreset("107.9", "CRYPTIC BEACON", "Encrypted digital anomalous telemetry", true)
    )

    val amPresets = listOf(
        RadioPreset("640", "AUTOMATED MORSE", "Self-regulating emergency beacon", false),
        RadioPreset("1120", "BUNKER ALPHA", "Pre-war automated SOS distress loop", true),
        RadioPreset("1540", "MERCHANT HUB", "Post-apocalyptic barter & supply loop", false)
    )

    val wxPresets = listOf(
        RadioPreset("162.40", "WX-1 ATMO-ALERT", "Radiation levels and cloud metrics", false),
        RadioPreset("162.47", "WX-2 CHEM-WARN", "Tox-cloud vectors and chemical rain", false)
    )

    /*
     * The receiver (round 7). RADIO previously had NO player of any kind -- no MediaPlayer, no
     * stream, nothing. Reception was distance-to-a-hardcoded-preset, so the meter moved and the
     * speaker never did.
     *
     * The player owns real connection state and this ViewModel simply reports it. Nothing here
     * computes a plausible-looking signal any more.
     */
    private val player = StreamPlayer(app.applicationContext, viewModelScope)

    val reception: StateFlow<ReceptionState> = player.state
    val tunedStation: StateFlow<RadioStation?> = player.station

    /*
     * The Operator's own pinned stations, added to the bundled set.
     *
     * This is the answer to the bundled-list problem neither of us could solve by guessing at stream
     * URLs: the offline set fills itself with stations that were confirmed PLAYING on this device.
     */
    private val pinStore = PinnedStations(app.applicationContext)
    private val _pinned = MutableStateFlow(pinStore.load())
    val pinned: StateFlow<List<RadioStation>> = _pinned.asStateFlow()

    // ---- live directory ----
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<RadioStation>>(emptyList())
    val searchResults: StateFlow<List<RadioStation>> = _searchResults.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private val _searchNote = MutableStateFlow("")
    val searchNote: StateFlow<String> = _searchNote.asStateFlow()

    fun updateSearch(q: String) { _searchQuery.value = q }

    /*
     * A directory outage costs the Operator a SEARCH BOX, never a station: the bundled catalogue is
     * always in the band lists and results only ever add to it. That is the Director's "fallback if
     * the live directory goes down", implemented as a property of the layout rather than a catch.
     */
    fun runSearch() {
        val q = _searchQuery.value.trim()
        if (q.isBlank() || _searching.value) return
        viewModelScope.launch {
            _searching.value = true
            _searchNote.value = ""
            val results = RadioDirectory.search(q)
            _searchResults.value = results
            _searchNote.value = when {
                results.isEmpty() -> "NO MATCH — OR DIRECTORY UNREACHABLE. BUNDLED SET STILL AVAILABLE."
                else -> "${results.size} TRANSMITTERS FOUND"
            }
            _searching.value = false
        }
    }

    fun pin(station: RadioStation) {
        _pinned.value = pinStore.pin(station.copy(band = _currentBand.value))
    }

    fun unpin(id: String) { _pinned.value = pinStore.unpin(id) }

    fun isPinned(id: String): Boolean = _pinned.value.any { it.id == id }

    // ---- WX ----
    private val _wx = MutableStateFlow(WxState())
    val wx: StateFlow<WxState> = _wx.asStateFlow()

    /** The JMA office the Operator set by hand, or null to take the area from the position. */
    private val _wxArea = MutableStateFlow(SettingsStore.loadWxArea(app))
    val wxArea: StateFlow<String?> = _wxArea.asStateFlow()

    private var wxJob: Job? = null

    /*
     * Real weather for the Operator's real position, replacing the invented `WX-1 ATMO-ALERT`
     * readings.
     *
     * It asks for one fix when the last known one is over five minutes old, and waits eight seconds at
     * most: warnings for the town the Operator left an hour ago are the wrong warnings. RADIO still
     * never holds the GPS awake. The position's age and accuracy go along with it: the panel shows the
     * one, and the other decides whether the unit may be on either side of a border.
     *
     * With no fix, a region forced in CONFIG or an area set by hand still says where to look. With
     * none of the three the band says so instead of quietly showing weather for nowhere.
     */
    fun refreshWx() {
        // A newer request replaces the one under way, which may be for an area just changed.
        wxJob?.cancel()
        wxJob = viewModelScope.launch {
            _wx.value = _wx.value.copy(loading = true)
            val plan = WxPlanner.plan(
                fix = position(),
                forced = SettingsStore.loadWxRegionOverride(getApplication()),
                handSet = _wxArea.value,
            )
            _wx.value = if (plan == null) {
                WxState(
                    forecastError = "NO POSITION FIX \u2014 OPEN MAPS ONCE TO ACQUIRE ONE, " +
                        "SET A JAPANESE AREA BELOW, OR FORCE A REGION IN CONFIG",
                )
            } else {
                WeatherClient.load(plan)
            }
        }
    }

    /** Set the warning area by hand, or hand it back to the position with null, and read again. */
    fun setWxArea(code: String?) {
        SettingsStore.saveWxArea(getApplication(), code)
        _wxArea.value = code
        refreshWx()
    }

    private suspend fun position(): WxFix? {
        val ctx = getApplication<Application>().applicationContext
        val granted = ContextCompat.checkSelfPermission(
            ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val known = runCatching {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        }.getOrNull()
        val fresh = known != null && System.currentTimeMillis() - known.time in 0..FRESH_FIX_MS
        val best = if (fresh) known else withTimeoutOrNull(FIX_WAIT_MS) { measure(ctx, lm) } ?: known
        return best?.let {
            WxFix(
                latitude = it.latitude,
                longitude = it.longitude,
                atMs = it.time,
                // Android always gives an accuracy with a measured fix. Without one, nothing vouches for it.
                accuracyKm = if (it.hasAccuracy()) it.accuracy / 1000.0 else Double.NaN,
            )
        }
    }

    /** One fix, measured now. The position is let go as soon as it has answered. */
    private suspend fun measure(ctx: Context, lm: LocationManager): Location? {
        val on = lm.getProviders(true)
        val provider = listOf(
            LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER,
        ).firstOrNull { it in on } ?: return null
        return suspendCancellableCoroutine { wait ->
            val stop = CancellationSignal()
            wait.invokeOnCancellation { stop.cancel() }
            try {
                lm.getCurrentLocation(provider, stop, ctx.mainExecutor) { if (wait.isActive) wait.resume(it) }
            } catch (e: SecurityException) {
                if (wait.isActive) wait.resume(null)
            } catch (e: IllegalArgumentException) {
                if (wait.isActive) wait.resume(null)
            }
        }
    }

    private companion object {
        const val FRESH_FIX_MS = 5 * 60_000L
        const val FIX_WAIT_MS = 8_000L
    }

    /** Stations available on the current band, bundled plus pinned. */
    val stations: StateFlow<List<RadioStation>> = combine(_currentBand, _pinned) { band, extra ->
        RadioCatalog.forBand(band, extra)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RadioCatalog.forBand(RadioBand.FM))

    /** Tune to a station and actually open its stream. */
    fun tuneTo(station: RadioStation) {
        _frequency.value = station.dial
        player.setVolume(_volume.value)
        player.tune(station)
    }

    /** Silence the receiver without forgetting the station. */
    fun stopPlayback() = player.stop()

    /**
     * Nearest station to the current dial position on this band, or null if the band is empty.
     * This is what makes the dial mean something: turning it selects a real transmitter.
     */
    fun nearestStation(): RadioStation? {
        val current = _frequency.value.toDoubleOrNull() ?: return null
        return stations.value
            .filter { it.playable }
            .minByOrNull { kotlin.math.abs((it.dial.toDoubleOrNull() ?: return@minByOrNull Double.MAX_VALUE) - current) }
    }

    override fun onCleared() {
        // A leaked MediaPlayer keeps audio focus and goes on playing after the module is gone.
        player.release()
        super.onCleared()
    }

    fun selectBand(band: RadioBand) {
        _currentBand.value = band
        // Set fallback start frequency for the band
        val defaultFreq = when (band) {
            RadioBand.FM -> "94.5"
            RadioBand.AM -> "640"
            RadioBand.WX -> "162.40"
        }
        _frequency.value = defaultFreq
    }

    fun tuneFrequency(newFreq: String) {
        _frequency.value = newFreq
    }

    fun setVolume(vol: Int) {
        _volume.value = vol.coerceIn(0, 100)
        // The volume control was previously a number on screen and nothing else.
        player.setVolume(_volume.value)
    }

    fun toggleStealthMode() {
        _stealthMode.value = !_stealthMode.value
    }

    /*
     * The old `updateReception()` lived here: it measured the dial's distance to the nearest
     * hardcoded preset and turned that into a percentage. It is deleted rather than kept alongside
     * the real thing -- a meter that reports geometry while the audio reports the network would be
     * two answers to one question, and the wrong one was the confident-looking one.
     *
     * Reception is now `player.state`, which is the receiver's own account of itself.
     */
}
