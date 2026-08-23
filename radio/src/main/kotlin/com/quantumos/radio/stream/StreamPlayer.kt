package com.quantumos.radio.stream

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.quantumos.core.PlaylistParser
import com.quantumos.core.RadioStation
import com.quantumos.core.StreamUrlKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import com.quantumos.core.PortalParser
import com.quantumos.core.StreamSecurity

/*
 * RADIO's receiver. The module's first audio output of any kind.
 *
 * WHAT IT REPLACES. RADIO had no player at all — no MediaPlayer, no stream, nothing. "Reception"
 * was computed from how close the dial sat to a hardcoded preset, so the meter moved and the
 * speaker never did. Everything visible was a prop around an absence.
 *
 * WHY RECEPTION IS NOW REAL. [ReceptionState] is the player's own connection state, not a distance
 * calculation. The carrier meter finally reads something true: RESOLVING while a playlist is being
 * unwrapped, CONNECTING while the socket opens, BUFFERING when the network cannot keep up, LIVE
 * when audio is actually coming out, LOST with a stated reason when it is not. That is the same
 * discipline as SIGNAL's real sensors and QUARK's honest MODEL: NOT IMPORTED line.
 *
 * THE PLAYLIST STEP IS NOT OPTIONAL. Six of the ten supplied stations are `.m3u` files — plain-text
 * playlists, NOT the `.m3u8` HLS the platform player understands. Handing MediaPlayer an `.m3u`
 * produces an error, not audio. Each is fetched and parsed first (see :core's PlaylistParser), which
 * costs one small HTTP round-trip before the stream opens and is why RESOLVING is a visible state
 * rather than hidden inside CONNECTING.
 */
sealed interface ReceptionState {
    data object Off : ReceptionState
    data object Resolving : ReceptionState
    data object Connecting : ReceptionState
    data object Buffering : ReceptionState
    data object Live : ReceptionState
    data class Lost(val reason: String) : ReceptionState

    /*
     * The carrier meter's fill, 0..100.
     *
     * These are DELIBERATELY discrete steps rather than a continuous quality number. The old meter
     * produced a smooth percentage from dial geometry, which looked like a measurement and was not
     * one -- a stream is connected or it is not, and the honest intermediate states are the stages of
     * getting there. A field instrument that reports "73% reception" on a digital stream is lying
     * with more precision than the truth has.
     */
    val meter: Int
        get() = when (this) {
            Off -> 0
            Resolving -> 20
            Connecting -> 45
            Buffering -> 70
            Live -> 100
            is Lost -> 0
        }

    /** What the readout says. Terse, upper case, house voice. */
    val label: String
        get() = when (this) {
            Off -> "STANDBY"
            Resolving -> "RESOLVING"
            Connecting -> "ACQUIRING"
            Buffering -> "BUFFERING"
            Live -> "CARRIER LOCK"
            is Lost -> reason
        }

    val isFault: Boolean get() = this is Lost
}

