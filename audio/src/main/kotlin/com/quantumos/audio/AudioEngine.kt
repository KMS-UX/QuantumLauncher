package com.quantumos.audio

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.sin

data class AudioTrackInfo(
    val title: String,
    val file: File,
    val isSynthetic: Boolean,
    val durationText: String,
    /** False when the file can't be opened as sound. */
    val isPlayable: Boolean = true
)

/*
 * AUDIO's real domain logic -- ported from the standalone repo's AudioEngine.kt (Core Apps Fix-Pass,
 * Decision 86). MediaRecorder/MediaPlayer wiring and the live-amplitude polling loop are kept as-is
 * (they were already correctly gated on the recording/playing flags in the source app). Everything
 * that used to reach into the standalone app's own QuantumState.addLog / SoundSynthesizer is dropped:
 * this class emits plain log lines on its own SharedFlow instead, and carries no sound dependency (no
 * shared SoundEngine is reachable from a docked library module yet -- same category of gap as the
 * AiAssistBridge placeholder in :core; not attempted here).
 *
 * Owned by AudioViewModel (constructed with applicationContext + viewModelScope) rather than kept as
 * a process-wide singleton object, so its lifetime matches the ViewModel's and there is nothing to
 * leak across Activity recreation.
 *
 * "PLEASE STANDBY" real-wait rule: MediaRecorder/MediaPlayer prepare()+start() are blocking hardware
 * calls. FieldRecorder and playTrack() both report "preparing" before doing that blocking work off
 * the main thread, so the screen can show the real PleaseStandbyCard for the real
 * hardware-allocation wait -- not a fake artificial delay, and not the old app's PIN-lock misuse of
 * that card.
 */
