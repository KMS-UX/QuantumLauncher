package com.quantumos.optics

import android.app.Application
import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.quantumos.optics.capture.CamFaults
import com.quantumos.optics.capture.CamMath
import com.quantumos.optics.capture.CamNotice
import com.quantumos.optics.capture.CamSettings
import com.quantumos.optics.capture.Darkroom
import com.quantumos.optics.capture.Fix
import com.quantumos.optics.capture.Pointing
import com.quantumos.optics.capture.PositionSource
import com.quantumos.optics.capture.Shot
import com.quantumos.optics.capture.Take
import com.quantumos.optics.capture.playMechanicalShutterSound
import com.quantumos.optics.ui.camera.DialMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** The real camera's condition. [Fault] says why there is no picture. */
sealed interface CameraStatus {
    data object Off : CameraStatus
    data object Starting : CameraStatus
    data object Ready : CameraStatus
    data class Fault(val reason: String) : CameraStatus
}

data class CamScreen(
    val camera: CameraStatus = CameraStatus.Off,
    /** From the press until there is a photo, or a fault. */
    val exposing: Boolean = false,
    val sweep: Boolean = false,
    val settingsOpen: Boolean = false,
    val developing: SpoolLog? = null,
    val fixing: Boolean = false,
    val positionAccess: Boolean = false,
)

/*
 * CAM's state. It outlives the screen, so turning or folding the unit changes nothing the Operator
 * chose, and [CamSettings] are saved on every change, so leaving CAM doesn't either. What happens to
 * a photo after the shutter is the Darkroom's work.
 */
class OpticsViewModel(app: Application) : AndroidViewModel(app) {

    private val darkroom = Darkroom.get(app)

    private val _settings = MutableStateFlow(darkroom.store.load())
    val settings: StateFlow<CamSettings> = _settings.asStateFlow()

    private val _screen = MutableStateFlow(CamScreen())
    val screen: StateFlow<CamScreen> = _screen.asStateFlow()

    private val _fix = MutableStateFlow<Fix?>(null)
    /** The last measured position. Look at its age before calling it "here". */
    val fix: StateFlow<Fix?> = _fix.asStateFlow()

    val notice = darkroom.notice
    val latest = darkroom.latest
    val nextFrame = darkroom.nextFrame
    val firstExposure = darkroom.firstExposure

    private val position = PositionSource(app) { new ->
        _fix.update { old -> if (old == null || new.measuredAtMs >= old.measuredAtMs) new else old }
    }
    private var inFront = false
    private var listening = false

    private var imageCapture: ImageCapture? = null

    init {
        darkroom.recover()
    }

    // ---------- Settings ----------

    fun edit(change: (CamSettings) -> CamSettings) {
        val before = _settings.value
        _settings.update(change)
        val after = _settings.value
        darkroom.store.save(after)
        if (before.doubleExposure && !after.doubleExposure && firstExposure.value != null) {
            darkroom.releaseFirst()
            darkroom.say("FIRST EXPOSURE KEPT AS A SINGLE PHOTO")
        }
        refreshPosition()
    }

    fun openSettings(open: Boolean) = _screen.update { it.copy(settingsOpen = open) }

    // ---------- Position ----------

    fun setInFront(front: Boolean) {
        inFront = front
        _screen.update { it.copy(positionAccess = position.hasAccess()) }
        // Access may have been given or taken away while CAM was behind something else.
        listening = false
        position.stop()
        refreshPosition()
    }

    /** Listens only while something in CAM uses a position. */
    private fun refreshPosition() {
        val choices = _settings.value
        val wanted = inFront &&
            (choices.stampPosition || choices.dial == DialMode.NAV || choices.dial == DialMode.AST)
        if (wanted == listening) return
        listening = wanted
        if (wanted) position.start() else position.stop()
    }

    // ---------- Camera ----------

    fun onCameraBound(capture: ImageCapture) { imageCapture = capture }

    fun onCameraReleased(capture: ImageCapture?) {
        if (capture == null || imageCapture === capture) imageCapture = null
        _screen.update { it.copy(camera = CameraStatus.Off) }
    }

    fun onCameraStatus(status: CameraStatus) = _screen.update { it.copy(camera = status) }

    fun onShutter(pointing: Pointing?) {
        val now = _screen.value
        val capture = imageCapture
        val fault = now.camera as? CameraStatus.Fault
        if (fault != null) {
            darkroom.say(fault.reason, warn = true)
            return
        }
        if (capture == null || now.exposing) {
            darkroom.say("PLEASE STANDBY")
            return
        }
        val choices = _settings.value
        val first = firstExposure.value
        val take = when {
            !choices.doubleExposure -> Take.Single
            first == null -> Take.First
            else -> Take.Second(first)
        }
        val takenAt = System.currentTimeMillis()
        val file = darkroom.newFrame(takenAt, take)
        if (file == null) {
            darkroom.say(CamFaults.capture(ImageCapture.ERROR_FILE_IO), warn = true)
            return
        }
        val shot = Shot(
            file = file,
            takenAt = takenAt,
            settings = choices,
            defocusError = CamMath.defocusError(choices, pointing?.pitch),
            pointing = pointing,
            fix = _fix.value?.takeIf { it.isForStamp(PositionSource.nowMs()) },
        )
        _screen.update { it.copy(exposing = true) }
        try {
            capture.takePicture(
                ImageCapture.OutputFileOptions.Builder(file).build(),
                ContextCompat.getMainExecutor(getApplication<Application>()),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        darkroom.expose(shot, take) { secured ->
                            _screen.update { it.copy(exposing = false, sweep = it.sweep || secured) }
                            if (secured) {
                                playMechanicalShutterSound()
                                vibrate()
                            }
                        }
                    }

                    override fun onError(exception: ImageCaptureException) = failed(shot, exception.imageCaptureError, exception)
                }
            )
        } catch (e: Exception) {
            failed(shot, ImageCapture.ERROR_UNKNOWN, e)
        }
    }

    /** No sound, no sweep, no frame number: only the reason. */
    private fun failed(shot: Shot, code: Int, cause: Exception) {
        cause.printStackTrace()
        darkroom.discard(shot.file)
        darkroom.say(CamFaults.capture(code), warn = true)
        _screen.update { it.copy(exposing = false) }
    }

    fun onSweepComplete() = _screen.update { it.copy(sweep = false) }

    private fun vibrate() {
        runCatching {
            val manager = getApplication<Application>().getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    // ---------- Notices and spool ----------

    fun dismissNotice(shown: CamNotice) = darkroom.unsay(shown)

    fun openFrame(log: SpoolLog?) {
        if (!_screen.value.fixing) _screen.update { it.copy(developing = log) }
    }

    fun fixEmulsion(log: SpoolLog, contrast: Float, exposureOffset: Float, grain: Float) {
        if (_screen.value.fixing) return
        _screen.update { it.copy(fixing = true) }
        darkroom.fixEmulsion(log, contrast, exposureOffset, grain) { fixed ->
            // A failure keeps the console open, with the settings as they were.
            _screen.update { it.copy(fixing = false, developing = if (fixed) null else it.developing) }
            if (fixed) vibrate()
        }
    }

    fun clearSpool() = darkroom.clearSpool()

    override fun onCleared() {
        position.stop()
    }
}
