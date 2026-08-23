package com.quantumos.appshell

import com.quantumos.core.SoundCue

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The house control vocabulary — buttons, toggles, dialogs.
 *
 * WHY THIS FILE EXISTS. The Director's round-3 note on RADIO was "the design language seems to
 * differ from the other main modules", and the cause was not corner radius: RADIO drove its controls
 * with Material3 `Button` / `IconButton` / `Slider`, which bring their own ripple, elevation,
 * minimum height, content padding, fully-rounded pill tracks and interpolated thumb motion. RADIO was
 * fixed by hand-rolling the Box + border + clickable idiom in place.
 *
 * A repo sweep this round found the same defect in THREE more modules — OPTICS (5 Material Switches,
 * 3 Sliders, 3 Buttons), FILES (8 Buttons and 3 Material AlertDialogs, which `CLAUDE.md` bans by
 * name) and AUDIO (6 Buttons) — plus 67 `RoundedCornerShape` between them. Fixing those the way RADIO
 * was fixed would hand-roll the same idiom a fifth, sixth and seventh time, which is exactly the
 * single-source failure this OS keeps rediscovering: the APPS-grid icons, the phosphor hue, the atom
 * mark and the HOME affordance were all the same mistake wearing different clothes.
 *
 * So the idiom is written down ONCE, here, next to `SteppedSlider` (which round 3 already promoted
 * for the same reason) and `SegmentedGauge`. Nothing in this file knows the active hue — every call
 * site passes its own `color`/`dimColor`, so retinting stays in `Phosphor.bright/dim()`.
 *
 * House rules these encode, so they do not have to be re-argued per module:
 *   - Square/cut corners, never rounded pills.
 *   - Border-and-ground, never fill-and-elevation. There is no Material surface here.
 *   - No ripple, no state-layer, no bouncy settle: `indication = null` and stepped state changes.
 *   - Disabled is dimmer, never greyed to an off-palette grey.
 */

// ---------------------------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------------------------

/*
 * The house pressable. Replaces every Material `Button` / `TextButton` / `IconButton` in the OS.
 *
 * [emphasis] is the only styling knob, and it is deliberately not a colour: modules must not decide
 * their own hues (house rule: "one token source; never hardcode hues per-screen"). PRIMARY draws on
 * the bright token, SECONDARY on the dim one, WARN on `--warn` for destructive or alert actions
 * only.
 */
enum class ButtonEmphasis { PRIMARY, SECONDARY, WARN }

