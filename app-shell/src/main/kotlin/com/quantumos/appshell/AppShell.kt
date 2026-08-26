package com.quantumos.appshell

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.core.NavigationChannel
import com.quantumos.core.PhosphorHue
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration

/*
 * QuantumOS — shared App Shell chrome (App Shell Integration, Phase 3). Extracted from the
 * launcher's LauncherUi.kt so every docked module (Optics, Nav, future companions) wears the exact
 * same phosphor tokens, CRT container, nameplate header, and PLEASE STANDBY beat rather than a
 * per-app reimplementation — "one App Shell every app inherits," per the House Style skill.
 */

// ---------- phosphor token source: one hue switch recolors everything ----------
object Phosphor {
    val GreenBright = Color(0xFF00FF00); val GreenDim = Color(0xFF00AA00)
    val AmberBright = Color(0xFFFFB000); val AmberDim = Color(0xFFA86F00)
    val CyanBright  = Color(0xFF00E5FF); val CyanDim  = Color(0xFF0090A8)
    val Warn = Color(0xFFFF3B1F)
    val Crt  = Color(0xFF020402)

    fun bright(h: PhosphorHue) = when (h) {
        PhosphorHue.GREEN -> GreenBright; PhosphorHue.AMBER -> AmberBright; PhosphorHue.CYAN -> CyanBright
    }
    fun dim(h: PhosphorHue) = when (h) {
        PhosphorHue.GREEN -> GreenDim; PhosphorHue.AMBER -> AmberDim; PhosphorHue.CYAN -> CyanDim
    }
}

@Immutable
data class TerminalConstraints(
    val containerWidth: Dp,
    val containerHeight: Dp,
    val isLetterboxed: Boolean,
    val rawWindowWidth: Dp,
    val rawWindowHeight: Dp,
    val systemBarsPadding: PaddingValues
)

/*
 * THE ONE DESIGN DECISION (Director's):
 *  - forceFixedContainer = FALSE (default): surface fills the real screen; CRT falloff frames it.
 *  - forceFixedContainer = TRUE: 9:19.5 letterbox — a deliberate "screen-in-chassis" look.
 *
 * BackHandler is owned by the calling screen (launcher's QuantumAppShell, or a docked module's own
 * top-level composable) so it can route its own nav before consuming — this container never
 * intercepts back itself.
 */
@Composable
fun QuantumOSLayoutShell(
    forceFixedContainer: Boolean = false,
    targetAspectRatio: Float = 9f / 19.5f,
    content: @Composable (TerminalConstraints) -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(Color.Black)
    ) {
        val rawWidth = maxWidth
        val rawHeight = maxHeight
        if (rawWidth <= 0.dp || rawHeight <= 0.dp) return@BoxWithConstraints

        val (cw, ch) = if (!forceFixedContainer) {
            rawWidth to rawHeight
        } else {
            val ratio = rawWidth.value / rawHeight.value
            when {
                ratio > targetAspectRatio -> (rawHeight * targetAspectRatio) to rawHeight
                ratio < targetAspectRatio -> rawWidth to (rawWidth / targetAspectRatio)
                else -> rawWidth to rawHeight
            }
        }

        val constraints = TerminalConstraints(
            containerWidth = cw,
            containerHeight = ch,
            isLetterboxed = (cw != rawWidth || ch != rawHeight),
            rawWindowWidth = rawWidth,
            rawWindowHeight = rawHeight,
            systemBarsPadding = WindowInsets.systemBars.asPaddingValues()
        )

        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .width(cw)
                    .height(ch)
                    .background(Phosphor.Crt)
                    .crtShader()
            ) {
                content(constraints)
            }
        }
    }
}

/*
 * REAL CRT shader. An AGSL RuntimeShader (RenderEffect, API 33+, covered by minSdk 33) that samples
 * the rendered content and lays scanlines, a CRT-falloff vignette, and a phosphor self-glow over it
 * on the GPU — not a CPU draw-loop (design-tokens rendering rule). Sets uniforms once per size, so
 * there is no idle redraw (static at rest).
 *
 * Safety net: if shader compilation ever fails — or on a pre-33 surface that slips through — it
 * falls back automatically to the cheap non-shader overlay below.
 *
 * NOTE for map-hosting modules (Nav): a RenderEffect renders its subtree into an offscreen buffer,
 * which a GLSurfaceView/TextureView-backed map is not captured into — use crtOverlay() instead for
 * any surface that hosts an embedded native map/camera view.
 */
