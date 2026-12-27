package com.quantumos.optics

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.PhosphorHueRuntime
import com.quantumos.appshell.QuantumNotice
import com.quantumos.appshell.engageFieldUnitDisplay
import com.quantumos.appshell.hideSystemBars
import com.quantumos.optics.capture.Pointing
import com.quantumos.optics.ui.camera.ChemicalDevelopingConsole
import com.quantumos.optics.ui.camera.ViewfinderFoundation
import com.quantumos.optics.ui.components.AppShell
import com.quantumos.optics.ui.theme.OpticsTheme
import kotlinx.coroutines.delay

/*
 * OpticsActivity -- docked into the launcher's shared App Shell (App Shell Integration, Phase 3).
 * Launched internally by the launcher's CAM instrument tile via a plain Intent (same task, no
 * NEW_TASK/CLEAR_TOP) after a stepped PLEASE STANDBY hand-off beat. No BackHandler is added here --
 * the Shell owns back once docked, so the system/predictive back gesture simply finishes this
 * Activity and returns to the still-live LauncherActivity on HOME. The "◄ HOME" line in AppShell's
 * header is the same return path, made explicit and tappable.
 *
 * Android rebuilds this screen every time the unit is turned or folded, so nothing the Operator
 * chose lives here. That is all in OpticsViewModel.
 */
class OpticsActivity : ComponentActivity(), SensorEventListener {
    private val viewModel: OpticsViewModel by viewModels()

    private var sensorManager: SensorManager? = null
    private var rotationSensor: Sensor? = null

    /** Null until the sensor has spoken, and for good on a unit without one. */
    private val pointing = mutableStateOf<Pointing?>(null)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // A transient reveal, a fold/unfold or coming back from another app all leave
        // the system bars showing. Re-hide whenever this window is the one in front.
        if (hasFocus) hideSystemBars()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

        engageFieldUnitDisplay()
        setContent {
            OpticsTheme {
                val context = LocalContext.current
                PhosphorHueRuntime.init(context)
                // Reads PhosphorHueRuntime (Core Apps Polish Pass, Item 2) -- the one process-wide
                // live source of truth every docked module + CONFIG + the launcher shares, replacing
                // the old local remember-only hue state.
                val activeHue by PhosphorHueRuntime.activeHue.collectAsState()
                val currentThemeColor = Phosphor.bright(activeHue)

                val settings by viewModel.settings.collectAsState()
                val screen by viewModel.screen.collectAsState()
                val fix by viewModel.fix.collectAsState()
                val notice by viewModel.notice.collectAsState()
                val latest by viewModel.latest.collectAsState()
                val nextFrame by viewModel.nextFrame.collectAsState()
                val firstExposure by viewModel.firstExposure.collectAsState()

                AppShell(
                    title = "Optics",
                    themeColor = currentThemeColor,
                    onReturnHome = { finish() },
                    /*
                     * The Shell draws the shutter ABOVE its content, so it floats over anything the
                     * module opens full-screen rather than being covered by it. Two such surfaces:
                     *
                     *  - the calibration panel, which is what the Director reported;
                     *  - the chemical develop console, which is the same defect and is worse. A
                     *    release collar sitting over a develop sequence does not merely obstruct it,
                     *    it invites a capture in the middle of one.
                     *
                     * It's also stowed while there is no working camera: a shutter that can't take a
                     * photo must not look as if it could.
                     */
                    showShutter = !screen.settingsOpen && screen.developing == null &&
                        (screen.camera == CameraStatus.Ready || screen.camera == CameraStatus.Starting),
                    onShutterClick = { viewModel.onShutter(pointing.value) }
                ) {
                    ViewfinderFoundation(
                        themeColor = currentThemeColor,
                        colorName = activeHue.name,
                        settings = settings,
                        edit = viewModel::edit,
                        screen = screen,
                        nextFrame = nextFrame,
                        latestPhoto = latest,
                        firstExposureWaiting = firstExposure != null,
                        fix = fix,
                        pointing = pointing.value,
                        onSweepComplete = viewModel::onSweepComplete,
                        onCameraBound = viewModel::onCameraBound,
                        onCameraReleased = viewModel::onCameraReleased,
                        onCameraStatus = viewModel::onCameraStatus,
                        onCycleColor = { PhosphorHueRuntime.cycleHue(context) },
                        onOpenSettings = viewModel::openSettings,
                        onDevelopLog = { log -> viewModel.openFrame(log) },
                        onClearSpool = viewModel::clearSpool
                    )

                    screen.developing?.let { log ->
                        ChemicalDevelopingConsole(
                            log = log,
                            themeColor = currentThemeColor,
                            isSaving = screen.fixing,
                            onDismiss = { viewModel.openFrame(null) },
                            onFix = { contrast, exposure, grain ->
                                viewModel.fixEmulsion(log, contrast, exposure, grain)
                            }
                        )
                    }

                    /*
                     * Transient shutter feedback (Fold 6 round 4). These were six `Toast.makeText`
                     * calls. An Android Toast is drawn by the SYSTEM, in its own window: a grey
                     * Material capsule floating outside the CRT treatment, at exactly the moment the
                     * Operator is looking at the viewfinder.
                     *
                     * The house notice is in-tree. It sits above the shutter rather than
                     * centre-screen: a capture confirmation must not cover what was just framed. The
                     * caller owns the dwell because this is a composable, not a system service.
                     */
                    notice?.let { shown ->
                        LaunchedEffect(shown) {
                            // A fault has more to say, and more hangs on it being read.
                            delay(if (shown.warn) 4500L else 2200L)
                            viewModel.dismissNotice(shown)
                        }
                        Box(
                            Modifier.fillMaxSize().padding(bottom = 132.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            QuantumNotice(
                                text = shown.text,
                                color = currentThemeColor,
                                font = Fonts.ChakraPetch,
                                warn = shown.warn,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        rotationSensor?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        viewModel.setInFront(true)
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
        viewModel.setInFront(false)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            val matrix = FloatArray(9)
            SensorManager.getRotationMatrixFromVector(matrix, event.values)
            val turned = runCatching { display?.rotation }.getOrNull() ?: 0
            pointing.value = Pointing.fromMatrix(matrix, turned)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
