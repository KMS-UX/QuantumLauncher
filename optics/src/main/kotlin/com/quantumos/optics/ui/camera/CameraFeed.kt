package com.quantumos.optics.ui.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.view.OrientationEventListener
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.quantumos.optics.CameraStatus
import com.quantumos.optics.capture.CamFaults
import com.quantumos.optics.capture.CamMath
import com.quantumos.optics.capture.CamSettings
import java.util.concurrent.TimeUnit

/*
 * The real camera: starting it, saying when it can't be started, and the settings that reach the lens
 * and the sensor. Drawing is the viewfinder's business.
 */

/** Starts the camera, and starts it again whenever [attempt] changes. */
@Composable
internal fun CameraBinding(
    previewView: PreviewView,
    attempt: Int,
    onCamera: (Camera?) -> Unit,
    onCaptureReady: (ImageCapture) -> Unit,
    onReleased: (ImageCapture?) -> Unit,
    onStatus: (CameraStatus) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnCamera by rememberUpdatedState(onCamera)
    val currentOnCaptureReady by rememberUpdatedState(onCaptureReady)
    val currentOnReleased by rememberUpdatedState(onReleased)
    val currentOnStatus by rememberUpdatedState(onStatus)

    DisposableEffect(lifecycleOwner, previewView, attempt) {
        var live = true
        var bound: ImageCapture? = null
        var turning: OrientationEventListener? = null
        currentOnStatus(CameraStatus.Starting)

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            if (live) {
                try {
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val imageCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    provider.unbindAll()
                    val camera = provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        imageCapture
                    )
                    // Only a camera that really was bound may take the shutter's presses.
                    bound = imageCapture
                    turning = followOrientation(context, imageCapture).also { it.enable() }
                    camera.cameraInfo.cameraState.observe(lifecycleOwner) { state ->
                        if (live) currentOnStatus(statusOf(state))
                    }
                    currentOnCamera(camera)
                    currentOnCaptureReady(imageCapture)
                } catch (e: Exception) {
                    e.printStackTrace()
                    currentOnCamera(null)
                    currentOnReleased(null)
                    currentOnStatus(CameraStatus.Fault(CamFaults.camera(0)))
                }
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            live = false
            turning?.disable()
            currentOnCamera(null)
            currentOnReleased(bound)
        }
    }
}

/** CameraX goes on trying after most errors, and an error disappears from here once it succeeds. */
private fun statusOf(state: CameraState): CameraStatus {
    val error = state.error
    return when {
        error != null -> CameraStatus.Fault(CamFaults.camera(error.code))
        state.type == CameraState.Type.OPEN -> CameraStatus.Ready
        else -> CameraStatus.Starting
    }
}

/** Keeps photos upright when the screen itself doesn't turn, because auto-rotate is off. */
private fun followOrientation(context: Context, capture: ImageCapture) =
    object : OrientationEventListener(context) {
        override fun onOrientationChanged(orientation: Int) {
            if (orientation == ORIENTATION_UNKNOWN) return
            val rotation = CamMath.photoRotation(orientation)
            if (capture.targetRotation != rotation) capture.targetRotation = rotation
        }
    }

/** Sends the Operator's choices to the lens and the sensor. */
@Composable
internal fun CameraControls(camera: Camera?, settings: CamSettings) {
    LaunchedEffect(settings.focalLength, camera) {
        val zoomRatio = when (settings.focalLength) {
            35 -> 1.0f
            90 -> 2.6f
            else -> 1.4f
        }
        runCatching { camera?.cameraControl?.setZoomRatio(zoomRatio) }
    }

    LaunchedEffect(settings.exposureStops, camera) {
        if (camera != null) runCatching {
            val exposure = camera.cameraInfo.exposureState
            if (exposure.isExposureCompensationSupported) {
                val range = exposure.exposureCompensationRange
                camera.cameraControl.setExposureCompensationIndex(
                    CamMath.exposureIndex(
                        settings.exposureStops,
                        exposure.exposureCompensationStep.toFloat(),
                        range.lower,
                        range.upper
                    )
                )
            }
        }
    }

    LaunchedEffect(settings.manualFocus, settings.focusDistance, camera) {
        if (camera != null) runCatching {
            if (settings.manualFocus) holdFocus(camera, settings.focusDistance) else releaseFocus(camera)
        }
    }
}

/** The focus ring: autofocus off, and the lens at a set distance. */
@OptIn(ExperimentalCamera2Interop::class)
private fun holdFocus(camera: Camera, distanceM: Float) {
    val nearest = Camera2CameraInfo.from(camera.cameraInfo)
        .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0.0f
    if (nearest <= 0.0f) return   // a lens that can't move

    // Dioptres are one over the distance in metres, and 0 is infinity.
    val dioptres = if (distanceM >= 9.9f) 0.0f else (1.0f / distanceM).coerceIn(0.0f, nearest)
    Camera2CameraControl.from(camera.cameraControl).captureRequestOptions = CaptureRequestOptions.Builder()
        .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
        .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, dioptres)
        .build()
}

@OptIn(ExperimentalCamera2Interop::class)
private fun releaseFocus(camera: Camera) = Camera2CameraControl.from(camera.cameraControl).clearCaptureRequestOptions()

/**
 * Points the real autofocus, and the light meter, at a place in the viewfinder. [onResult] says whether
 * the lens found focus there. After five seconds the camera goes back to focusing by itself.
 */
internal fun focusAt(context: Context, camera: Camera, previewView: PreviewView, x: Float, y: Float, onResult: (Boolean) -> Unit) {
    val executor = ContextCompat.getMainExecutor(context)
    try {
        val action = FocusMeteringAction.Builder(
            previewView.meteringPointFactory.createPoint(x, y),
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        ).setAutoCancelDuration(5, TimeUnit.SECONDS).build()
        // The focus ring's hold comes off first, or the lens would stay where the ring put it.
        releaseFocus(camera).addListener({
            try {
                val result = camera.cameraControl.startFocusAndMetering(action)
                result.addListener({
                    onResult(runCatching { result.get().isFocusSuccessful }.getOrDefault(false))
                }, executor)
            } catch (e: Exception) {
                onResult(false)
            }
        }, executor)
    } catch (e: Exception) {
        onResult(false)
    }
}
