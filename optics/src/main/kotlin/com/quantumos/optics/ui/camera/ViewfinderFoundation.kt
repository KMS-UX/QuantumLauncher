package com.quantumos.optics.ui.camera

import com.quantumos.appshell.Phosphor

import android.content.res.Configuration
import android.net.Uri
import android.os.StatFs
import androidx.camera.core.Camera
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.quantumos.optics.SpoolDatabase
import com.quantumos.optics.SpoolLog
import com.quantumos.optics.CamScreen
import com.quantumos.optics.CameraStatus
import com.quantumos.optics.capture.CamMath
import com.quantumos.optics.capture.CamSettings
import com.quantumos.optics.capture.FilmProfile
import com.quantumos.optics.capture.Fix
import com.quantumos.optics.capture.Imprint
import com.quantumos.optics.capture.PhotoNames
import com.quantumos.optics.capture.Pointing
import com.quantumos.optics.capture.PositionSource
import com.quantumos.optics.capture.PositionText
import com.quantumos.optics.ui.effects.crtPhosphorEffect
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import com.quantumos.appshell.Glyph
import com.quantumos.appshell.GlyphLabel
import com.quantumos.appshell.QuantumIcon
import com.quantumos.appshell.Fonts
import androidx.compose.foundation.layout.offset
import com.quantumos.appshell.SteppedSlider
import com.quantumos.appshell.QuantumButton

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun ViewfinderFoundation(
    themeColor: Color,
    colorName: String,
    settings: CamSettings,
    edit: ((CamSettings) -> CamSettings) -> Unit,
    screen: CamScreen,
    nextFrame: Int,
    latestPhoto: Uri?,
    firstExposureWaiting: Boolean,
    fix: Fix?,
    pointing: Pointing?,
    onSweepComplete: () -> Unit,
    onCameraBound: (ImageCapture) -> Unit,
    onCameraReleased: (ImageCapture?) -> Unit,
    onCameraStatus: (CameraStatus) -> Unit,
    onCycleColor: () -> Unit,
    onOpenSettings: (Boolean) -> Unit,
    onDevelopLog: (SpoolLog) -> Unit,
    onClearSpool: () -> Unit
) {
    val cameraPermissionState = rememberPermissionState(android.Manifest.permission.CAMERA)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Phosphor.Crt),
        contentAlignment = Alignment.Center
    ) {
        if (cameraPermissionState.status.isGranted) {
            CameraFeedAndDashboard(
                themeColor = themeColor,
                colorName = colorName,
                settings = settings,
                edit = edit,
                screen = screen,
                nextFrame = nextFrame,
                latestPhoto = latestPhoto,
                firstExposureWaiting = firstExposureWaiting,
                fix = fix,
                pointing = pointing,
                onSweepComplete = onSweepComplete,
                onCameraBound = onCameraBound,
                onCameraReleased = onCameraReleased,
                onCameraStatus = onCameraStatus,
                onCycleColor = onCycleColor,
                onOpenSettings = onOpenSettings,
                onDevelopLog = onDevelopLog,
                onClearSpool = onClearSpool
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    "SYSTEM WARNING",
                    color = Phosphor.Warn,
                    fontSize = 24.sp,
                    style = MaterialTheme.typography.headlineMedium
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    "OPTICAL VIEWPORT ACCESS EXPIRED OR UNSET.",
                    color = themeColor,
                    fontSize = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Text(
                    "CAMERA HARDWARE INTENT REQUIRED.",
                    color = themeColor,
                    fontSize = 14.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                Spacer(modifier = Modifier.height(32.dp))
                QuantumButton(
                    "GRANT ACCESS INTENT", themeColor, themeColor.copy(alpha = 0.6f),
                    Fonts.ChakraPetch,
                    bracketed = true,
                    fontSize = 12.sp,
                ) { cameraPermissionState.launchPermissionRequest() }
            }
        }
    }
}