@Composable
fun QuantumButton(
    label: String,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    modifier: Modifier = Modifier,
    glyph: Glyph? = null,
    emphasis: ButtonEmphasis = ButtonEmphasis.PRIMARY,
    enabled: Boolean = true,
    bracketed: Boolean = false,
    fontSize: androidx.compose.ui.unit.TextUnit = 11.sp,
    /**
     * The cue this press makes, or null for a silent control.
     *
     * SOUND LIVES IN THE VOCABULARY, NOT AT THE CALL SITES. Nine modules were silent because giving
     * them sound meant remembering to add it in every one; putting the cue here means the OS gained
     * its click everywhere at once, and the exceptions are the things that have to be declared
     * rather than the rule. Same reasoning that put hinge awareness in `QuantumDialog`.
     *
     * A WARN-emphasis button denies rather than confirms: it is the control that refuses, blocks or
     * destroys, and the house palette has a sound for exactly that. Callers can still override.
     */
    cue: String? = if (emphasis == ButtonEmphasis.WARN) SoundCue.BUZZ_DENIED else SoundCue.UI_CLUNK,
    onClick: () -> Unit,
) {
    val base = when (emphasis) {
        ButtonEmphasis.PRIMARY -> color
        ButtonEmphasis.SECONDARY -> dimColor
        ButtonEmphasis.WARN -> Phosphor.Warn
    }
    // Disabled is the SAME hue at lower alpha, never a grey. A grey would be the one off-palette
    // colour in a phosphor-only OS, and it would read as a different control rather than the same
    // control unavailable.
    val tint = if (enabled) base else base.copy(alpha = 0.35f)

    Box(
        modifier
            .border(BorderStroke(1.dp, tint), CutCornerShape(4.dp))
            .clickable(enabled = enabled, indication = null, interactionSource = null) {
                // Before the action, not after: a cue that waits on a handler which navigates away
                // or blocks would arrive late or not at all, and the click is feedback for the PRESS.
                cue?.let { SoundRuntime.play(it) }
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (glyph != null) {
                QuantumIcon(glyph, tint = tint, size = 13.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = if (bracketed) "[ $label ]" else label,
                color = tint,
                fontFamily = font,
                fontSize = fontSize,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Toggles
// ---------------------------------------------------------------------------------------------

/*
 * The house on/off control. Replaces every Material `Switch` and `Checkbox`.
 *
 * A Material Switch is a fully-rounded pill track with a thumb that SLIDES between ends — rounded
 * shape language plus interpolated motion, i.e. both of the house style's two "no" answers in one
 * widget. This is the `[●]` / `[ ]` bracket affordance the launcher's Vitality `ActionCell` already
 * uses, so the OS has one way of saying "this is on".
 *
 * The bracket pair stays as TEXT and only the fill mark inside it is drawn, so an unlit toggle keeps
 * the exact spacing of a lit one and the row never reflows when it changes state.
 */
@Composable
fun QuantumToggle(
    // Nullable: many console rows already print their own label and description in a Column beside
    // the control, and a second label inside the toggle would just repeat it. With no label the
    // control collapses to the bracket indicator alone and does not claim the row's width.
    label: String?,
    checked: Boolean,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    statusOn: String = "ON",
    statusOff: String = "OFF",
    fontSize: androidx.compose.ui.unit.TextUnit = 11.sp,
    onCheckedChange: (Boolean) -> Unit,
) {
    val tint = when {
        !enabled -> dimColor.copy(alpha = 0.35f)
        checked -> color
        else -> dimColor
    }
    Row(
        modifier
            .clickable(enabled = enabled, indication = null, interactionSource = null) {
                /*
                 * A toggle says which way it went, which a single click cannot.
                 *
                 * Switching something ON is a grant and switching it OFF is not, so the two use the
                 * palette's granted and denied pair rather than one neutral clunk. That is the whole
                 * argument for having a sound palette instead of a sound: the cue carries the
                 * DIRECTION, so an Operator working by feel knows the state without looking.
                 */
                SoundRuntime.play(
                    if (!checked) SoundCue.CONFIRM_GRANTED else SoundCue.UI_CLUNK
                )
                onCheckedChange(!checked)
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (label != null) {
            Text(label, color = tint, fontFamily = font, fontSize = fontSize)
            Spacer(Modifier.weight(1f))
        }
        Text("[", color = tint, fontFamily = font, fontSize = fontSize)
        Box(Modifier.size(8.dp), contentAlignment = Alignment.Center) {
            if (checked) QuantumIcon(Glyph.Dot, tint, size = 8.dp)
        }
        Text(
            "] ${if (checked) statusOn else statusOff}",
            color = tint,
            fontFamily = font,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Dialogs
// ---------------------------------------------------------------------------------------------

/*
 * The house modal. Replaces Material `AlertDialog`, which `CLAUDE.md` rules out by name
 * ("No Material-default app bars/FABs/dialogs").
 *
 * Deliberately NOT built on `androidx.compose.ui.window.Dialog`: that opens a real platform window,
 * which means a second window with its own decor and its own insets, sitting OUTSIDE the CRT
 * treatment and outside `engageFieldUnitDisplay()`'s system-bar hiding. A dialog that escapes the
 * shader is a dialog that does not look like it belongs to this OS — and the first hardware pass
 * already caught one class of "something is rendering outside our chrome" defect (the system bars on
 * every surface). This is an in-tree overlay instead: same window, same CRT falloff, same insets.
 *
 * The scrim swallows taps so the content behind cannot be operated through it, and — unlike a
 * Material dialog — does NOT dismiss on outside tap. A field instrument asks a question and waits
 * for an answer; it does not let a stray thumb decide.
 */
@Composable
fun QuantumDialog(
    title: String,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    modifier: Modifier = Modifier,
    message: String? = null,
    content: @Composable (() -> Unit)? = null,
    actions: @Composable RowScopeActions.() -> Unit,
) {
    // Hinge awareness comes free to every modal in the OS by living here rather than at each call
    // site (Fold 6 round 6). A centred dialog is precisely the thing that lands on the crease, and
    // there is no version of "read this and answer" that works with a fold running through it.
    // A no-op unless the fold is actually separating.
    val fold by rememberFoldState()

    Box(
        modifier
            .fillMaxSize()
            // Swallows taps: no outside-tap dismissal, and nothing behind stays operable.
            .clickable(indication = null, interactionSource = null) { }
            .background(Phosphor.Crt.copy(alpha = 0.88f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .avoidHinge(fold)
                .padding(24.dp)
                .widthIn(max = 420.dp)
                .background(Phosphor.Crt)
                .border(BorderStroke(1.dp, color), CutCornerShape(6.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title.uppercase(),
                    color = color,
                    fontFamily = font,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                // The nameplate's own registration mark, so a modal reads as part of the chassis.
                QuantumIcon(Glyph.Crosshair, dimColor, size = 10.dp)
            }
            Spacer(Modifier.height(10.dp))

            if (message != null) {
                Text(message, color = dimColor, fontFamily = font, fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
            }
            if (content != null) {
                content()
                Spacer(Modifier.height(12.dp))
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RowScopeActions(this).actions()
            }
        }
    }
}

/*
 * A tiny receiver so a dialog's action row can lay buttons out evenly without every call site
 * repeating `Modifier.weight(1f)` on each one and getting it subtly different.
 */
class RowScopeActions(private val scope: androidx.compose.foundation.layout.RowScope) {
    @Composable
    fun Action(
        label: String,
        color: Color,
        dimColor: Color,
        font: FontFamily,
        emphasis: ButtonEmphasis = ButtonEmphasis.PRIMARY,
        enabled: Boolean = true,
        onClick: () -> Unit,
    ) = with(scope) {
        QuantumButton(
            label = label,
            color = color,
            dimColor = dimColor,
            font = font,
            emphasis = emphasis,
            enabled = enabled,
            bracketed = emphasis == ButtonEmphasis.PRIMARY,
            modifier = Modifier.weight(1f),
            onClick = onClick,
        )
    }
}

/*
 * The house transient notice. Replaces `Toast.makeText`, of which CAM had six.
 *
 * An Android Toast is a grey Material capsule in the PLATFORM's font, drawn by the system in its own
 * window — so it is off-palette, off-typeface, and floats outside the CRT treatment entirely. It is
 * the same category of mistake as the emoji glyphs the Glyph Sweep removed: what actually rendered
 * was whatever the device decided, not house art.
 *
 * Caller owns the timing (a `LaunchedEffect` that clears the message), because this is a plain
 * composable in the tree rather than a system service — which is also what keeps it inside the
 * shader and the insets.
 */
@Composable
fun QuantumNotice(
    text: String,
    color: Color,
    font: FontFamily,
    modifier: Modifier = Modifier,
    warn: Boolean = false,
) {
    val tint = if (warn) Phosphor.Warn else color
    Box(
        modifier
            .background(Phosphor.Crt)
            .border(BorderStroke(1.dp, tint), CutCornerShape(4.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            QuantumIcon(if (warn) Glyph.Beacon else Glyph.Diamond, tint = tint, size = 10.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text.uppercase(),
                color = tint,
                fontFamily = font,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Text entry
// ---------------------------------------------------------------------------------------------

/*
 * The house text field. Replaces Material `OutlinedTextField` / `TextField`.
 *
 * An OutlinedTextField brings a rounded outline, a floating label that ANIMATES from placeholder to
 * notch, and Material's own focus colours -- rounded shape language plus interpolated motion again,
 * and a label that moves is exactly the kind of idle-ish animation the house style rules out. It is
 * also physically taller than anything else in a console row because of its own minimum height.
 *
 * This is the `> ` console-prompt idiom the QUARK Assistant View already uses for free text, made
 * reusable: a BasicTextField in a bordered Box, label printed above as a static caption, and the
 * cursor drawn in the active hue.
 */
@Composable
fun QuantumTextField(
    value: String,
    onValueChange: (String) -> Unit,
    color: Color,
    dimColor: Color,
    font: FontFamily,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minHeight: Dp = 0.dp,
) {
    Column(modifier) {
        if (label != null) {
            Text(label.uppercase(), color = dimColor, fontFamily = font, fontSize = 10.sp)
            Spacer(Modifier.height(4.dp))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .border(BorderStroke(1.dp, dimColor), CutCornerShape(4.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text("> ", color = color, fontFamily = font, fontSize = 12.sp)
            Box(Modifier.weight(1f)) {
                if (value.isEmpty() && placeholder != null) {
                    Text(placeholder, color = dimColor, fontFamily = font, fontSize = 12.sp)
                }
                androidx.compose.foundation.text.BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = color, fontFamily = font, fontSize = 12.sp
                    ),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(color),
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { if (minHeight > 0.dp) it.height(minHeight) else it },
                )
            }
        }
    }
}
