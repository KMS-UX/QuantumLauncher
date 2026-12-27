package com.quantumos.core

/*
 * FieldDecoder — SIGNAL's offline decoder seed feature (SIGNAL + CONFIG Task Brief §2).
 * Ported interaction shape ONLY from the cryptographic decoder that used to live in RADIO (see
 * docs/future-signal/radio-decoder.md): custom input -> decode -> stepped terminal -> result. The
 * Gemini backend is NOT ported — this is real, local, deterministic decoding, same discipline as
 * :comms's own cipher terminal (Base64/Morse/ROT13), extended with hex. No AI, no network. A success
 * here is exact; anything uncertain is a failure that says why.
 * Pure Kotlin, no Android deps, so it unit-tests with zero emulator.
 */
enum class FieldSignalFormat { BASE64, HEX, MORSE, ROT13, AI, UNKNOWN }

data class FieldDecodeResult(val format: FieldSignalFormat, val output: String, val success: Boolean)

object FieldDecoder {
    // Recognised payload tags — same "Tag: payload" convention as :comms's cipher terminal, so an
    // Operator who has learned one field tool's decoder already knows this one.
    private val TAGS = mapOf(
        "cipher:" to FieldSignalFormat.BASE64,
        "hex:" to FieldSignalFormat.HEX,
        "morse:" to FieldSignalFormat.MORSE,
        "rot13:" to FieldSignalFormat.ROT13
    )

    fun decode(raw: String): FieldDecodeResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return FieldDecodeResult(FieldSignalFormat.UNKNOWN, "NO PAYLOAD.", false)
        }
        val tagEntry = TAGS.entries.firstOrNull { trimmed.startsWith(it.key, ignoreCase = true) }
        if (tagEntry != null) {
            val payload = trimmed.substring(tagEntry.key.length).trim()
            return safeDecode(tagEntry.value, payload)
        }
        // No explicit tag: try auto-detection in a fixed priority order, first plausible match wins.
        return autoDetect(trimmed) ?: FieldDecodeResult(
            FieldSignalFormat.UNKNOWN,
            "NO PATTERN MATCH. Tag the payload (CIPHER:/HEX:/MORSE:/ROT13:) or paste a recognizable format.",
            false
        )
    }

    /**
     * Without a tag, a format counts only if its bytes really are text. "TEST" is valid BASE64, but
     * it holds three bytes that aren't, so it's no match.
     */
    private fun autoDetect(payload: String): FieldDecodeResult? {
        val compact = payload.replace(Regex("\\s"), "")
        val candidates = buildList {
            if (payload.matches(Regex("^[.\\-/\\s]+$"))) add(FieldSignalFormat.MORSE)
            if (compact.length % 2 == 0 && compact.matches(Regex("^[0-9a-fA-F]+$"))) add(FieldSignalFormat.HEX)
            if (compact.length % 4 == 0 && compact.matches(Regex("^[A-Za-z0-9+/]+={0,2}$"))) add(FieldSignalFormat.BASE64)
        }
        return candidates.firstNotNullOfOrNull { format -> safeDecode(format, payload).takeIf { it.success } }
    }

    private fun safeDecode(format: FieldSignalFormat, payload: String): FieldDecodeResult =
        runCatching { decodeAs(format, payload) }
            .getOrElse {
                FieldDecodeResult(format, "DECODE FAILED: payload does not match its declared format.", false)
            }

    /*
     * The codecs live in [FieldCipher] and are called, not copied, so SIGNAL and COMMS can't give
     * two answers for one payload.
     */
    private fun decodeAs(format: FieldSignalFormat, payload: String): FieldDecodeResult = when (format) {
        FieldSignalFormat.BASE64 -> readBytes(format, FieldCipher.base64Bytes(payload))
        FieldSignalFormat.HEX -> readBytes(format, FieldCipher.hexBytes(payload))
        FieldSignalFormat.MORSE -> {
            val text = FieldCipher.decodeMorse(payload)
            when {
                text.isBlank() -> FieldDecodeResult(format, "NO MORSE SIGNS IN THIS PAYLOAD.", false)
                FieldCipher.MORSE_UNKNOWN in text ->
                    FieldDecodeResult(format, "SOME SIGNS ARE NOT MORSE: $text", false)
                else -> FieldDecodeResult(format, text, true)
            }
        }
        FieldSignalFormat.ROT13 -> FieldDecodeResult(format, FieldCipher.rot13(payload), payload.isNotEmpty())
        // A guess never comes from here: see SIGNAL's own AI GUESS.
        FieldSignalFormat.AI, FieldSignalFormat.UNKNOWN -> FieldDecodeResult(format, "", false)
    }

    /** The bytes as text, or the bytes themselves when they aren't text. */
    private fun readBytes(format: FieldSignalFormat, bytes: ByteArray): FieldDecodeResult {
        val text = runCatching { FieldCipher.strictText(bytes) }.getOrNull()
        if (text != null && with(FieldCipher) { text.isPrintable() }) return FieldDecodeResult(format, text, true)
        if (bytes.isEmpty()) return FieldDecodeResult(format, "NO PAYLOAD.", false)
        val shown = bytes.take(MAX_BYTES_SHOWN).joinToString(" ") { "%02X".format(it) }
        val more = if (bytes.size > MAX_BYTES_SHOWN) " \u2026" else ""
        return FieldDecodeResult(format, "VALID ${format.name}, BUT ITS ${bytes.size} BYTES ARE NOT TEXT: $shown$more", false)
    }

    private const val MAX_BYTES_SHOWN = 32
}

/*
 * SignalLevels — pure mapping from raw device readings to the 0..4 segmented-bar scale SIGNAL's
 * gauges render (Task Brief §2's "segmented bar in the house style"). Kept here, not in :signal's
 * ViewModel, so the mapping is unit-tested with zero emulator (SESSION-PLAYBOOK's testable-seam rule).
 */
object SignalLevels {
    // Cellular: TelephonyManager's own SignalStrength.level is already 0..4 (API 23+); just clamp it
    // defensively rather than trust an out-of-range value blindly.
    fun cellularBars(level: Int): Int = level.coerceIn(0, 4)

    // Wi-Fi: RSSI (dBm) -> 0..4 bars, the same threshold ladder Android's own
    // WifiManager.calculateSignalLevel(rssi, 5) uses internally.
    fun wifiBars(rssiDbm: Int): Int {
        val thresholds = intArrayOf(-88, -77, -66, -55)
        var level = 0
        for (t in thresholds) if (rssiDbm >= t) level++
        return level.coerceIn(0, 4)
    }

    // GPS: satellites-used-in-fix vs. satellites-visible -> a coarse fix-quality bar. No visible
    // satellites at all reads as 0 (no antenna view of the sky), not merely "weak."
    fun gpsBars(satellitesUsed: Int, satellitesVisible: Int): Int = when {
        satellitesVisible <= 0 -> 0
        satellitesUsed <= 0 -> 1
        else -> {
            val ratio = satellitesUsed.toFloat() / satellitesVisible.toFloat()
            (1 + ratio.coerceIn(0f, 1f) * 3f).toInt().coerceIn(1, 4)
        }
    }

    // Bluetooth: there is no ambient RSSI without actively scanning a specific peer, so SIGNAL
    // measures adapter/connection state honestly rather than fabricating a number for it.
    fun bluetoothBars(adapterOn: Boolean, bondedCount: Int, connectedCount: Int): Int = when {
        !adapterOn -> 0
        connectedCount > 0 -> 4
        bondedCount > 0 -> 2
        else -> 1
    }
}
