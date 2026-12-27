package com.quantumos.comms.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.ButtonEmphasis
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.PleaseStandbyCard
import com.quantumos.appshell.QuantumButton
import com.quantumos.comms.CommsUiState
import com.quantumos.comms.CommsViewModel
import com.quantumos.core.CipherFormat

/*
 * The cipher workspace — COMMS's first genuinely functional surface.
 *
 * WHAT IT WAS. A list of three hardcoded "INTERCEPT" strings the app shipped with, a payload box,
 * and a DECRYPT button that only worked on a payload carrying a `Cipher:` / `Morse:` / `Rot13:`
 * tag. The decoding itself was real; everything the Operator could actually reach was not. There
 * was no way to put your own text in and get anything out, which is the difference between a tool
 * and a prop.
 *
 * WHAT IT IS. Both directions, five formats, on whatever is typed — routed through :core's
 * `FieldCipher`, the same engine SIGNAL's decoder uses. Fully offline, no permissions, no network.
 *
 * THE ONE THING THIS SCREEN MUST NOT DO is let BASE64 look like secrecy. Four of the five formats
 * are encodings or toys and exactly one protects anything, so the format row marks the secure one
 * and the output panel says which class of thing just happened. A field tool that lets an Operator
 * believe a base64 payload is safe to transmit is worse than one that offers no cipher at all.
 */