class StreamPlayer(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<ReceptionState>(ReceptionState.Off)
    val state: StateFlow<ReceptionState> = _state.asStateFlow()

    private val _station = MutableStateFlow<RadioStation?>(null)
    val station: StateFlow<RadioStation?> = _station.asStateFlow()

    private var player: MediaPlayer? = null
    private var tuneJob: Job? = null

    /** 0..100, applied to the live stream. Kept here so the dial's volume control is real too. */
    private var volumePercent: Int = 65

    fun tune(target: RadioStation) {
        // A station the catalogue already knows is unplayable never reaches the network. Saying why
        // beats a generic connection failure the Operator would have to guess at.
        target.unavailableReason?.let {
            stopInternal()
            _station.value = target
            _state.value = ReceptionState.Lost(it)
            return
        }

        tuneJob?.cancel()
        stopInternal()
        _station.value = target

        tuneJob = scope.launch {
            /*
             * The resolution chain: PORTAL -> PLAYLIST -> STREAM, then an HTTPS preference.
             *
             * Each hop is a real indirection an Operator should not have to unpick by hand. A
             * station page is what you get by copying the address bar; a `.pls` is what the page
             * links to; the stream is what the `.pls` contains. Doing all three here is what lets
             * the Director paste a URL that works in a browser and have it work on the dial.
             */
            val resolved: String? = when (target.kind) {
                StreamUrlKind.DIRECT -> target.url

                StreamUrlKind.PLAYLIST -> {
                    _state.value = ReceptionState.Resolving
                    resolvePlaylist(target.url)
                }

                StreamUrlKind.PORTAL -> {
                    _state.value = ReceptionState.Resolving
                    val html = fetchText(target.url)
                    val playlist = html?.let { PortalParser.firstPlaylist(it, target.url) }
                    when {
                        html == null -> null
                        playlist == null -> {
                            _state.value = ReceptionState.Lost("NO PLAYLIST ON STATION PAGE")
                            return@launch
                        }
                        else -> resolvePlaylist(playlist)
                    }
                }

                StreamUrlKind.NOT_A_STREAM -> {
                    _state.value = ReceptionState.Lost("NOT AN AUDIO STREAM")
                    return@launch
                }
            }

            if (resolved == null) {
                _state.value = ReceptionState.Lost("COULD NOT RESOLVE A STREAM")
                return@launch
            }
            open(resolved)
        }
    }

    /*
     * Fetch a `.m3u`/`.pls` and pull the first stream out of it.
     *
     * Deliberately follows redirects and reads only the head of the body: these files are a few
     * hundred bytes and a mislabelled URL that actually returns a megabyte of audio must not be
     * swallowed whole while the Operator waits.
     */
    private suspend fun resolvePlaylist(url: String): String? =
        fetchText(url)?.let { PlaylistParser.firstStream(it) }

    /*
     * Fetch a small text resource — a playlist or a station page.
     *
     * Reads only the head of the body: these are a few kilobytes, and a mislabelled URL that
     * actually returns a megabyte of audio must not be swallowed whole while the Operator waits.
     * A User-Agent is set because some station pages refuse the default Java one outright.
     */
    private suspend fun fetchText(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "QuantumOS-Radio/1.0")
            }
            conn.inputStream.use { it.readNBytes(256 * 1024).toString(Charsets.UTF_8) }
        }.getOrNull()
    }

    /*
     * Open the stream, preferring HTTPS and falling back to the original on failure.
     *
     * This is the fix for the most likely cause of the Director's silent SomaFM dial: those
     * playlists resolve to `http://ice*.somafm.com/...`, and Android blocks cleartext app-wide, so
     * the stream was refused before it ever reached the network. Upgrading is tried FIRST rather
     * than rewriting outright -- not every host serves TLS on the same path, and silently turning a
     * working http mount into a broken https one would trade one invisible failure for another.
     */
    private fun open(url: String) {
        val upgraded = StreamSecurity.upgrade(url)
        if (upgraded != url) {
            fallbackUrl = url
            openExact(upgraded)
        } else {
            fallbackUrl = null
            openExact(url)
        }
    }

    /** Set while an HTTPS-upgraded attempt is in flight; the cleartext original to retry once. */
    private var fallbackUrl: String? = null

    private fun openExact(url: String) {
        _state.value = ReceptionState.Connecting
        val mp = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            setOnPreparedListener {
                applyVolume(this)
                it.start()
                // Prepared means the upgrade held; drop the retry so a later mid-stream error is
                // reported as the fault it is rather than silently reconnecting over cleartext.
                fallbackUrl = null
                _state.value = ReceptionState.Live
            }
            // Real buffering, reported. A stall on a field connection is information, not something
            // to hide behind a still meter.
            setOnInfoListener { _, what, _ ->
                when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> _state.value = ReceptionState.Buffering
                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> _state.value = ReceptionState.Live
                }
                false
            }
            setOnErrorListener { _, what, extra ->
                // One retry, and only on the HTTPS-upgrade path. Without the guard a genuinely dead
                // station would retry forever; with it, the upgrade costs at most one extra attempt.
                val retry = fallbackUrl
                if (retry != null) {
                    fallbackUrl = null
                    stopInternal()
                    openExact(retry)
                } else {
                    _state.value = ReceptionState.Lost(describeError(what, extra))
                    stopInternal()
                }
                true
            }
        }
        player = mp
        runCatching {
            mp.setDataSource(context, android.net.Uri.parse(url))
            mp.prepareAsync()
        }.onFailure {
            _state.value = ReceptionState.Lost("CANNOT OPEN STREAM")
            stopInternal()
        }
    }

    /*
     * MediaPlayer's error codes are opaque integers. Translated here because "CARRIER LOST (-1004)"
     * tells the Operator nothing, and the two cases that actually happen in the field -- no route to
     * the host, and a stream the device cannot decode -- want different responses from them.
     */
    private fun describeError(what: Int, extra: Int): String = when {
        extra == MediaPlayer.MEDIA_ERROR_IO -> "NO ROUTE TO TRANSMITTER"
        extra == MediaPlayer.MEDIA_ERROR_TIMED_OUT -> "CARRIER TIMED OUT"
        extra == MediaPlayer.MEDIA_ERROR_UNSUPPORTED ||
            extra == MediaPlayer.MEDIA_ERROR_MALFORMED -> "UNSUPPORTED ENCODING"
        what == MediaPlayer.MEDIA_ERROR_SERVER_DIED -> "TRANSMITTER DROPPED"
        else -> "CARRIER LOST"
    }

    fun setVolume(percent: Int) {
        volumePercent = percent.coerceIn(0, 100)
        player?.let(::applyVolume)
    }

    private fun applyVolume(mp: MediaPlayer) {
        val v = volumePercent / 100f
        runCatching { mp.setVolume(v, v) }
    }

    /** Silence without forgetting which station was tuned, so RESUME is one tap. */
    fun stop() {
        tuneJob?.cancel()
        stopInternal()
        _state.value = ReceptionState.Off
    }

    private fun stopInternal() {
        player?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
        player = null
    }

    /** Must be called from the owner's onCleared: a leaked MediaPlayer keeps the audio focus. */
    fun release() {
        tuneJob?.cancel()
        stopInternal()
        _state.value = ReceptionState.Off
        _station.value = null
    }
}
