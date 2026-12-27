package com.quantumos.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * FieldCipher — the OS's one cipher engine. Encode and decode, real cryptography, no network.
 *
 * WHY THIS EXISTS. COMMS's cipher terminal was the module's only screen that already did real work
 * — Base64/ROT13/Morse decoding — and it was still fiction in three ways: it could only DECODE, it
 * only accepted payloads carrying a `Cipher:` / `Morse:` / `Rot13:` tag, and the only things to
 * decode were three hardcoded "INTERCEPT" strings the app shipped with. An Operator could not put
 * their own text in and get anything out.
 *
 * It was also the THIRD copy of the same codecs: `FieldDecoder` (used by SIGNAL) had its own set,
 * and `CommsViewModel` had another. Same single-source failure as the phosphor hue, the atom mark
 * and the Material controls — so the primitives live here once, `FieldDecoder` delegates to them,
 * and COMMS's private copies are deleted.
 *
 * SCOPE, stated plainly so nobody over-reads it: BASE64 and HEX are ENCODINGS, not secrecy, and
 * ROT13 and MORSE are toys. Exactly one format here actually protects anything — [Format.AES_GCM].
 * The UI labels them accordingly rather than letting a base64 payload look like a secure one.
 *
 * Pure Kotlin/JVM: `java.util.Base64` and `javax.crypto`, no Android dependency, so all of it
 * unit-tests with zero emulator (CLAUDE.md: "Logic lives in com.quantumos.core (no UI deps,
 * unit-tested)").
 */

enum class CipherFormat(val label: String, val secure: Boolean, val needsPassphrase: Boolean) {
    BASE64("BASE64", secure = false, needsPassphrase = false),
    HEX("HEX", secure = false, needsPassphrase = false),
    ROT13("ROT13", secure = false, needsPassphrase = false),
    MORSE("MORSE", secure = false, needsPassphrase = false),
    AES_GCM("AES-256-GCM", secure = true, needsPassphrase = true),
}

data class CipherResult(
    val format: CipherFormat?,
    val output: String,
    val success: Boolean,
)

object FieldCipher {

    // ---------------------------------------------------------------- AES parameters
    //
    // AES-256-GCM with a PBKDF2 key. GCM rather than CBC because it is authenticated: a wrong
    // passphrase, or a payload someone altered in transit, fails LOUDLY with a tag mismatch instead
    // of quietly producing garbage that looks like a decode. For a field tool that distinction is
    // the whole point -- an Operator must never read tampered plaintext as though it were genuine.
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12          // 96-bit, the size GCM is specified for
    private const val TAG_BITS = 128

    private val random = SecureRandom()

    // ---------------------------------------------------------------- encode

    fun encode(format: CipherFormat, plaintext: String, passphrase: String = ""): CipherResult {
        if (plaintext.isEmpty()) return CipherResult(format, "NO PAYLOAD.", false)
        if (format.needsPassphrase && passphrase.isEmpty()) {
            return CipherResult(format, "PASSPHRASE REQUIRED FOR ${format.label}.", false)
        }
        if (format == CipherFormat.MORSE) {
            // Leaving them out changed the message: 5:30 went out as 530, and a Chinese line as nothing.
            val unsendable = morseUnsendable(plaintext)
            if (unsendable.isNotEmpty()) {
                return CipherResult(format, "MORSE HAS NO SIGN FOR: ${unsendable.take(12).joinToString(" ")}", false)
            }
        }
        return runCatching {
            val out = when (format) {
                CipherFormat.BASE64 -> b64Encode(plaintext.toByteArray(Charsets.UTF_8))
                CipherFormat.HEX -> plaintext.toByteArray(Charsets.UTF_8)
                    .joinToString("") { "%02x".format(it) }
                CipherFormat.ROT13 -> rot13(plaintext)
                CipherFormat.MORSE -> encodeMorse(plaintext)
                CipherFormat.AES_GCM -> encryptAes(plaintext, passphrase)
            }
            CipherResult(format, out, true)
        }.getOrElse {
            CipherResult(format, "ENCODE FAILED: ${it.message?.take(80) ?: "unknown"}", false)
        }
    }

    // ---------------------------------------------------------------- decode