/** The Operator's settings change through [edit], which works on the newest ones, never on a stale copy. */
@Composable
fun CameraFeedAndDashboard(
    themeColor: Color,
    colorName: String,
    settings: CamSettings,
    edit: ((CamSettings) -> CamSettings) -> Unit,
    screen: CamScreen,
    nextFrame: Int,
    latestPhoto: Uri?,
    firstExposureWaiting: Boolean,
    fix: Fix?,
    pointing: Pointing?,
    onSweepComplete: () -> Unit,
    onCameraBound: (ImageCapture) -> Unit,
    onCameraReleased: (ImageCapture?) -> Unit,
    onCameraStatus: (CameraStatus) -> Unit,
    onCycleColor: () -> Unit,
    onOpenSettings: (Boolean) -> Unit,
    onDevelopLog: (SpoolLog) -> Unit,
    onClearSpool: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var focusMark by remember { mutableStateOf<FocusMark?>(null) }
    LaunchedEffect(focusMark) {
        if (focusMark != null) {
            delay(2500)
            focusMark = null
        }
    }

    val monoValues = remember {
        floatArrayOf(
            0.299f * 1.35f, 0.587f * 1.35f, 0.114f * 1.35f, 0f, -0.05f,
            0.299f * 1.35f, 0.587f * 1.35f, 0.114f * 1.35f, 0f, -0.05f,
            0.299f * 1.35f, 0.587f * 1.35f, 0.114f * 1.35f, 0f, -0.05f,
            0f, 0f, 0f, 1f, 0f
        )
    }
    val colorValues = remember {
        floatArrayOf(
            1.15f, 0.05f, 0.0f,  0f, 0.03f,
            0.05f, 1.10f, 0.0f,  0f, 0.02f,
            0.0f,  0.05f, 0.90f, 0f, -0.01f,
            0f,    0f,    0f,    1f, 0f
        )
    }

    // Retrieve Spool Memory logs reactively from database
    val spoolLogs by remember {
        SpoolDatabase.getDatabase(context).spoolLogDao().getAllLogs()
    }.collectAsState(initial = emptyList())

    // Shutter curtain sweep animation state
    val shutterProgress = remember { androidx.compose.animation.core.Animatable(0f) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var cameraAttempt by remember { mutableStateOf(0) }
    CameraBinding(
        previewView = previewView,
        attempt = cameraAttempt,
        onCamera = { camera = it },
        onCaptureReady = onCameraBound,
        onReleased = onCameraReleased,
        onStatus = onCameraStatus
    )
    CameraControls(camera, settings)

    // The timers below run only while CAM is in front. Compose stops drawing behind another app,
    // but not these.

    // Astro continuous rotation drive
    var astroRotation by remember { mutableStateOf(0f) }
    LaunchedEffect(settings.dial, lifecycleOwner) {
        if (settings.dial == DialMode.AST) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(16) // ~60fps smooth sweep
                    astroRotation = (astroRotation + 0.15f) % 360f
                }
            }
        }
    }

    // High ISO film grain noise seeds
    var grainSeed by remember { mutableStateOf(0f) }
    LaunchedEffect(settings.filmIso, lifecycleOwner) {
        if (settings.filmIso > 100) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(80) // 12.5 fps vintage grain flutter
                    grainSeed = Random.nextFloat()
                }
            }
        }
    }

    // CRT phosphor GPU shader (scanlines + vignette + flicker) time uniform.
    // Stepped/discrete counter -- not a smooth per-frame animation -- so the
    // "motion" feeding the shader stays in the spirit of "static at rest".
    var crtShaderTime by remember { mutableStateOf(0f) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(120)
                crtShaderTime += 0.15f
            }
        }
    }

    // One tick a second for the sidereal clock and the age of the position fix.
    var nowEpochMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var nowBootMs by remember { mutableStateOf(PositionSource.nowMs()) }
    LaunchedEffect(settings.dial, lifecycleOwner) {
        if (settings.dial == DialMode.AST || settings.dial == DialMode.NAV) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    nowEpochMs = System.currentTimeMillis()
                    nowBootMs = PositionSource.nowMs()
                    delay(1000)
                }
            }
        }
    }
    val currentFix = fix?.takeIf { it.isCurrent(nowBootMs) }

    LaunchedEffect(screen.sweep) {
        if (screen.sweep) {
            shutterProgress.snapTo(0f)
            shutterProgress.animateTo(
                targetValue = 2f,
                animationSpec = androidx.compose.animation.core.tween(
                    durationMillis = 320,
                    easing = androidx.compose.animation.core.LinearEasing
                )
            )
            shutterProgress.snapTo(0f)
            onSweepComplete()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // A tap focuses the real lens. It has nothing to do with the defocus effect.
                detectTapGestures { offset ->
                    val target = camera
                    if (target != null) {
                        edit { it.copy(manualFocus = false) }
                        focusMark = FocusMark(offset, LensState.SEEKING)
                        focusAt(context, target, previewView, offset.x, offset.y) { found ->
                            // Only if the ring is still for this tap.
                            if (focusMark?.at == offset) {
                                focusMark = FocusMark(offset, if (found) LensState.LOCKED else LensState.MISSED)
                            }
                        }
                    }
                }
            }
    ) {
        // 0, and so perfectly sharp, unless the Operator has the defocus effect on.
        val defocusError = CamMath.defocusError(settings, pointing?.pitch)
        val liveBlurRadius = (defocusError * 6.0f).coerceIn(0f, 25f)

        // Camera Viewfinder Stream with active Film Simulation Filter
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blur(if (liveBlurRadius > 0.1f) liveBlurRadius.dp else 0.dp)
                .drawWithContent {
                    val matrix = if (settings.film == FilmProfile.BW_TRI_X) {
                        androidx.compose.ui.graphics.ColorMatrix(monoValues)
                    } else {
                        androidx.compose.ui.graphics.ColorMatrix(colorValues)
                    }
                    val paint = Paint().apply {
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.colorMatrix(matrix)
                    }
                    drawIntoCanvas { canvas ->
                        canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
                        drawContent()
                        canvas.restore()
                    }
                }
                .crtPhosphorEffect(themeColor = themeColor, time = crtShaderTime)
        ) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Custom reticle
        ReticleOverlay(
            style = settings.reticle,
            themeColor = themeColor,
            bracketAlpha = settings.bracketAlpha,
            dialMode = settings.dial,
            astroRotation = astroRotation,
            isoSensitivityValue = settings.filmIso,
            grainSeed = grainSeed,
            pointing = pointing,
            telemetryHudEnabled = settings.telemetryHud,
            activeFocalLength = settings.focalLength,
            defocusShift = if (settings.defocusFx) defocusError else null
        )

        CameraConditionCard(screen.camera, themeColor, Modifier.align(Alignment.Center)) { cameraAttempt++ }

        // The ring marks where the lens was sent, and says what came of it.
        focusMark?.let { mark ->
            val density = androidx.compose.ui.platform.LocalDensity.current.density
            Box(
                modifier = Modifier
                    .offset(x = (mark.at.x / density).dp - 28.dp, y = (mark.at.y / density).dp - 28.dp)
                    .size(56.dp)
                    .border(
                        1.dp,
                        if (mark.state == LensState.LOCKED) themeColor else themeColor.copy(alpha = 0.5f),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Inside the ring and with no fill (Fold 6, Director call): a plate here would cover
                // the very subject the Operator just tapped.
                Text(
                    text = when (mark.state) {
                        LensState.SEEKING -> "AF"
                        LensState.LOCKED -> "LOCK"
                        LensState.MISSED -> "NO LOCK"
                    },
                    color = themeColor,
                    fontSize = if (mark.state == LensState.MISSED) 9.sp else 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // ----------------- TACTILE DASHBOARD LAYOUT (Adaptive for Portrait & Landscape) -----------------
        val firstConsoleModifier = if (isLandscape) {
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 24.dp)
                .width(240.dp)
        } else {
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 96.dp)
                .width(320.dp)
        }

        val secondConsoleModifier = if (isLandscape) {
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 120.dp)
                .width(240.dp)
        } else {
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 124.dp)
                .width(320.dp)
        }

        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            // 1. TOP TELEMETRY CONSOLE (Clean, focused primary readings)
            Box(
                modifier = firstConsoleModifier
                    .background(Phosphor.Crt.copy(alpha = 0.85f))
                    .border(1.dp, themeColor.copy(alpha = 0.6f), CutCornerShape(4.dp))
                    .keepsTaps()
                    .padding(12.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "QUANTUM HUD REGISTER - MODEL 1950A",
                            color = themeColor.copy(alpha = 0.6f),
                            fontSize = 9.sp
                        )
                        Text(
                            if (settings.manualFocus) "MANUAL FOCUS" else "AUTOFOCUS",
                            color = themeColor,
                            fontSize = 9.sp
                        )
                    }
                    // Standing conditions the next photo will carry.
                    if (settings.defocusFx) Text(Imprint.DEFOCUS_LABEL, color = themeColor, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    if (settings.doubleExposure) Text(
                        if (firstExposureWaiting) "DOUBLE EXPOSURE // 1 OF 2 HELD" else "DOUBLE EXPOSURE // 0 OF 2",
                        color = themeColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))

                    when (settings.dial) {
                        // The camera sets its own shutter, ISO and aperture. These are what it wrote
                        // into the last photo, never a guess about the next one.
                        DialMode.EXP -> {
                            val last = spoolLogs.firstOrNull { it.exposureMeasured }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Readout("LAST SHUTTER", last?.shutterSpeed?.ifEmpty { null } ?: "--", themeColor, 16.sp)
                                Readout("LAST APERTURE", last?.aperture?.ifEmpty { null } ?: "--", themeColor, 16.sp)
                                Readout("LAST ISO", last?.iso?.takeIf { it > 0 }?.toString() ?: "--", themeColor, 16.sp)
                            }
                        }
                        DialMode.AST -> {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Readout("CAMERA HEADING (MAG)", pointing?.let { Pointing.headingText(it.heading) } ?: "NO SENSOR", themeColor, 13.sp)
                                Readout("ELEVATION", pointing?.let { String.format(Locale.US, "%+.0f°", it.pitch) } ?: "NO SENSOR", themeColor, 13.sp)
                            }
                        }
                        DialMode.NAV -> {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Readout(
                                    "COORDINATES",
                                    when {
                                        currentFix != null ->
                                            PositionText.latitude(currentFix.latitude, currentFix.accuracyM) + " " +
                                                PositionText.longitude(currentFix.longitude, currentFix.accuracyM)
                                        screen.positionAccess -> "NO FIX"
                                        else -> "NO ACCESS // SEE SETT"
                                    },
                                    themeColor, 14.sp
                                )
                                Readout(
                                    "ALTITUDE (MSL)",
                                    currentFix?.altitudeM?.let { String.format(Locale.US, "%.0f M", it) } ?: "--",
                                    themeColor, 14.sp
                                )
                            }
                        }
                        DialMode.SYS -> {
                            val freePercent = remember(spoolLogs.size) {
                                runCatching {
                                    val storage = StatFs(context.filesDir.path)
                                    (storage.availableBytes * 100 / storage.totalBytes).toInt()
                                }.getOrNull()
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Readout("NEXT FRAME", String.format(Locale.US, "EXP %03d", nextFrame), themeColor, 15.sp)
                                Readout("UNIT STORAGE FREE", freePercent?.let { "$it%" } ?: "--", themeColor, 15.sp)
                            }
                        }
                    }
                }
            }

            // 2. BOTTOM TELEMETRY CONSOLE (Symmetric, perfectly aligned parameter overrides in Leica style)
            //
            // Wrapper Box (Fold 6 round 4): it carries the console's ALIGNMENT/PADDING/WIDTH, and the
            // opaque panel is now a child of it rather than being the box itself. That is what lets
            // the mode dial be declared BEFORE the panel and therefore drawn UNDER it -- see the dial
            // block below. The wrapper wraps its content height, and the dial's offset is an
            // offset(), which does not affect measurement, so the wrapper's bounds stay exactly the
            // panel's bounds: `Alignment.TopEnd` inside it is still the panel's own top-right corner,
            // whatever height the active dial mode gives the panel.
            Box(modifier = secondConsoleModifier) {
            ModeDialBehindConsole(
                themeColor = themeColor,
                activeDialMode = settings.dial,
                onCycle = {
                    edit { it.copy(dial = DialMode.entries[(it.dial.ordinal + 1) % DialMode.entries.size]) }
                },
                modifier = Modifier.align(Alignment.TopEnd)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Phosphor.Crt.copy(alpha = 0.85f))
                    .border(1.dp, themeColor.copy(alpha = 0.6f), CutCornerShape(4.dp))
                    .keepsTaps()
                    .padding(12.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "ATOMIC HARDWARE BRACKETS",
                            color = themeColor.copy(alpha = 0.6f),
                            fontSize = 9.sp
                        )
                        Text("CORE SYMMETRY", color = themeColor, fontSize = 9.sp)
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    when (settings.dial) {
                        DialMode.EXP -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Row 1: FILM ISO -- grain only; the sensor picks its own ISO
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "FILM GRAIN ISO",
                                        color = themeColor.copy(alpha = 0.6f),
                                        fontSize = 8.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        modifier = Modifier.width(80.dp)
                                    )
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        CamSettings.FILM_ISO.forEach { iso ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .background(if (settings.filmIso == iso) themeColor else Color.Transparent)
                                                    .border(1.dp, themeColor.copy(alpha = 0.8f), CutCornerShape(1.dp))
                                                    .clickable { edit { it.copy(filmIso = iso) } }
                                                    .padding(vertical = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    iso.toString(),
                                                    color = if (settings.filmIso == iso) Phosphor.Crt else themeColor,
                                                    fontSize = 7.5.sp,
                                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }

                                // Row 2: EXPOSURE COMPENSATION, in real stops
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "EXPOSURE",
                                        color = themeColor.copy(alpha = 0.6f),
                                        fontSize = 8.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        modifier = Modifier.width(80.dp)
                                    )
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        CamSettings.EXPOSURE_STOPS.forEach { stops ->
                                            val display = CamMath.stopsText(stops)
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .background(if (settings.exposureStops == stops) themeColor else Color.Transparent)
                                                    .border(1.dp, themeColor.copy(alpha = 0.8f), CutCornerShape(1.dp))
                                                    .clickable { edit { it.copy(exposureStops = stops) } }
                                                    .padding(vertical = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    display,
                                                    color = if (settings.exposureStops == stops) Phosphor.Crt else themeColor,
                                                    fontSize = 7.5.sp,
                                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }

                                // Row 3: FILM PROFILE EMULATION
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "EMULATION",
                                        color = themeColor.copy(alpha = 0.6f),
                                        fontSize = 8.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        modifier = Modifier.width(80.dp)
                                    )
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        FilmProfile.values().forEach { profile ->
                                            val shortLabel = when (profile) {
                                                FilmProfile.BW_TRI_X -> "LEICA B&W (TRI-X)"
                                                FilmProfile.COL_PORTRA -> "LEICA COLOR (PORTRA)"
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .background(if (settings.film == profile) themeColor else Color.Transparent)
                                                    .border(1.dp, themeColor.copy(alpha = 0.8f), CutCornerShape(1.dp))
                                                    .clickable { edit { it.copy(film = profile) } }
                                                    .padding(vertical = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    shortLabel,
                                                    color = if (settings.film == profile) Phosphor.Crt else themeColor,
                                                    fontSize = 7.5.sp,
                                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // Row 4: VIEWFINDER FRAMELINES
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "FRAMELINES",
                                        color = themeColor.copy(alpha = 0.6f),
                                        fontSize = 8.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        modifier = Modifier.width(80.dp)
                                    )
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        CamSettings.FOCAL_LENGTHS.forEach { fl ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .background(if (settings.focalLength == fl) themeColor else Color.Transparent)
                                                    .border(1.dp, themeColor.copy(alpha = 0.8f), CutCornerShape(1.dp))
                                                    .clickable { edit { it.copy(focalLength = fl) } }
                                                    .padding(vertical = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    "${fl}mm",
                                                    color = if (settings.focalLength == fl) Phosphor.Crt else themeColor,
                                                    fontSize = 7.5.sp,
                                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // Row 5: RANGEFINDER -- the real lens: autofocus, or held at a distance
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "RANGEFINDER",
                                        color = themeColor.copy(alpha = 0.6f),
                                        fontSize = 8.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        modifier = Modifier.width(80.dp)
                                    )
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .background(if (!settings.manualFocus) themeColor else Color.Transparent)
                                                .border(1.dp, themeColor.copy(alpha = 0.8f), CutCornerShape(1.dp))
                                                .clickable { edit { it.copy(manualFocus = false) } }
                                                .padding(vertical = 4.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            ScaleTile(glyph = null, label = "AUTO", tint = if (!settings.manualFocus) Phosphor.Crt else themeColor)
                                        }
                                        listOf(0.7f, 1.2f, 2.0f, 5.0f, 10.0f).forEach { fd ->
                                            // "∞" was a bare Unicode character resolved by font
                                            // fallback. It is a drawn glyph now -- see ScaleTile.
                                            val label = when (fd) {
                                                0.7f -> "0.7m"
                                                1.2f -> "1.2m"
                                                2.0f -> "2.0m"
                                                5.0f -> "5.0m"
                                                else -> ""
                                            }
                                            // The infinity mark belongs in the VALUE slot, not the
                                            // top glyph slot: on this scale it IS the reading, the
                                            // same way "2.0m" is on its neighbours. Passing it as
                                            // `glyph` put it on the row above the value and gave
                                            // this tile a shape none of its siblings had.
                                            val glyph: Glyph? = null
                                            val isSelected = settings.manualFocus && Math.abs(settings.focusDistance - fd) < 0.05f
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .background(if (isSelected) themeColor else Color.Transparent)
                                                    .border(1.dp, themeColor.copy(alpha = 0.8f), CutCornerShape(1.dp))
                                                    .clickable { edit { it.copy(manualFocus = true, focusDistance = fd) } }
                                                    .padding(vertical = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                ScaleTile(
                                                    glyph = glyph,
                                                    label = label,
                                                    tint = if (isSelected) Phosphor.Crt else themeColor,
                                                    labelGlyph = if (fd > 5.0f) Glyph.Infinity else null,
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                // Row 5.5: FINE HELICOID FOCUS RING
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "FOCUS RING",
                                        color = themeColor.copy(alpha = 0.6f),
                                        fontSize = 8.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        modifier = Modifier.width(80.dp)
                                    )
                                    // Was a Material Slider (rounded pill track, interpolating round
                                    // thumb). The FOCUS RING especially wants stepped detents -- a
                                    // focus ring on a real body clicks; it does not glide.
                                    SteppedSlider(
                                        value = (settings.focusDistance - 0.7f) / (10.0f - 0.7f),
                                        onValueChange = { turned ->
                                            edit { it.copy(manualFocus = true, focusDistance = 0.7f + turned * (10.0f - 0.7f)) }
                                        },
                                        // Dim in autofocus: the ring isn't what the lens is following.
                                        color = if (settings.manualFocus) themeColor else themeColor.copy(alpha = 0.35f),
                                        dimColor = themeColor.copy(alpha = 0.25f),
                                        segments = 24,
                                        modifier = Modifier.weight(1f),
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // Row 6: DEFOCUS FX -- a simulated blur, off unless chosen here. The distance is
                                // where the effect pretends the subject is, against the focus ring's.
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "DEFOCUS FX",
                                        color = themeColor.copy(alpha = 0.6f),
                                        fontSize = 8.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        modifier = Modifier.width(80.dp)
                                    )
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .background(if (!settings.defocusFx) themeColor else Color.Transparent)
                                                .border(1.dp, themeColor.copy(alpha = 0.8f), CutCornerShape(1.dp))
                                                .clickable { edit { it.copy(defocusFx = false) } }
                                                .padding(vertical = 4.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            ScaleTile(glyph = Glyph.Close, label = "OFF", tint = if (!settings.defocusFx) Phosphor.Crt else themeColor)
                                        }
                                        listOf(0.7f, 1.5f, 3.5f, 10.0f).forEach { sd ->
                                            // These four were COLOUR EMOJI -- cherry blossom, bust
                                            // in silhouette, bicyclist, snow-capped mountain -- i.e.
                                            // vendor artwork in full colour, inside a phosphor
                                            // viewfinder. The drawn set replaces them with one
                                            // family that reads as a RAMP: the same subject mark
                                            // receding as the distance grows.
                                            val label = when (sd) {
                                                0.7f -> "0.7m"
                                                1.5f -> "1.5m"
                                                3.5f -> "3.5m"
                                                else -> ""
                                            }
                                            // The far tile is FocusLandscape, not Infinity: this is
                                            // the SUBJECT scale, so it completes the receding-figure
                                            // ramp (macro -> portrait -> mid -> horizon). Infinity is
                                            // reserved for the FOCUS-DISTANCE scale above, where the
                                            // terminus is a numeric value rather than a subject.
                                            val glyph = when (sd) {
                                                0.7f -> Glyph.FocusMacro
                                                1.5f -> Glyph.FocusPortrait
                                                3.5f -> Glyph.FocusMid
                                                else -> Glyph.FocusLandscape
                                            }
                                            val isSelected = settings.defocusFx && !settings.fxFromTilt &&
                                                Math.abs(settings.fxSubjectDistance - sd) < 0.1f
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .background(if (isSelected) themeColor else Color.Transparent)
                                                    .border(1.dp, themeColor.copy(alpha = 0.8f), CutCornerShape(1.dp))
                                                    .clickable {
                                                        edit { it.copy(defocusFx = true, fxFromTilt = false, fxSubjectDistance = sd) }
                                                    }
                                                    .padding(vertical = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                ScaleTile(
                                                    glyph = glyph,
                                                    label = label,
                                                    tint = if (isSelected) Phosphor.Crt else themeColor,
                                                    labelGlyph = if (sd > 3.5f) Glyph.Infinity else null,
                                                )
                                            }
                                        }

                                        val isSensorSelected = settings.defocusFx && settings.fxFromTilt
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .background(if (isSensorSelected) themeColor else Color.Transparent)
                                                .border(1.dp, themeColor.copy(alpha = 0.8f), CutCornerShape(1.dp))
                                                .clickable { edit { it.copy(defocusFx = true, fxFromTilt = true) } }
                                                .padding(vertical = 4.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            ScaleTile(
                                                glyph = Glyph.Tilt,
                                                label = "TILT",
                                                tint = if (isSensorSelected) Phosphor.Crt else themeColor,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        DialMode.AST -> {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Readout(
                                    if (currentFix != null) "LOCAL SIDEREAL TIME" else "GREENWICH SIDEREAL TIME",
                                    CamMath.clockText(CamMath.siderealSeconds(nowEpochMs, currentFix?.longitude ?: 0.0)),
                                    themeColor, 14.sp
                                )
                                Readout("STAR CHART", "FOR SHOW ONLY", themeColor, 14.sp)
                            }
                        }
                        DialMode.NAV -> {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Readout("CAMERA HEADING (MAG)", pointing?.let { Pointing.headingText(it.heading) } ?: "NO SENSOR", themeColor, 14.sp)
                                Readout(
                                    "FIX ACCURACY // AGE",
                                    currentFix?.let { "${PositionText.accuracy(it.accuracyM)} // ${it.ageMs(nowBootMs) / 1000} S" } ?: "--",
                                    themeColor, 14.sp
                                )
                            }
                        }
                        DialMode.SYS -> {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "EMULSION CORES (${spoolLogs.size} EXPOSURES)",
                                        color = themeColor,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    
                                    if (spoolLogs.isNotEmpty()) {
                                        var clearArmed by remember { mutableStateOf(false) }
                                        LaunchedEffect(clearArmed) {
                                            if (clearArmed) {
                                                delay(4000)
                                                clearArmed = false
                                            }
                                        }
                                        Text(
                                            if (clearArmed) "PRESS AGAIN TO ERASE LOG" else "CLEAR SPOOL",
                                            color = Phosphor.Warn,
                                            fontSize = 8.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .border(1.dp, Phosphor.Warn, CutCornerShape(2.dp))
                                                .clickable {
                                                    if (clearArmed) onClearSpool()
                                                    clearArmed = !clearArmed
                                                }
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                if (spoolLogs.isEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(86.dp)
                                            .border(1.dp, themeColor.copy(alpha = 0.3f), CutCornerShape(2.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "SPOOL IS EMPTY. ENGAGE SHUTTER.",
                                            color = themeColor.copy(alpha = 0.5f),
                                            fontSize = 9.sp,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                } else {
                                    androidx.compose.foundation.lazy.LazyRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(86.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(spoolLogs.size) { index ->
                                            val log = spoolLogs[index] // the database already puts the latest first
                                            val logUri = Uri.parse(log.uriString)
                                            
                                            // Real film frame container with retro sprocket holes
                                            Column(
                                                modifier = Modifier
                                                    .width(135.dp)
                                                    .background(Color.Black)
                                                    .border(1.dp, themeColor.copy(alpha = 0.6f))
                                                    .clickable { onDevelopLog(log) }
                                                    .padding(vertical = 4.dp, horizontal = 6.dp)
                                            ) {
                                                // Top Sprocket Holes
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    repeat(4) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(width = 6.dp, height = 4.dp)
                                                                .background(Phosphor.Crt)
                                                                .border(0.5.dp, themeColor.copy(alpha = 0.3f))
                                                        )
                                                    }
                                                }
                                                
                                                Spacer(modifier = Modifier.height(3.dp))
                                                
                                                // Captured thumbnail & info row
                                                Row(
                                                    modifier = Modifier.weight(1f),
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    val isCurrentlyDeveloping = log.isDeveloping && (System.currentTimeMillis() - log.devStartTime < 8000L)

                                                    // Thumbnail or Developing Placeholder
                                                    if (isCurrentlyDeveloping) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(42.dp)
                                                                .background(Color.Black)
                                                                .border(0.5.dp, themeColor.copy(alpha = 0.8f)),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                                QuantumIcon(Glyph.Develop, themeColor, size = 12.dp)
                                                                Text("DEV", color = themeColor, fontSize = 6.sp, fontWeight = FontWeight.Bold)
                                                            }
                                                        }
                                                    } else {
                                                        AsyncImage(
                                                            model = logUri,
                                                            contentDescription = "Film thumbnail",
                                                            modifier = Modifier
                                                                .size(42.dp)
                                                                .border(0.5.dp, themeColor.copy(alpha = 0.4f)),
                                                            contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                                        )
                                                    }
                                                    
                                                    // Info terminal
                                                    Column(
                                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                                    ) {
                                                        Text(
                                                            "#${String.format(Locale.US, "%02d", log.frameNumber)}  ${log.filmProfile}",
                                                            color = themeColor, fontSize = 7.sp, fontWeight = FontWeight.Bold
                                                        )
                                                        Text(spoolExposure(log), color = themeColor.copy(alpha = 0.8f), fontSize = 6.sp)
                                                        val latitude = log.latitude
                                                        val longitude = log.longitude
                                                        val accuracy = log.positionAccuracy
                                                        if (latitude != null && longitude != null && accuracy != null) {
                                                            Text(PositionText.latitude(latitude, accuracy), color = themeColor.copy(alpha = 0.6f), fontSize = 6.sp)
                                                            Text(PositionText.longitude(longitude, accuracy), color = themeColor.copy(alpha = 0.6f), fontSize = 6.sp)
                                                        } else {
                                                            Text("NO POSITION", color = themeColor.copy(alpha = 0.6f), fontSize = 6.sp)
                                                        }
                                                        if (isCurrentlyDeveloping) {
                                                            GlyphLabel(
                                                                Glyph.Develop, "PROCESSING", themeColor, Fonts.ChakraPetch,
                                                                fontSize = 5.5.sp, iconSize = 6.dp, fontWeight = FontWeight.Bold,
                                                            )
                                                        } else {
                                                            GlyphLabel(
                                                                Glyph.Develop, "DEVELOP", themeColor, Fonts.ChakraPetch,
                                                                fontSize = 5.5.sp, iconSize = 6.dp, fontWeight = FontWeight.SemiBold,
                                                            )
                                                        }
                                                    }
                                                }
                                                
                                                Spacer(modifier = Modifier.height(3.dp))

                                                // Bottom Sprocket Holes
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    repeat(4) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(width = 6.dp, height = 4.dp)
                                                                .background(Phosphor.Crt)
                                                                .border(0.5.dp, themeColor.copy(alpha = 0.3f))
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }

        }

        // ----------------- REAL RECOVERED SPOOL THUMBNAIL (Latest Capture) -----------------
        if (latestPhoto != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 24.dp, bottom = if (isLandscape) 16.dp else 44.dp)
                    .size(56.dp)
                    .background(Phosphor.Crt)
                    .border(1.dp, themeColor, CutCornerShape(2.dp))
                    .padding(2.dp)
            ) {
                AsyncImage(
                    model = latestPhoto,
                    contentDescription = "Recovered Spool Thumbnail",
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CutCornerShape(1.dp))
                )
                // Small corner label
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .background(Phosphor.Crt.copy(alpha = 0.8f))
                        .padding(horizontal = 2.dp, vertical = 1.dp)
                ) {
                    Text("SPOOL", color = themeColor, fontSize = 7.sp)
                }
            }
        }

        // ----------------- RETRO SETTINGS KNOB (Bottom-Right, parallel to Shutter & Spool) -----------------
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = if (isLandscape) 16.dp else 44.dp)
                .size(56.dp)
                .background(Phosphor.Crt, CircleShape)
                .border(2.dp, themeColor, CircleShape)
                .clickable { onOpenSettings(true) },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2, size.height / 2)
                val radius = size.width / 2
                
                // Draw knurled outer ring
                drawCircle(
                    color = themeColor.copy(alpha = 0.2f),
                    radius = radius * 0.8f,
                    center = center
                )
                
                val teeth = 12
                for (i in 0 until teeth) {
                    val angle = (i * (360f / teeth)) * (Math.PI / 180f)
                    val startL = radius * 0.75f
                    val endL = radius * 0.95f
                    drawLine(
                        color = themeColor,
                        start = Offset(
                            (center.x + Math.cos(angle) * startL).toFloat(),
                            (center.y + Math.sin(angle) * startL).toFloat()
                        ),
                        end = Offset(
                            (center.x + Math.cos(angle) * endL).toFloat(),
                            (center.y + Math.sin(angle) * endL).toFloat()
                        ),
                        strokeWidth = 2.dp.toPx()
                    )
                }
                
                // Screwdriver slot crosshair
                drawLine(
                    color = themeColor,
                    start = Offset(center.x - 4.dp.toPx(), center.y),
                    end = Offset(center.x + 4.dp.toPx(), center.y),
                    strokeWidth = 1.5.dp.toPx()
                )
                drawLine(
                    color = themeColor,
                    start = Offset(center.x, center.y - 4.dp.toPx()),
                    end = Offset(center.x, center.y + 4.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )
            }
            Text(
                "SETT",
                color = themeColor,
                fontSize = 7.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 16.dp)
            )
        }

        // ----------------- SPECTACULAR RETRO CALIBRATION PANEL (SETTINGS) -----------------
        SettingsPanel(
            showSettingsPanel = screen.settingsOpen,
            onShowSettingsPanelChange = onOpenSettings,
            themeColor = themeColor,
            colorName = colorName,
            onCycleColor = onCycleColor,
            settings = settings,
            edit = edit,
            positionAccess = screen.positionAccess
        )

        // Holographic vertical laser scan and telemetry interference sweep overlay (Fallout style!)
        if (shutterProgress.value > 0f && shutterProgress.value < 2f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val progress = shutterProgress.value / 2f // normalize 0f..2f down to 0f..1f
                val w = size.width
                val h = size.height
                val scanY = progress * h

                // 1. Draw the beautiful phosphor glow decay trail trailing above the scanner line
                if (scanY > 0f) {
                    val trailHeight = 180.dp.toPx()
                    val startY = (scanY - trailHeight).coerceAtLeast(0f)
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(Color.Transparent, themeColor.copy(alpha = 0.2f), themeColor.copy(alpha = 0.45f)),
                            startY = startY,
                            endY = scanY
                        ),
                        topLeft = Offset(0f, startY),
                        size = Size(w, scanY - startY)
                    )
                }

                // 2. Draw holographic horizontal micro-grid lines that light up near the scan wavefront
                val gridDensity = 14.dp.toPx()
                var currentGridY = 0f
                while (currentGridY < h) {
                    val distanceToScan = Math.abs(currentGridY - scanY)
                    if (distanceToScan < 100.dp.toPx()) {
                        val intensity = (1f - (distanceToScan / (100.dp.toPx()))).coerceIn(0f, 1f)
                        drawLine(
                            color = themeColor.copy(alpha = intensity * 0.35f),
                            start = Offset(0f, currentGridY),
                            end = Offset(w, currentGridY),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                    currentGridY += gridDensity
                }

                // 3. Draw the main high-intensity neon holographic laser scanline
                // Layer 1: Wide diffuse glow
                drawLine(
                    color = themeColor.copy(alpha = 0.5f),
                    start = Offset(0f, scanY),
                    end = Offset(w, scanY),
                    strokeWidth = 9.dp.toPx()
                )
                // Layer 2: Core beam color
                drawLine(
                    color = themeColor,
                    start = Offset(0f, scanY),
                    end = Offset(w, scanY),
                    strokeWidth = 3.5.dp.toPx()
                )
                // Layer 3: White-hot super-focused center filament
                drawLine(
                    color = Color.White,
                    start = Offset(0f, scanY),
                    end = Offset(w, scanY),
                    strokeWidth = 1.2.dp.toPx()
                )

                // 4. Generate random horizontal digital glitch/telemetry offset blocks near the wavefront
                val seed = (progress * 120).toInt()
                val random = java.util.Random(seed.toLong())
                if (random.nextFloat() < 0.75f) {
                    val glitchCount = random.nextInt(4) + 2
                    for (i in 0 until glitchCount) {
                        val gWidth = random.nextFloat() * 120.dp.toPx() + 30.dp.toPx()
                        val gX = random.nextFloat() * (w - gWidth)
                        val gHeight = random.nextFloat() * 3.dp.toPx() + 1.dp.toPx()
                        val gOffsetDir = if (random.nextBoolean()) 1 else -1
                        val gOffsetY = scanY + (random.nextFloat() * 30.dp.toPx() - 15.dp.toPx())
                        
                        // Draw horizontal neon shift block
                        drawRect(
                            color = themeColor.copy(alpha = 0.55f),
                            topLeft = Offset(gX + gOffsetDir * 6.dp.toPx(), gOffsetY.coerceIn(0f, h)),
                            size = Size(gWidth, gHeight)
                        )
                    }
                }
            }
        }
    }
}