@Composable
fun CipherScreen(
    viewModel: CommsViewModel,
    state: CommsUiState,
    bright: Color,
    dim: Color
) {
    val font = Fonts.ChakraPetch
    val fmt = state.cipherFormat
    var showPassphrase by remember { mutableStateOf(false) }

    // Keeps the plaintext and the passphrase out of screenshots and the recent-apps preview.
    val window = (LocalContext.current as? Activity)?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // ---- direction ----
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeTab("DECODE", !state.cipherEncodeMode, bright, dim, Modifier.weight(1f)) {
                viewModel.setCipherEncodeMode(false)
            }
            ModeTab("ENCODE", state.cipherEncodeMode, bright, dim, Modifier.weight(1f)) {
                viewModel.setCipherEncodeMode(true)
            }
        }

        Spacer(Modifier.height(10.dp))

        // ---- format ----
        Text("FORMAT", color = dim, fontFamily = font, fontSize = 11.sp)
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // AUTO is decode-only: there is nothing to detect when producing output.
            if (!state.cipherEncodeMode) {
                FormatChip("AUTO", fmt == null, secure = false, bright, dim) {
                    viewModel.selectCipherFormat(null)
                }
            }
            CipherFormat.entries.forEach { f ->
                FormatChip(f.label, fmt == f, f.secure, bright, dim) {
                    viewModel.selectCipherFormat(f)
                }
            }
        }

        // The honesty line. Stated as a property of the selected format rather than buried in help
        // text, because this is the moment the Operator is choosing what to trust.
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                fmt == null -> "AUTO — DETECTS MORSE / HEX / BASE64. NOT A DECRYPTION."
                fmt.secure -> "AUTHENTICATED ENCRYPTION. A WRONG PASSPHRASE OR AN ALTERED PAYLOAD FAILS LOUDLY."
                else -> "ENCODING ONLY — READABLE BY ANYONE. NOT SECRECY."
            },
            color = if (fmt?.secure == true) bright else dim,
            fontFamily = font,
            fontSize = 9.sp,
        )

        // ---- passphrase, only where it means something ----
        if (fmt?.needsPassphrase == true) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("PASSPHRASE", color = dim, fontFamily = font, fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                Text(
                    if (showPassphrase) "[ HIDE ]" else "[ SHOW ]",
                    color = dim, fontFamily = font, fontSize = 10.sp,
                    modifier = Modifier.clickable { showPassphrase = !showPassphrase }.padding(4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            ConsoleField(
                value = state.cipherPassphrase,
                onChange = viewModel::updateCipherPassphrase,
                bright = bright, dim = dim, font = font,
                singleLine = true,
                heightDp = 40,
                secret = true,
                hidden = !showPassphrase,
            )
            if (state.cipherEncodeMode && state.cipherPassphrase.length in 1 until SHORT_PASSPHRASE) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "SHORT PASSPHRASE \u2014 CAN BE GUESSED. USE FOUR WORDS OR MORE.",
                    color = Phosphor.Warn, fontFamily = font, fontSize = 9.sp,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            if (state.cipherEncodeMode) "PLAINTEXT" else "PAYLOAD",
            color = dim, fontFamily = font, fontSize = 11.sp
        )
        Spacer(Modifier.height(4.dp))
        ConsoleField(
            value = state.cipherInputText,
            onChange = viewModel::updateCipherInput,
            bright = bright, dim = dim, font = font,
            singleLine = false,
            heightDp = 96,
        )

        Spacer(Modifier.height(10.dp))
        QuantumButton(
            if (state.cipherEncodeMode) "ENCODE" else "ACTIVATE DECRYPTOR",
            bright, dim, font,
            bracketed = true,
            enabled = !state.isDecrypting && state.cipherInputText.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { viewModel.runCipher() }

        Spacer(Modifier.height(14.dp))

        if (state.isDecrypting) {
            Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
                PleaseStandbyCard(
                    subline = if (state.cipherEncodeMode) "ENCODING PAYLOAD…" else "RESOLVING DECRYPTION MATRIX…",
                    color = bright,
                    dimColor = dim,
                    font = font
                )
            }
        } else if (state.cipherOutputText.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (state.cipherOk) "OUTPUT" else "FAILED",
                    color = if (state.cipherOk) dim else Phosphor.Warn,
                    fontFamily = font, fontSize = 11.sp
                )
                Spacer(Modifier.weight(1f))
                // On AUTO, name the format that actually matched -- the Operator asked a question
                // and which format it was is part of the answer.
                val made = state.cipherOutputFormat
                if (state.cipherOk && made != null) {
                    Text(made.label, color = dim, fontFamily = font, fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .border(1.dp, if (state.cipherOk) dim else Phosphor.Warn, CutCornerShape(4.dp))
                    .padding(10.dp)
            ) {
                Text(
                    text = state.cipherOutputText,
                    color = if (state.cipherOk) bright else Phosphor.Warn,
                    fontFamily = font,
                    fontSize = 13.sp
                )
            }
            if (state.cipherOk) {
                Spacer(Modifier.height(8.dp))
                QuantumButton(
                    "USE AS INPUT", bright, dim, font,
                    emphasis = ButtonEmphasis.SECONDARY,
                    modifier = Modifier.fillMaxWidth(),
                ) { viewModel.promoteCipherOutput() }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

private const val SHORT_PASSPHRASE = 16

@Composable
private fun ModeTab(
    label: String,
    active: Boolean,
    bright: Color,
    dim: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .border(1.dp, if (active) bright else dim, CutCornerShape(4.dp))
            .background(if (active) bright.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(indication = null, interactionSource = null) { onClick() }
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (active) "[$label]" else label,
            color = if (active) bright else dim,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun FormatChip(
    label: String,
    active: Boolean,
    secure: Boolean,
    bright: Color,
    dim: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .border(1.dp, if (active) bright else dim, CutCornerShape(3.dp))
            .background(if (active) bright.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(indication = null, interactionSource = null) { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            // The bullet marks the one format that actually protects anything.
            if (secure) "• $label" else label,
            color = if (active) bright else dim,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ConsoleField(
    value: String,
    onChange: (String) -> Unit,
    bright: Color,
    dim: Color,
    font: androidx.compose.ui.text.font.FontFamily,
    singleLine: Boolean,
    heightDp: Int,
    /** Tells the keyboard not to suggest, learn or sync what is typed here. */
    secret: Boolean = false,
    hidden: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .border(1.dp, dim, CutCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text("> ", color = bright, fontFamily = font, fontSize = 13.sp)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = singleLine,
            keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
            visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = TextStyle(color = bright, fontFamily = font, fontSize = 13.sp),
            cursorBrush = SolidColor(bright),
            modifier = Modifier.fillMaxSize(),
        )
    }
}