    /**
     * Decode [payload]. Pass a [format] to force one, or null to auto-detect.
     *
     * Auto-detection deliberately does NOT try AES: an AES payload is base64 on the wire, so it
     * would decode "successfully" into binary noise and the Operator would be told it worked. It has
     * to be chosen, which is also the only way we know to ask for the passphrase.
     */
    fun decode(payload: String, format: CipherFormat? = null, passphrase: String = ""): CipherResult {
        val trimmed = payload.trim()
        if (trimmed.isEmpty()) return CipherResult(format, "NO PAYLOAD.", false)

        if (format != null) {
            if (format.needsPassphrase && passphrase.isEmpty()) {
                return CipherResult(format, "PASSPHRASE REQUIRED FOR ${format.label}.", false)
            }
            return runCatching {
                CipherResult(format, decodeAs(format, trimmed, passphrase), true)
            }.getOrElse {
                CipherResult(
                    format,
                    when {
                        format == CipherFormat.AES_GCM ->
                            "DECRYPT FAILED: wrong passphrase, or the payload was altered."
                        it is CharacterCodingException ->
                            "DECODE FAILED: ${format.label} is valid, but its bytes are not text."
                        else -> "DECODE FAILED: payload does not match ${format.label}."
                    },
                    false
                )
            }
        }

        return autoDetect(trimmed) ?: CipherResult(
            null,
            "NO PATTERN MATCH. Select a format, or paste a recognisable payload.",
            false
        )
    }

    /**
     * Best-effort format sniffing, in a fixed priority order so the answer is deterministic.
     * Narrowest alphabet first: MORSE (dots/dashes only) cannot be mistaken for anything, HEX is
     * narrower than BASE64, and ROT13 is last because ANY text is valid ROT13 -- offering it on a
     * guess would mean auto-detect never failed, which would make it useless.
     */
    private fun autoDetect(payload: String): CipherResult? {
        if (payload.matches(Regex("^[.\\-/\\s]+$"))) {
            runCatching { decodeAs(CipherFormat.MORSE, payload, "") }
                .onSuccess {
                    if (it.isNotBlank() && MORSE_UNKNOWN !in it) return CipherResult(CipherFormat.MORSE, it, true)
                }
        }
        val compact = payload.replace(Regex("\\s"), "")
        if (compact.matches(Regex("^[0-9a-fA-F]+$")) && compact.length % 2 == 0 && compact.isNotEmpty()) {
            runCatching { decodeAs(CipherFormat.HEX, payload, "") }
                .onSuccess { if (it.isPrintable()) return CipherResult(CipherFormat.HEX, it, true) }
        }
        if (compact.matches(Regex("^[A-Za-z0-9+/]+={0,2}$")) && compact.length % 4 == 0 && compact.isNotEmpty()) {
            runCatching { decodeAs(CipherFormat.BASE64, payload, "") }
                .onSuccess { if (it.isPrintable()) return CipherResult(CipherFormat.BASE64, it, true) }
        }
        return null
    }

    /*
     * A decode that produced control characters did not really succeed -- base64 and hex will
     * happily turn arbitrary bytes into "text". Without this check, auto-detect reports success on
     * an AES payload (which is base64 on the wire) and hands the Operator binary noise labelled as
     * a decoded message.
     */
    internal fun String.isPrintable(): Boolean =
        isNotEmpty() && none { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }

    private fun decodeAs(format: CipherFormat, payload: String, passphrase: String): String =
        when (format) {
            CipherFormat.BASE64 ->
                strictText(base64Bytes(payload))
            CipherFormat.HEX -> strictText(hexBytes(payload))
            CipherFormat.ROT13 -> rot13(payload)
            CipherFormat.MORSE -> decodeMorse(payload)
            CipherFormat.AES_GCM -> decryptAes(payload, passphrase)
        }

    // ---------------------------------------------------------------- primitives

    internal fun base64Bytes(payload: String): ByteArray = b64Decode(payload.replace(Regex("\\s"), ""))