private enum class LensState { SEEKING, LOCKED, MISSED }
private data class FocusMark(val at: Offset, val state: LensState)

/** A console panel answers its own taps, so a press between its buttons doesn't refocus the lens behind it. */
private fun Modifier.keepsTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

@Composable
private fun Readout(label: String, value: String, color: Color, size: TextUnit) {
    Column {
        Text(label, color = color.copy(alpha = 0.6f), fontSize = 8.sp)
        Text(value, color = color, fontSize = size, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Older frames hold only what the dial was set to, and one drawn without a camera holds nothing real. */
private fun spoolExposure(log: SpoolLog): String = when {
    PhotoNames.isSimulated(log.uriString) -> "SIMULATED // NO CAMERA"
    log.exposureMeasured ->
        listOfNotNull(log.iso.takeIf { it > 0 }?.let { "ISO $it" }, log.shutterSpeed.ifEmpty { null }).joinToString(" ")
    log.shutterSpeed.isEmpty() -> "NO EXPOSURE DATA"
    else -> "DIAL: ISO ${log.iso} ${log.shutterSpeed}"
}

/** Says why there is no picture. Nothing at all while the camera works. */
@Composable
private fun CameraConditionCard(status: CameraStatus, color: Color, modifier: Modifier, onRetry: () -> Unit) {
    val fault = status as? CameraStatus.Fault
    if (fault == null && status != CameraStatus.Starting) return
    val tint = if (fault != null) Phosphor.Warn else color
    Column(
        modifier = modifier
            .background(Phosphor.Crt)
            .border(1.dp, tint, CutCornerShape(4.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (fault == null) {
            Text("PLEASE STANDBY", color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        } else {
            Text("CAMERA FAULT", color = tint, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(
                fault.reason,
                color = tint,
                fontSize = 10.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            QuantumButton(
                "START CAMERA AGAIN", color, color.copy(alpha = 0.6f),
                Fonts.ChakraPetch,
                bracketed = true,
                fontSize = 11.sp,
            ) { onRetry() }
        }
    }
}

/*
 * One tile of a viewfinder scale: an optional drawn glyph above its label.
 *
 * These tiles are ~7.5sp text inside a `weight(1f)` cell, so the glyph goes ABOVE the number rather
 * than beside it -- side by side there is not enough width for both to stay legible, and the number
 * is the thing being read. When there is no glyph this is exactly the Text it replaced.
 */
@Composable
private fun ScaleTile(glyph: Glyph?, label: String, tint: Color, labelGlyph: Glyph? = null) {
    /*
     * Fold 6 round 5 -- the infinity tile was still short, and round 4's fix explains why it only
     * looked fixed.
     *
     * Round 4 gave the far tile a `labelGlyph` so it would "occupy the row the number occupies on
     * every other tile". That was the right intent and it was never actually enforced: the tiles are
     * wrap-content boxes in a `weight(1f)` Row with no shared height, so each one sizes to whatever
     * it contains -- and a drawn 10dp mark is simply shorter than a 7.5sp text LINE BOX, which
     * carries the font's ascent and descent on top of the glyph itself. So the tile with a drawn
     * mark shrank, and it was the only one in the row that did. The two-element rhythm was there;
     * the height was not.
     *
     * There were also two DIFFERENT shapes in play, which is what let the rangefinder row hide the
     * same bug in reverse: a tile with no glyph took an early-return `Text` branch with no Column
     * and no value row at all, so its infinity tile was TALLER than its siblings rather than
     * shorter. One shape now, for every tile on both scales.
     *
     * The value row is a real slot:
     *   - an invisible sizer -- a blank line in the EXACT text style a number uses -- so the slot is
     *     as tall as a printed number at whatever font scale the Operator is running. A hardcoded dp
     *     would drift the moment system font size changes.
     *   - `heightIn(min = 12.dp)`, which is above the 10dp mark, so the drawn glyph can never be
     *     what drives the height.
     * Both branches therefore resolve to max(line height, 12dp) -- identical by construction, not by
     * having been eyeballed at one font scale on one device.
     */
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (glyph != null) QuantumIcon(glyph, tint, size = 9.dp)
        Box(
            modifier = Modifier.heightIn(min = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            // Sizer. Transparent, never read, and the reason the slot matches a number's height.
            Text(" ", color = Color.Transparent, fontSize = 7.5.sp, fontWeight = FontWeight.Bold)
            when {
                labelGlyph != null -> QuantumIcon(labelGlyph, tint, size = 10.dp)
                label.isNotEmpty() ->
                    Text(label, color = tint, fontSize = 7.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/*
 * CAM mode dial -- drawn BEHIND the telemetry console (Fold 6 round 4, Director call).
 *
 * Previous state: the dial was a CHILD of the console Box declared after its content, so it painted
 * a fully opaque 72dp disc ON TOP of the panel and its outward offset ran it off the right edge of
 * the display. It read as a sticker laid on the chassis.
 *
 * This is the same corner, but the draw order is inverted: the caller declares this BEFORE the
 * opaque panel, so the panel's own fill and border cut across the dial's lower-left. Nothing here
 * clips or fakes the cut -- the console does it, which means the cut line is exactly the console's
 * real edge in every dial mode, whatever height that mode gives the panel.
 *
 * Geometry follows from that. It sits 48dp above the panel's top edge and only 12dp past its right
 * edge -- previously +30dp, which was what pushed the disc into the screen bezel on a 320dp console
 * centred in a narrower viewport. So the exposed part is the top band plus a small right tab, and
 * the buried part is the lower-left. Two consequences:
 *   - The TICK GAP moves. It used to face right, back when right was the buried side; the sweep now
 *     runs 180 deg -> 90 deg clockwise so the 90 deg gap sits at the lower-left, i.e. inside the
 *     chassis where the ticks would not be visible anyway.
 *   - "TAP DIAL" is GONE. The Director's ruling was explicit: if burying the lower-left cuts the
 *     text, let the text go. It sat below centre at 6sp -- under the console edge, and smaller than
 *     anything else in the OS. The mode label survives, nudged up so it clears the cut line with
 *     room rather than by a pixel.
 *
 * Only the exposed part is tappable, which is correct: the buried part is behind an opaque panel
 * that owns those touches.
 */
@Composable
private fun ModeDialBehindConsole(
    themeColor: Color,
    activeDialMode: DialMode,
    onCycle: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .offset(x = 12.dp, y = (-48).dp)
            .size(72.dp)
            .background(Phosphor.Crt.copy(alpha = 0.9f), CircleShape)
            .border(2.dp, themeColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2, size.height / 2)
            val radius = size.width / 2

            val targetAngle = when (activeDialMode) {
                DialMode.EXP -> 0f
                DialMode.AST -> 90f
                DialMode.NAV -> 180f
                DialMode.SYS -> 270f
            }
            val angleRad = Math.toRadians(targetAngle.toDouble())

            // Central Leica screw boss.
            drawCircle(color = themeColor.copy(alpha = 0.4f), radius = radius * 0.4f, center = center)

            // Screwdriver alignment slot -- the dial's actual position indicator.
            drawLine(
                color = themeColor,
                start = Offset(
                    (center.x - cos(angleRad) * radius * 0.3f).toFloat(),
                    (center.y - sin(angleRad) * radius * 0.3f).toFloat()
                ),
                end = Offset(
                    (center.x + cos(angleRad) * radius * 0.3f).toFloat(),
                    (center.y + sin(angleRad) * radius * 0.3f).toFloat()
                ),
                strokeWidth = 2.dp.toPx()
            )

            // Three-quarter tick sweep, gap facing the buried lower-left corner.
            val steps = 9
            for (i in 0 until steps) {
                val tickAngle = 180f + (i * (270f / (steps - 1)))
                val tickRad = Math.toRadians(tickAngle.toDouble())
                val tickStart = radius * 0.82f
                val tickEnd = radius * 0.95f
                drawLine(
                    color = themeColor.copy(alpha = 0.6f),
                    start = Offset(
                        (center.x + cos(tickRad) * tickStart).toFloat(),
                        (center.y + sin(tickRad) * tickStart).toFloat()
                    ),
                    end = Offset(
                        (center.x + cos(tickRad) * tickEnd).toFloat(),
                        (center.y + sin(tickRad) * tickEnd).toFloat()
                    ),
                    strokeWidth = 1.dp.toPx()
                )
            }
        }

        // Mode label, raised clear of the console's cut line.
        Text(
            activeDialMode.label,
            color = themeColor,
            fontSize = 10.sp,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.offset(y = (-13).dp)
        )

        // The TAP TARGET is the EXPOSED band only -- the top 48dp, which is exactly the part of the
        // dial standing above the console's top edge.
        //
        // This matters because of the new draw order. The console panel that buries the dial's
        // lower-left has a background but no pointerInput, so it does NOT consume touches: a
        // clickable on the whole 72dp disc would keep taking taps from under an opaque panel, and
        // tapping the console's own "CORE SYMMETRY" corner would silently cycle the camera mode.
        // Drawn-behind has to mean out-of-reach behind, or the occlusion is a lie.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(48.dp)
                .clickable { onCycle() }
        )
    }
}