private const val CRT_AGSL_SHADER = """
uniform shader content;
uniform float2 resolution;
half4 main(float2 coord) {
    half4 src = content.eval(coord);
    float2 uv = coord / resolution;
    // scanlines — soft dark bands, period ~3px
    float scan = 0.88 + 0.12 * (0.5 + 0.5 * sin(coord.y * 2.094));
    // CRT falloff — content fades toward the edges
    float2 c = uv - 0.5;
    float vig = clamp(1.0 - dot(c, c) * 1.15, 0.28, 1.0);
    float f = scan * vig;
    float3 rgb = float3(src.rgb) * f;
    // phosphor self-glow — lift the bright phosphor a touch
    float3 glow = float3(src.rgb) * float3(src.rgb) * 0.22;
    return half4(half3(rgb + glow), src.a);
}
"""

fun Modifier.crtShader(): Modifier = composed {
    // A LIT PANEL SUSPENDS THE TUBE. The burst surface has to be read by a camera, and the scanline
    // ripple and the corner falloff are measured noise laid across exactly the decision a decoder's
    // binarizer is making. See LitPanel.kt for the Fold 6 finding this comes from.
    val lit = CrtSuppression.suppressed
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return@composed if (lit) this else this.crtOverlay()
    }
    val shader = remember { runCatching { RuntimeShader(CRT_AGSL_SHADER) }.getOrNull() }
        ?: return@composed if (lit) this else this.crtOverlay()   // compile failed → cheap fallback
    var size by remember { mutableStateOf(IntSize.Zero) }
    this
        .onSizeChanged { size = it }
        .graphicsLayer {
            // Null rather than a second modifier chain: the layer stays, only the effect lifts, so
            // suppressing the tube cannot restructure the layout under a surface that is on screen.
            renderEffect = if (lit || size.width <= 0 || size.height <= 0) {
                null
            } else {
                shader.setFloatUniform("resolution", size.width.toFloat(), size.height.toFloat())
                RenderEffect
                    .createRuntimeShaderEffect(shader, "content")
                    .asComposeRenderEffect()
            }
        }
}

// Cheap non-shader CRT treatment — the automatic fallback if the AGSL shader can't compile, and the
// deliberate choice for any surface hosting an embedded native view (map/camera) a RenderEffect
// can't capture.
fun Modifier.crtOverlay(): Modifier = drawWithContent {
    drawContent()
    // Same lit-panel exemption as the shader path. Read inside the draw scope so a change
    // invalidates the draw rather than needing a recomposition.
    if (CrtSuppression.suppressed) return@drawWithContent
    val gap = 3.dp.toPx()
    var y = 0f
    while (y < size.height) {
        drawLine(Color(0x14000000), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        y += gap
    }
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.Transparent, Color(0xAA000000)),
            center = Offset(size.width / 2f, size.height / 2f),
            radius = size.maxDimension * 0.75f
        )
    )
}

/*
 * Adaptive chrome metrics (Fold 6 round 4).
 *
 * The App Shell chrome -- nameplate, channel strip, registration marks -- had had NO adaptive pass
 * at all. Phase 26 (C2) fixed the avatar's framing overflow on the inner display and was scoped to
 * exactly that; the chrome around it still drew phone-sized type across a 7.6" surface, so on the
 * unfolded display the nameplate read as a small label floating in a lot of nothing.
 *
 * Deliberately keyed on the MEASURED width, not on a `WindowSizeClass`. Adding one means adding
 * `androidx.window` to a pinned toolchain, and size-class buckets answer a coarser question than the
 * one that is actually wrong here. This is the same reasoning C2 recorded for the avatar clamp, kept
 * consistent.
 *
 * The break is at 600dp and the compact branch returns EXACTLY the values the chrome used before, so
 * nothing on the Fold's cover screen, or on any ordinary phone, can move. Only the unfolded display
 * and tablets see a change -- which keeps this from being a risk to the surface under test.
 *
 * What this does NOT do: hinge avoidance. There is still no `FoldingFeature` awareness anywhere, so
 * centred content on the inner display still lands across the fold. That genuinely requires
 * `androidx.window`; it is a separate, dependency-adding change and is flagged rather than smuggled
 * in here.
 */