    internal fun hexBytes(payload: String): ByteArray {
        val clean = payload.replace(Regex("\\s"), "")
        require(clean.length % 2 == 0) { "odd-length hex payload" }
        require(clean.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) { "not hex" }
        return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /**
     * These bytes as UTF-8 text, or a [CharacterCodingException] if they aren't text.
     *
     * The usual String constructor swaps in a replacement sign and carries on, so any four letters
     * "decoded" as BASE64.
     */
    internal fun strictText(bytes: ByteArray): String =
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()

    // ROT13 is its own inverse, which is why encode and decode share this.
    internal fun rot13(s: String): String = s.map { c ->
        when {
            c in 'a'..'z' -> 'a' + (c - 'a' + 13) % 26
            c in 'A'..'Z' -> 'A' + (c - 'A' + 13) % 26
            else -> c
        }
    }.joinToString("")

    internal fun decodeMorse(payload: String): String =
        payload.trim().split("/").joinToString(" ") { word ->
            word.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                .joinToString("") { MORSE_DECODE[it]?.toString() ?: MORSE_UNKNOWN }
        }

    internal fun encodeMorse(text: String): String =
        morseReady(text).split(Regex("\\s+")).filter { it.isNotBlank() }
            .joinToString(" / ") { word ->
                word.mapNotNull { MORSE_ENCODE[it] }.joinToString(" ")
            }

    /** Keyboards put in curly quotes and long dashes by themselves; Morse has the plain ones. */
    private fun morseReady(text: String): String = text.trim().uppercase()
        .replace('\u2019', '\'').replace('\u2018', '\'')
        .replace('\u201C', '"').replace('\u201D', '"')
        .replace('\u2013', '-').replace('\u2014', '-')

    /** Every character Morse can't carry, once each, whole codepoints so an emoji stays one sign. */
    private fun morseUnsendable(text: String): List<String> =
        morseReady(text).codePoints().toArray().toList().distinct()
            .filter { !Character.isWhitespace(it) }
            .map { String(Character.toChars(it)) }
            .filter { it.length > 1 || it[0] !in MORSE_ENCODE }

    // Pure JDK Base64 (java.util, not android.util) — :core carries no Android dependency.
    private fun b64Encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    private fun b64Decode(s: String): ByteArray = Base64.getDecoder().decode(s)

    /*
     * Wire format: base64( salt[16] | iv[12] | ciphertext+tag ).
     *
     * Salt and IV travel WITH the payload because they must: both are per-message and neither is
     * secret. Packing them in front means a payload is self-contained -- the Operator carries one
     * string and a passphrase, not three fields they have to keep together.
     */
    private fun encryptAes(plaintext: String, passphrase: String): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(TAG_BITS, iv))
        }
        val body = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return b64Encode(salt + iv + body)
    }

    private fun decryptAes(payload: String, passphrase: String): String {
        val raw = b64Decode(payload.replace(Regex("\\s"), ""))
        require(raw.size > SALT_BYTES + IV_BYTES) { "payload too short to be AES-GCM" }
        val salt = raw.copyOfRange(0, SALT_BYTES)
        val iv = raw.copyOfRange(SALT_BYTES, SALT_BYTES + IV_BYTES)
        val body = raw.copyOfRange(SALT_BYTES + IV_BYTES, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(TAG_BITS, iv))
        }
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(key, "AES")
    }

    /** Stands for a sign Morse doesn't have. Not a bare "?", which is a Morse character itself. */
    internal const val MORSE_UNKNOWN = "[?]"

    private val MORSE_DECODE: Map<String, Char> = mapOf(
        ".-" to 'A', "-..." to 'B', "-.-." to 'C', "-.." to 'D', "." to 'E',
        "..-." to 'F', "--." to 'G', "...." to 'H', ".." to 'I', ".---" to 'J',
        "-.-" to 'K', ".-.." to 'L', "--" to 'M', "-." to 'N', "---" to 'O',
        ".--." to 'P', "--.-" to 'Q', ".-." to 'R', "..." to 'S', "-" to 'T',
        "..-" to 'U', "...-" to 'V', ".--" to 'W', "-..-" to 'X', "-.--" to 'Y',
        "--.." to 'Z', "-----" to '0', ".----" to '1', "..---" to '2', "...--" to '3',
        "....-" to '4', "....." to '5', "-...." to '6', "--..." to '7',
        "---.." to '8', "----." to '9',
        ".-.-.-" to '.', "--..--" to ',', "..--.." to '?', ".----." to '\'', "-.-.--" to '!',
        "-..-." to '/', "-.--." to '(', "-.--.-" to ')', ".-..." to '&', "---..." to ':',
        "-.-.-." to ';', "-...-" to '=', ".-.-." to '+', "-....-" to '-', "..--.-" to '_',
        ".-..-." to '"', "...-..-" to '$', ".--.-." to '@'
    )

    private val MORSE_ENCODE: Map<Char, String> = MORSE_DECODE.entries.associate { it.value to it.key }
}
