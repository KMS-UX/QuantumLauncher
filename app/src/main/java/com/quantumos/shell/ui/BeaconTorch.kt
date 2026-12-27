package com.quantumos.shell.ui

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import com.quantumos.core.BeaconControl
import com.quantumos.core.TorchDriver
import com.quantumos.core.TorchReading
import java.util.concurrent.Executors

/**
 * The phone's flash unit, for BEACON. One for the whole process, started by [QuantumRuntime.boot],
 * so no screen that opens or closes can put the lamp out.
 *
 * It carries out orders and passes on what Android reports; what that means is [BeaconControl]'s
 * business. Orders run on their own thread, in turn, because the camera service can be slow to answer.
 * Android puts the torch out itself when this process ends. Lighting it needs no camera permission.
 */
class BeaconTorch(context: Context, private val beacon: BeaconControl) : TorchDriver {

    private val app = context.applicationContext
    private val cameras: CameraManager? = app.getSystemService(CameraManager::class.java)
    private val main = app.mainExecutor
    private val worker = Executors.newSingleThreadExecutor()

    // Written on the worker, before the callback that reads it on the main thread is registered.
    @Volatile private var flash: String? = null

    private val camerasInUse = HashSet<String>()   // main thread only

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == flash) beacon.torchReported(if (enabled) TorchReading.ON else TorchReading.OFF)
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            if (cameraId == flash) beacon.torchReported(TorchReading.TAKEN)
        }
    }

    private val cameraCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(cameraId: String) {
            camerasInUse.remove(cameraId)
            beacon.cameraReported(camerasInUse.isNotEmpty())
        }

        override fun onCameraUnavailable(cameraId: String) {
            camerasInUse.add(cameraId)
            beacon.cameraReported(camerasInUse.isNotEmpty())
        }
    }

    fun start() {
        beacon.attach(this)
        // A failure here says nothing yet: the first order looks for the lamp again and reports it.
        worker.execute { runCatching { findFlash() } }
        runCatching { cameras?.registerAvailabilityCallback(main, cameraCallback) }
    }

    override fun light() = worker.execute {
        try {
            val id = findFlash()
            if (id == null) main.execute { beacon.noFlashFound() } else cameras?.setTorchMode(id, true)
        } catch (e: Exception) {
            refuse(e)
        }
    }

    override fun douse() = worker.execute {
        try {
            flash?.let { cameras?.setTorchMode(it, false) }
        } catch (e: Exception) {
            refuse(e)
        }
    }

    private fun refuse(e: Exception) {
        val reason = (e as? CameraAccessException)?.reason
        val inUse = reason == CameraAccessException.CAMERA_IN_USE ||
            reason == CameraAccessException.MAX_CAMERAS_IN_USE
        val detail = when (reason) {
            CameraAccessException.CAMERA_IN_USE, CameraAccessException.MAX_CAMERAS_IN_USE -> "CAMERA IN USE"
            CameraAccessException.CAMERA_DISABLED -> "CAMERA DISABLED ON THIS PHONE"
            CameraAccessException.CAMERA_DISCONNECTED -> "CAMERA NOT CONNECTED"
            else -> "ANDROID REFUSED THE TORCH"
        }
        main.execute { beacon.refused(inUse, detail) }
    }

    /**
     * The rear lamp if there's one, else any; null when this phone has none. Runs on the worker, and
     * starts listening once the lamp is known. A foldable can lose its cameras for a moment, so a
     * phone that has a flash but shows none is an error, not "no flash".
     */
    private fun findFlash(): String? {
        flash?.let { return it }
        if (!app.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) return null
        val manager = cameras ?: throw IllegalStateException("no camera service")
        val lamps = manager.cameraIdList.map { it to manager.getCameraCharacteristics(it) }
            .filter { (_, about) -> about.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        val lamp = lamps.firstOrNull { (_, about) ->
            about.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: lamps.firstOrNull() ?: throw IllegalStateException("no lamp answers")
        flash = lamp.first
        try {
            // Android reports the lamp's present state straight after this.
            manager.registerTorchCallback(main, torchCallback)
        } catch (e: Exception) {
            flash = null   // without its reports the lamp is no use, so look again next time
            throw e
        }
        return lamp.first
    }
}