data class ChromeMetrics(
    val titleSp: androidx.compose.ui.unit.TextUnit,
    val channelSp: androidx.compose.ui.unit.TextUnit,
    val stripSp: androidx.compose.ui.unit.TextUnit,
    val markDp: Dp,
    val hPad: Dp,
    val vPad: Dp,
)

@Composable
fun rememberChromeMetrics(): ChromeMetrics {
    val widthDp = LocalConfiguration.current.screenWidthDp
    return remember(widthDp) {
        if (widthDp < 600) {
            // The pre-existing values, unchanged. Compact must be a no-op.
            ChromeMetrics(14.sp, 12.sp, 11.sp, 11.dp, 16.dp, 8.dp)
        } else {
            ChromeMetrics(18.sp, 15.sp, 14.sp, 14.dp, 28.dp, 12.dp)
        }
    }
}

// Opaque nameplate header with registration marks — top App Shell chrome. Every docked module's
// header rolls the Vitality shade tucks-behind rule the same way: this background is opaque, never
// letting content bleed through.
@Composable
fun NameplateHeader(channelName: String, color: Color, dimColor: Color, font: FontFamily) {
    val m = rememberChromeMetrics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Phosphor.Crt)
            .padding(horizontal = m.hPad, vertical = m.vPad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "QUANTUM OS",
            color = color,
            fontFamily = font,
            fontSize = m.titleSp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = "// $channelName",
            color = dimColor,
            fontFamily = font,
            fontSize = m.channelSp
        )
        Spacer(Modifier.width(12.dp))
        // Registration mark. Was a bare "[⊕]" -- a font-fallback glyph standing in for the
        // nameplate's alignment target. Drawn now, so it is house art and carries the active hue.
        QuantumIcon(Glyph.Crosshair, dimColor, size = m.markDp)
    }
}

// Shared "◄ HOME" return affordance every docked module's own AppShell wrapper places over the
// nameplate's top-end corner (Item 1: the house back-arrow icon, drawn once here instead of each
// module's wrapper hand-rolling the same text row — see comms/files/audio/config/optics/radio/
// signal/nav AppShell.kt, all identical before this pass).
@Composable
fun BackHomeAffordance(
    color: Color,
    font: FontFamily,
    onReturnHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.clickable { onReturnHome() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        QuantumIcon(Glyph.Back, tint = color, size = 11.dp)
        Spacer(Modifier.width(4.dp))
        Text(text = "HOME", color = color, fontFamily = font, fontSize = 11.sp)
    }
}

// Channel navigation strip below the nameplate — launcher-only chrome (HOME/APPS/STATUS/LOG), kept
// here so it stays a single source alongside the header it sits under.
@Composable
fun ChannelStrip(
    current: NavigationChannel,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    onSelect: (NavigationChannel) -> Unit
) {
    val m = rememberChromeMetrics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = m.hPad - 4.dp, vertical = 4.dp)
    ) {
        NavigationChannel.entries.forEach { channel ->
            val active = channel == current
            val tint = if (active) color else dimColor
            val glyph = when (channel) {
                NavigationChannel.HOME -> Glyph.ChannelHome
                NavigationChannel.APPS -> Glyph.ChannelApps
                NavigationChannel.STATUS -> Glyph.ChannelStatus
                NavigationChannel.LOG -> Glyph.ChannelLog
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clickable { onSelect(channel) }
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                QuantumIcon(glyph, tint = tint, size = m.markDp + 1.dp)
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (active) "[${channel.name}]" else " ${channel.name} ",
                    color = tint,
                    fontFamily = font,
                    fontSize = m.stripSp
                )
            }
        }
    }
}

