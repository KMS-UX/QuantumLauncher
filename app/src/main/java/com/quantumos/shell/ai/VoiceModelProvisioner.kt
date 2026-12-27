package com.quantumos.shell.ai

import android.content.Context
import com.quantumos.core.StartGuard
import com.quantumos.quarkbrain.excuseHarmlessExit
import com.quantumos.core.VoicePack
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * Provisions the on-device assets [SherpaKokoroVoiceEngine] needs, and reports what's present.
 *
 * The large sherpa Kokoro model dir (`model.onnx`, `tokens.txt`, `espeak-ng-data/`, `voices.bin`)
 * is NOT bundled: the Director downloads the sherpa `kokoro-multi-lang-v1_0` tarball on-device and
 * imports it via [importModelTarBz2], which extracts it here. Until that lands, [status].modelReady
 * is false and the engine falls back to the placeholder. See voice/quark-phase2b/HANDOFF.md.
 *
 * **Why the H2 voice is a patched copy of the model's own `voices.bin`, not a standalone file:**
 * sherpa's kokoro model bakes a fixed speaker count (`n_speakers`, read from the ONNX metadata) and
 * fatally `_Exit()`s — an uncatchable process kill, not a Kotlin exception — if the `voices` file's
 * float count doesn't equal `n_speakers × 510 × 256` exactly (verified against sherpa's C++,
 * `offline-tts-kokoro-model.cc`). Our owned H2 embedding is only *one* speaker's worth, so handing
 * it to sherpa as-is crashes the whole app the instant the model loads it. The fix: take the
 * tarball's own `voices.bin` (the exact size that model expects) and overwrite one speaker slot's
 * bytes with our H2 embedding, so the file size still matches and `sid` picks H2 out of the pack.
 */
object VoiceModelProvisioner {

    private const val ROOT = "quark_voice"
    private const val H2_ASSET = "$ROOT/quark_voice_H2.f32"        // 510x256 float32, ONE speaker's block

    private const val BLOCK_BYTES = VoicePack.VOICE_BLOCK_BYTES   // 522_240 — one speaker

    data class ModelStatus(
        val modelReady: Boolean,
        val modelPath: String,
        val tokensPath: String,
        val dataDirPath: String,
        val missing: List<String>,
    )

    /** The patched voices file plus the speaker id (`sid`) at which QUARK-H2 lives inside it. */
    data class VoicesResult(val file: File, val sid: Int)

    private var pack: VoicePack? = null
    private var guard: StartGuard? = null

    private fun root(context: Context) = File(context.applicationContext.filesDir, ROOT)

    /** The model's folder. Its first use in a process tidies up after an import that was cut off. */
    @Synchronized
    private fun pack(context: Context): VoicePack =
        pack ?: VoicePack(root(context)).also { it.settle(); pack = it }

    /** Remembers a start of the voice that took the app down with it. */
    @Synchronized
    fun guard(context: Context): StartGuard =
        guard ?: StartGuard(File(root(context), "voice-starting")).excuseHarmlessExit(context).also { guard = it }

    fun status(context: Context): ModelStatus {
        val voice = pack(context)
        val missing = voice.missing()
        return ModelStatus(
            modelReady = missing.isEmpty(),
            modelPath = File(voice.live, VoicePack.MODEL).absolutePath,
            tokensPath = File(voice.live, VoicePack.TOKENS).absolutePath,
            dataDirPath = File(voice.live, VoicePack.DATA_DIR).absolutePath,
            missing = missing,
        )
    }

    /** The voice has started, so an install from before the import marker existed gets one now. */
    fun confirmRuns(context: Context) {
        runCatching { pack(context).adopt() }
    }

    /**
     * Build (or rebuild) sherpa's `voices` file: a byte-for-byte copy of the model's own
     * `voices.bin` — so the total float count still matches what the model demands — with the
     * **last** speaker slot overwritten by our owned H2 embedding. Always regenerates from the
     * pristine original so a previous bad/partial patch never lingers. Returns null if the
     * original voices.bin isn't present yet, or is smaller than one speaker's block (corrupt).
     */
    fun ensureVoicesFile(context: Context): VoicesResult? {
        val dir = pack(context).live
        val original = File(dir, VoicePack.VOICES)
        if (!original.exists()) return null
        val totalBytes = original.length()
        if (totalBytes < BLOCK_BYTES || totalBytes % BLOCK_BYTES != 0L) return null   // corrupt/partial
        val numSpeakers = (totalBytes / BLOCK_BYTES).toInt()
        val h2Sid = numSpeakers - 1

        val patched = File(dir, VoicePack.PATCHED_VOICES)
        return try {
            original.copyTo(patched, overwrite = true)
            val h2Bytes = context.applicationContext.assets.open(H2_ASSET).use { it.readBytes() }
            if (h2Bytes.size.toLong() != BLOCK_BYTES.toLong()) return null   // asset corrupt/wrong size
            RandomAccessFile(patched, "rw").use { raf ->
                raf.seek(h2Sid.toLong() * BLOCK_BYTES)
                raf.write(h2Bytes)
            }
            VoicesResult(patched, h2Sid)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Import a sherpa Kokoro `*.tar.bz2`, dropping the archive's leading directory so files land at a
     * stable path. The present voice stays untouched until the new one is complete; an exception
     * means it isn't, and its message says why.
     */
    fun importModelTarBz2(context: Context, input: InputStream) {
        val intake = pack(context).Intake()
        try {
            BZip2CompressorInputStream(input.buffered(), true).use { unpacked ->
                val tar = TarArchiveInputStream(unpacked)
                var entry = tar.nextEntry
                while (entry != null) {
                    val path = entry.name.removePrefix("./").let { it.substringAfter('/', it) }
                    if (path.isNotEmpty() && !entry.isDirectory && !entry.isSymbolicLink && !entry.isLink) {
                        intake.take(path, entry.size, tar)
                    }
                    entry = tar.nextEntry
                }
                // The archive's checksum stands at its very end, and only reading that far tests it.
                val rest = ByteArray(8192)
                while (unpacked.read(rest) >= 0) Unit
            }
            intake.install()
        } catch (t: Throwable) {
            intake.discard()
            throw t
        }
    }

    /** Terse, for the screen. */
    fun reason(t: Throwable): String = when {
        t.message.orEmpty().contains("ENOSPC") -> "STORAGE FULL"
        t is IOException -> t.message?.uppercase()?.take(80) ?: "ARCHIVE UNREADABLE"
        else -> t.javaClass.simpleName.uppercase()
    }
}
