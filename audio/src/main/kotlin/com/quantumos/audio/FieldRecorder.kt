package com.quantumos.audio

import android.content.Context
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.time.ZoneId
import java.util.concurrent.Executors

/*
 * The one recorder of the unit.
 *
 * It belongs to the process and not to the AUDIO screen, because leaving that screen used to throw
 * the recorder away mid-file. RecorderService keeps the process alive and holds the right to the
 * microphone while the screen is off; this object holds the recorder and says what is true about it.
 *
 * Everything that touches MediaRecorder runs on one thread, so a STOP, a full disk and a hardware
 * fault that arrive together can't stop it twice.
 */
object FieldRecorder {

    enum class Phase { IDLE, PREPARING, RECORDING }

    /** What the Operator has to know. [warn] marks something that went wrong. */
    data class Notice(val text: String, val warn: Boolean)

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "field-recorder") }
    private val scope = CoroutineScope(SupervisorJob() + worker.asCoroutineDispatcher())

    private val _phase = MutableStateFlow(Phase.IDLE)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _tenths = MutableStateFlow(0)
    val tenths: StateFlow<Int> = _tenths.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    /** Android is giving the microphone to something else, such as a call, and us silence. */
    private val _silenced = MutableStateFlow(false)
    val silenced: StateFlow<Boolean> = _silenced.asStateFlow()

    /** Stays until the next recording, so it's still there if the screen was closed meanwhile. */
    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    private val _log = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val log: SharedFlow<String> = _log.asSharedFlow()

    enum class Outcome { SAVED, SAVED_IN_PART, LOST }

    private val _finished = MutableSharedFlow<Outcome>(extraBufferCapacity = 4)
    val finished: SharedFlow<Outcome> = _finished.asSharedFlow()

    /** The file being written. It isn't listed until it's done. */
    @Volatile
    var currentFile: File? = null
        private set

    private var recorder: MediaRecorder? = null
    private var poll: Job? = null
    private var wasSilenced = false

    fun recordingsDir(context: Context) = File(context.filesDir, "recordings")

    /** Claims the recorder. False when it's already busy. */
    fun claim(): Boolean {
        if (!_phase.compareAndSet(Phase.IDLE, Phase.PREPARING)) return false
        _notice.value = null
        _tenths.value = 0
        return true
    }

    /** Gives up a claim that never became a recording. */
    fun abandon(reason: String) {
        if (_phase.compareAndSet(Phase.PREPARING, Phase.IDLE)) fail(reason)
    }

    fun say(text: String, warn: Boolean) {
        _notice.value = Notice(text, warn)
        _log.tryEmit(text)
    }

    private fun fail(reason: String) {
        say("NOT RECORDING // $reason", warn = true)
        _finished.tryEmit(Outcome.LOST)
    }

    /** Called by RecorderService once it holds the microphone. */
    fun begin(context: Context) {
        val app = context.applicationContext
        scope.launch {
            if (_phase.value != Phase.PREPARING) return@launch
            val dir = recordingsDir(app).apply { mkdirs() }
            if (dir.usableSpace < RecordingFiles.MIN_FREE_TO_START) return@launch abandon("STORAGE IS FULL")
            val name = RecordingFiles.newName(
                System.currentTimeMillis(), ZoneId.systemDefault(), dir.list().orEmpty().toSet()
            )
            val target = File(dir, name)
            val made = MediaRecorder(app)
            val started = runCatching {
                made.setAudioSource(MediaRecorder.AudioSource.MIC)
                made.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
                made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                // Left unset, these fall back to 8 kHz telephone sound.
                made.setAudioChannels(1)
                made.setAudioSamplingRate(48_000)
                made.setAudioEncodingBitRate(128_000)
                made.setOutputFile(target)
                made.setOnErrorListener { _, what, extra -> stop("RECORDER FAULT $what/$extra") }
                made.prepare()
                // Before start(), or the first "you get silence" can be missed.
                made.registerAudioRecordingCallback(worker, watcher)
                made.start()
            }
            if (started.isFailure) {
                made.release()
                if (target.length() == 0L) target.delete()
                return@launch abandon("MICROPHONE UNAVAILABLE")
            }
            recorder = made
            currentFile = target
            wasSilenced = false
            _silenced.value = false
            _phase.value = Phase.RECORDING
            _log.tryEmit("RECORDER: MIC ACTIVE -> WRITING ${name.uppercase()}")
            checkSilence(made)
            watch(made, target)
        }
    }

    private val watcher = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
            // Events of a recorder that is still starting are read again by checkSilence.
            if (recorder != null) noteSilence(configs.any { it.isClientSilenced })
        }
    }

    /** Android reports changes only. A call that was already going on has to be asked about. */
    private fun checkSilence(made: MediaRecorder) {
        runCatching { made.activeRecordingConfiguration }.getOrNull()?.let { noteSilence(it.isClientSilenced) }
    }

    private fun noteSilence(silent: Boolean) {
        if (silent == _silenced.value) return
        _silenced.value = silent
        wasSilenced = wasSilenced || silent
        _log.tryEmit(if (silent) "RECORDER: MICROPHONE TAKEN, WRITING SILENCE" else "RECORDER: MICROPHONE BACK")
    }

    private fun watch(made: MediaRecorder, file: File) {
        val startedAt = SystemClock.elapsedRealtime()
        poll?.cancel()
        poll = scope.launch {
            var round = 0
            var written = 0L
            while (isActive && recorder === made) {
                delay(100)
                // From the clock, not from counting rounds, which run late while the screen is off.
                _tenths.value = ((SystemClock.elapsedRealtime() - startedAt) / 100).toInt()
                _amplitude.value = runCatching { made.maxAmplitude / 32767f }.getOrDefault(0f).coerceIn(0f, 1f)
                if (++round % 50 != 0) continue
                checkSilence(made)
                // The recorder doesn't report a failed write, so the file itself is asked.
                val size = file.length()
                when {
                    file.usableSpace < RecordingFiles.MIN_FREE_TO_CONTINUE -> stop("STORAGE IS FULL")
                    size <= written -> stop("NOTHING IS BEING WRITTEN")
                }
                written = size
            }
        }
    }

    /** Ends the recording and says how it went. [because] is null when the Operator pressed STOP. */
    fun stop(because: String? = null) {
        scope.launch {
            val ending = recorder ?: return@launch
            recorder = null
            poll?.cancel()
            runCatching { ending.unregisterAudioRecordingCallback(watcher) }
            val clean = runCatching { ending.stop() }.isSuccess
            ending.release()
            val file = currentFile
            currentFile = null
            _amplitude.value = 0f
            _silenced.value = false
            _phase.value = Phase.IDLE

            val name = file?.name?.uppercase().orEmpty()
            val kept = file != null && file.length() > 0
            if (file != null && !kept) file.delete()
            when {
                !kept -> say("NOT SAVED // ${because ?: "NO SOUND WAS WRITTEN"}", warn = true)
                because != null -> say("STOPPED // $because // KEPT SO FAR: $name", warn = true)
                !clean -> say("SAVED WITH A FAULT, CHECK IT // $name", warn = true)
                wasSilenced -> say("SAVED, PARTLY SILENT: MICROPHONE WAS TAKEN // $name", warn = true)
                else -> say("SAVED // $name", warn = false)
            }
            _finished.tryEmit(
                when {
                    !kept -> Outcome.LOST
                    because != null || !clean || wasSilenced -> Outcome.SAVED_IN_PART
                    else -> Outcome.SAVED
                }
            )
        }
    }
}