// PLEASE STANDBY card — the one universal loading/transition beat (House Style: never a generic
// spinner). Public so every docked module reuses it for its own hand-off beat instead of rebuilding.
@Composable
fun PleaseStandbyCard(subline: String, color: Color, dimColor: Color, font: FontFamily) {
    androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("PLEASE STANDBY", color = color, fontFamily = font, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (subline.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(subline, color = dimColor, fontFamily = font, fontSize = 12.sp)
        }
    }
}

// Segmented phosphor gauge (M3 Vitality panel) — extracted here (SIGNAL + CONFIG Task Brief) so
// SIGNAL's four link-diagnostic gauges render "the same visual language as the Vitality panel's
// Signal/Power/Core Temp gauges" per the brief, instead of a per-module reimplementation. No
// Material LinearProgressIndicator anywhere in the house — phosphor segments only.
@Composable
fun SegmentedGauge(
    label: String,
    filled: Int,
    total: Int,
    value: String,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    /**
     * Optional mark drawn after the value -- the POWER gauge's charging bolt is the first caller.
     * It exists because that bolt used to be a " ⚡" appended to the value STRING, i.e. a
     * font-fallback glyph inside a number. A gauge is the right place to own its own status mark.
     */
    trailingGlyph: Glyph? = null,
) {
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(label.padEnd(10), color = dimColor, fontFamily = font, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Text(value, color = color, fontFamily = font, fontSize = 12.sp)
            if (trailingGlyph != null) {
                Spacer(Modifier.width(4.dp))
                QuantumIcon(trailingGlyph, color, size = 11.dp)
            }
        }
        Spacer(Modifier.height(3.dp))
        Row(Modifier.fillMaxWidth()) {
            repeat(total) { i ->
                Box(
                    Modifier
                        .weight(1f)
                        .height(10.dp)
                        .background(if (i < filled) color else dimColor.copy(alpha = 0.22f))
                )
                if (i < total - 1) Spacer(Modifier.width(2.dp))
            }
        }
    }
}

/*
 * SteppedSlider -- the house's interactive bar, and the replacement for Material3 `Slider`.
 *
 * Why it exists (Fold 6: "the design language seems to differ from the other main modules"): RADIO
 * was driving its tuning and volume with stock `Slider`s, which draw a fully-rounded pill track and
 * a round floating thumb. That is Material's vocabulary, not this one -- CLAUDE.md rules out
 * Material-default controls, and the house says motion is "stepped, not interpolated". Two rounded
 * pills were the loudest thing on the screen and the reason the module read as a different app.
 *
 * This is the same segment language [SegmentedGauge] already uses for every readout in the OS, made
 * interactive: discrete blocks, quantised to a segment on tap AND on drag, so the value can never
 * land between steps and there is no thumb to interpolate. One vocabulary for showing a level and
 * for setting one.
 *
 * [value] and the [onValueChange] callback are normalised 0..1 so the control knows nothing about
 * frequencies or percentages -- the caller owns its own units.
 */
@Composable
fun SteppedSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    color: Color,
    dimColor: Color,
    modifier: Modifier = Modifier,
    segments: Int = 24,
    height: Dp = 14.dp,
) {
    val clamped = value.coerceIn(0f, 1f)
    // Round rather than truncate: at the top of the range truncation leaves the last segment dark
    // even at 100%, which reads as "not quite maxed" on a control that is maxed.
    val filled = kotlin.math.round(clamped * segments).toInt().coerceIn(0, segments)

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }

        fun emit(x: Float) {
            val raw = (x / widthPx).coerceIn(0f, 1f)
            // Quantise to a segment edge, so tapping anywhere inside a block selects that block.
            onValueChange(kotlin.math.round(raw * segments) / segments.toFloat())
        }

        Row(
            Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(segments, widthPx) {
                    detectTapGestures { emit(it.x) }
                }
                .pointerInput(segments, widthPx) {
                    detectHorizontalDragGestures { change, _ -> emit(change.position.x) }
                }
        ) {
            repeat(segments) { i ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(if (i < filled) color else dimColor.copy(alpha = 0.22f))
                )
                if (i < segments - 1) Spacer(Modifier.width(2.dp))
            }
        }
    }
}