class AudioEngine(
    private val appContext: Context,
    private val scope: CoroutineScope
) {
    private var mediaPlayer: MediaPlayer? = null

    private val _logEvents = MutableSharedFlow<String>(replay = 0, extraBufferCapacity = 16)
    val logEvents: SharedFlow<String> = _logEvents.asSharedFlow()

    // Player state
    private val _trackList = MutableStateFlow<List<AudioTrackInfo>>(emptyList())
    val trackList: StateFlow<List<AudioTrackInfo>> = _trackList.asStateFlow()

    private val _currentTrack = MutableStateFlow<AudioTrackInfo?>(null)
    val currentTrack: StateFlow<AudioTrackInfo?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isPreparingPlayback = MutableStateFlow(false)
    val isPreparingPlayback: StateFlow<Boolean> = _isPreparingPlayback.asStateFlow()

    private val _playbackProgress = MutableStateFlow(0f)
    val playbackProgress: StateFlow<Float> = _playbackProgress.asStateFlow()

    private val _playbackTime = MutableStateFlow("00:00")
    val playbackTime: StateFlow<String> = _playbackTime.asStateFlow()

    private val _playbackDuration = MutableStateFlow("00:00")
    val playbackDuration: StateFlow<String> = _playbackDuration.asStateFlow()

    private val _playbackSpectrum = MutableStateFlow<List<Float>>(List(16) { 0.1f })
    val playbackSpectrum: StateFlow<List<Float>> = _playbackSpectrum.asStateFlow()

    // Recorder state, read straight from the one recorder.
    val isRecording: StateFlow<Boolean> =
        FieldRecorder.phase.map { it == FieldRecorder.Phase.RECORDING }
            .stateIn(scope, SharingStarted.Eagerly, FieldRecorder.phase.value == FieldRecorder.Phase.RECORDING)
    val isPreparingRecorder: StateFlow<Boolean> =
        FieldRecorder.phase.map { it == FieldRecorder.Phase.PREPARING }
            .stateIn(scope, SharingStarted.Eagerly, FieldRecorder.phase.value == FieldRecorder.Phase.PREPARING)
    val recordingTime: StateFlow<String> =
        FieldRecorder.tenths.map { AudioTimeFormat.tenthsToClock(it) }
            .stateIn(scope, SharingStarted.Eagerly, AudioTimeFormat.tenthsToClock(FieldRecorder.tenths.value))
    val liveAmplitude: StateFlow<Float> = FieldRecorder.amplitude
    val isMicrophoneTaken: StateFlow<Boolean> = FieldRecorder.silenced
    val recorderNotice: StateFlow<FieldRecorder.Notice?> = FieldRecorder.notice

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private var playerPollJob: Job? = null

    fun initTracks() {
        scope.launch(Dispatchers.IO) {
            val syntheticDir = File(appContext.filesDir, "synthetic")
            if (!syntheticDir.exists()) syntheticDir.mkdirs()

            val log1 = File(syntheticDir, "field_log_01.wav")
            if (!log1.exists()) generateMelodyWav(log1, SAMPLE_RATE, 8.0)

            val log2 = File(syntheticDir, "cosmic_static.wav")
            if (!log2.exists()) generateStaticWav(log2, SAMPLE_RATE, 10.0)

            val log3 = File(syntheticDir, "quark_diag.wav")
            if (!log3.exists()) generateDiagWav(log3, SAMPLE_RATE, 6.0)

            refreshTrackListInternal()
        }
    }

    fun refreshTrackList() {
        scope.launch(Dispatchers.IO) { refreshTrackListInternal() }
    }

    @Synchronized
    private fun refreshTrackListInternal() {
        val syntheticDir = File(appContext.filesDir, "synthetic")
        val recordingsDir = File(appContext.filesDir, "recordings")
        val importedDir = File(appContext.filesDir, "imported")
        if (!recordingsDir.exists()) recordingsDir.mkdirs()
        if (!importedDir.exists()) importedDir.mkdirs()

        val list = mutableListOf<AudioTrackInfo>()

        if (syntheticDir.exists()) {
            syntheticDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                val title = when (file.name) {
                    "field_log_01.wav" -> "FIELD_LOG_01.wav"
                    "cosmic_static.wav" -> "COSMIC_STATIC.wav"
                    "quark_diag.wav" -> "QUARK_DIAGNOSTICS.wav"
                    else -> file.name.uppercase()
                }
                list.add(trackFor(title, file, true))
            }
        }
        if (recordingsDir.exists()) {
            recordingsDir.listFiles()?.filter { it != FieldRecorder.currentFile }
                ?.sortedByDescending { it.lastModified() }?.forEach { file ->
                list.add(trackFor(file.name.uppercase(), file, false))
            }
        }
        if (importedDir.exists()) {
            importedDir.listFiles()?.sortedByDescending { it.lastModified() }?.forEach { file ->
                list.add(trackFor(file.name.uppercase(), file, false))
            }
        }

        _trackList.value = list
        if (_currentTrack.value == null && list.isNotEmpty()) {
            _currentTrack.value = list.first()
        }
    }

    fun importAudioFile(uri: Uri, fileName: String) {
        scope.launch(Dispatchers.IO) {
            try {
                val importedDir = File(appContext.filesDir, "imported").apply { mkdirs() }
                val name = RecordingFiles.free(RecordingFiles.safeName(fileName), importedDir.list().orEmpty().toSet())
                val part = File(appContext.cacheDir, "import.part")
                try {
                    appContext.contentResolver.openInputStream(uri)!!.use { input ->
                        FileOutputStream(part).use { output -> input.copyTo(output) }
                    }
                    check(part.renameTo(File(importedDir, name))) { "could not store $name" }
                } finally {
                    part.delete()
                }
                log("SYS: IMPORTED AUDIO -> $name")
                refreshTrackListInternal()
            } catch (e: Exception) {
                log("ERR: IMPORT FAILED -> ${e.localizedMessage}")
            }
        }
    }

    // Reading a length means opening the file, so each one is read once and remembered.
    private val lengths = ConcurrentHashMap<String, String>()

    private fun trackFor(title: String, file: File, synthetic: Boolean): AudioTrackInfo {
        val key = "${file.path}|${file.length()}|${file.lastModified()}"
        val length = lengths.getOrPut(key) { lengthOf(file) ?: "" }
        return AudioTrackInfo(title, file, synthetic, length.ifEmpty { "DAMAGED" }, isPlayable = length.isNotEmpty())
    }

    /** Null when the file can't be opened. That used to be shown as 00:04. */
    private fun lengthOf(file: File): String? {
        val mp = MediaPlayer()
        return try {
            mp.setDataSource(file.absolutePath)
            mp.prepare()
            AudioTimeFormat.millisToClock(mp.duration.toLong())
        } catch (e: Exception) {
            null
        } finally {
            mp.release()
        }
    }

    // --- PLAYBACK ---

    fun selectTrack(track: AudioTrackInfo) {
        stopPlayback()
        _currentTrack.value = track
        log("PLAYER: LOADED TRACK -> ${track.title}")
    }

    fun playTrack(track: AudioTrackInfo) {
        scope.launch {
            stopPlaybackInternal()
            _currentTrack.value = track
            _isPreparingPlayback.value = true

            val prepared = withContext(Dispatchers.IO) {
                runCatching {
                    MediaPlayer().apply {
                        setDataSource(track.file.absolutePath)
                        prepare()
                    }
                }.getOrNull()
            }

            _isPreparingPlayback.value = false
            if (prepared == null) {
                log("ERR: PLAYBACK FAILED FOR ${track.title}")
                return@launch
            }

            mediaPlayer = prepared
            prepared.setOnCompletionListener {
                stopPlayback()
                log("PLAYER: COMPLETED ${track.title}")
            }
            prepared.start()
            _isPlaying.value = true
            _playbackDuration.value = AudioTimeFormat.millisToClock(prepared.duration.toLong())
            log("PLAYER: PLAYING ${track.title}")
            startPlayerPolling()
        }
    }

    fun togglePlayback() {
        val track = _currentTrack.value ?: return
        if (_isPlaying.value) {
            mediaPlayer?.pause()
            _isPlaying.value = false
            log("PLAYER: PAUSED ${track.title}")
        } else if (mediaPlayer != null) {
            mediaPlayer?.start()
            _isPlaying.value = true
            log("PLAYER: RESUMED ${track.title}")
            startPlayerPolling()
        } else {
            playTrack(track)
        }
    }

    fun stopPlayback() {
        scope.launch { stopPlaybackInternal() }
    }

    private fun stopPlaybackInternal() {
        playerPollJob?.cancel()
        mediaPlayer?.let {
            runCatching { if (it.isPlaying) it.stop() }
            it.release()
        }
        mediaPlayer = null
        _isPlaying.value = false
        _playbackProgress.value = 0f
        _playbackTime.value = "00:00"
        _playbackSpectrum.value = List(16) { 0.1f }
    }

    private fun startPlayerPolling() {
        playerPollJob?.cancel()
        playerPollJob = scope.launch {
            while (_isPlaying.value) {
                mediaPlayer?.let { mp ->
                    try {
                        val current = mp.currentPosition
                        val total = mp.duration
                        if (total > 0) {
                            _playbackProgress.value = current.toFloat() / total
                            _playbackTime.value = AudioTimeFormat.millisToClock(current.toLong())
                        }
                        // Vintage frequency-bar simulation -- correctly gated already (this loop only
                        // runs while _isPlaying is true; it stops the instant playback stops).
                        _playbackSpectrum.value = List(16) { index ->
                            val base = sin(System.currentTimeMillis().toDouble() / 150.0 + index).toFloat()
                            val noise = (Math.random().toFloat() * 0.3f)
                            (0.3f + base * 0.3f + noise).coerceIn(0.05f, 1.0f)
                        }
                    } catch (e: Exception) {
                        // ignore transient state races
                    }
                }
                delay(100)
            }
        }
    }

    // --- RECORDER --- the recorder itself is FieldRecorder, which outlives this screen.

    fun startRecording() {
        if (FieldRecorder.phase.value != FieldRecorder.Phase.IDLE) return
        stopPlaybackInternal()
        RecorderService.start(appContext)
    }

    fun stopRecording() = FieldRecorder.stop()

    /** Copies every recording to the phone's Recordings folder, where uninstalling can't reach it. */
    fun exportRecordings() {
        if (!_isExporting.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            val busy = FieldRecorder.currentFile
            val files = FieldRecorder.recordingsDir(appContext).listFiles().orEmpty().filter { it != busy }
            val done = RecordingExport.copyAll(appContext, files)
            _isExporting.value = false
            val where = RecordingExport.FOLDER.trimEnd('/').uppercase()
            when {
                done.failed > 0 -> FieldRecorder.say("${done.failed} NOT COPIED, ${done.copied + done.already} IN $where", true)
                files.isEmpty() -> FieldRecorder.say("NOTHING TO COPY YET", false)
                else -> FieldRecorder.say("${done.copied + done.already} RECORDINGS IN $where", false)
            }
        }
    }

    fun deleteRecording(track: AudioTrackInfo) {
        if (track.isSynthetic || track.file == FieldRecorder.currentFile) return
        // Its copy may be half made, and then neither would be left.
        if (_isExporting.value) return FieldRecorder.say("NOT DELETED // WAIT FOR THE COPY TO FINISH", warn = true)
        scope.launch {
            if (_currentTrack.value?.file == track.file) {
                stopPlaybackInternal()
                _currentTrack.value = null
            }
            val gone = withContext(Dispatchers.IO) { track.file.delete() }
            FieldRecorder.say(if (gone) "DELETED // ${track.title}" else "NOT DELETED // ${track.title}", warn = !gone)
            refreshTrackList()
        }
    }

    /** The screen is going for good. A recording goes on without it, playback doesn't. */
    fun release() = stopPlaybackInternal()

    // --- synthetic demo content (pure math -> WAV, no external deps) ---

    private fun writeWavHeader(out: FileOutputStream, totalAudioLen: Int, totalDataLen: Int, sampleRate: Int) {
        val header = ByteArray(44)
        val byteRate = sampleRate * 2

        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte()
        header[5] = ((totalDataLen shr 8) and 0xff).toByte()
        header[6] = ((totalDataLen shr 16) and 0xff).toByte()
        header[7] = ((totalDataLen shr 24) and 0xff).toByte()
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0
        header[20] = 1; header[21] = 0
        header[22] = 1; header[23] = 0
        header[24] = (sampleRate and 0xff).toByte()
        header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte()
        header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = 2; header[33] = 0
        header[34] = 16; header[35] = 0
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        header[40] = (totalAudioLen and 0xff).toByte()
        header[41] = ((totalAudioLen shr 8) and 0xff).toByte()
        header[42] = ((totalAudioLen shr 16) and 0xff).toByte()
        header[43] = ((totalAudioLen shr 24) and 0xff).toByte()

        out.write(header, 0, 44)
    }

    private fun generateMelodyWav(file: File, sampleRate: Int, duration: Double) {
        val totalSamples = (sampleRate * duration).toInt()
        val totalAudioLen = totalSamples * 2
        val totalDataLen = totalAudioLen + 36
        try {
            FileOutputStream(file).use { fos ->
                writeWavHeader(fos, totalAudioLen, totalDataLen, sampleRate)
                val pcmBuffer = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
                val notes = doubleArrayOf(329.63, 392.00, 440.00, 523.25, 587.33, 659.25, 783.99, 880.00)
                for (i in 0 until totalSamples) {
                    val t = i.toDouble() / sampleRate
                    val noteIdx = ((t / 0.3).toInt() % notes.size)
                    val baseFreq = notes[noteIdx]
                    val angle = 2.0 * Math.PI * baseFreq * t
                    val primaryWave = sin(angle)
                    val subHarmonic = sin(2.0 * Math.PI * (baseFreq * 0.5) * t) * 0.4
                    val thirdHarmonic = sin(2.0 * Math.PI * (baseFreq * 3.0) * t) * 0.15
                    val noteTime = t % 0.3
                    val envelope = kotlin.math.exp(-8.0 * noteTime)
                    val combined = (primaryWave + subHarmonic + thirdHarmonic) * 0.3 * envelope
                    pcmBuffer.putShort((combined * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                }
                fos.write(pcmBuffer.array())
            }
        } catch (e: Exception) {
            // best-effort synthetic demo content; a failure here just leaves the track list shorter
        }
    }

    private fun generateStaticWav(file: File, sampleRate: Int, duration: Double) {
        val totalSamples = (sampleRate * duration).toInt()
        val totalAudioLen = totalSamples * 2
        val totalDataLen = totalAudioLen + 36
        try {
            FileOutputStream(file).use { fos ->
                writeWavHeader(fos, totalAudioLen, totalDataLen, sampleRate)
                val pcmBuffer = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until totalSamples) {
                    val t = i.toDouble() / sampleRate
                    val rawNoise = (Math.random() * 2.0 - 1.0)
                    val cosmicWind = 0.5 + 0.3 * sin(2.0 * Math.PI * 0.2 * t) + 0.2 * sin(2.0 * Math.PI * 3.0 * t)
                    val combined = rawNoise * 0.08 * cosmicWind
                    pcmBuffer.putShort((combined * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                }
                fos.write(pcmBuffer.array())
            }
        } catch (e: Exception) {
            // best-effort
        }
    }

    private fun generateDiagWav(file: File, sampleRate: Int, duration: Double) {
        val totalSamples = (sampleRate * duration).toInt()
        val totalAudioLen = totalSamples * 2
        val totalDataLen = totalAudioLen + 36
        try {
            FileOutputStream(file).use { fos ->
                writeWavHeader(fos, totalAudioLen, totalDataLen, sampleRate)
                val pcmBuffer = ByteBuffer.allocate(totalSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until totalSamples) {
                    val t = i.toDouble() / sampleRate
                    val pulseCycle = t % 0.5
                    val sweepFreq = if (pulseCycle < 0.15) 1200.0 - (1000.0 * (pulseCycle / 0.15)) else 440.0
                    val primaryWave = sin(2.0 * Math.PI * sweepFreq * t)
                    val envelope = if (pulseCycle < 0.2) kotlin.math.exp(-6.0 * pulseCycle) else 0.0
                    val tickCycle = t % 0.1
                    val tickWave = if (tickCycle < 0.01) {
                        sin(2.0 * Math.PI * 2000.0 * t) * kotlin.math.exp(-300.0 * tickCycle) * 0.2
                    } else 0.0
                    val combined = (primaryWave * 0.2 * envelope) + tickWave
                    pcmBuffer.putShort((combined * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                }
                fos.write(pcmBuffer.array())
            }
        } catch (e: Exception) {
            // best-effort
        }
    }

    private fun log(message: String) {
        _logEvents.tryEmit(message)
    }

    companion object {
        private const val SAMPLE_RATE = 22050
    }
}
