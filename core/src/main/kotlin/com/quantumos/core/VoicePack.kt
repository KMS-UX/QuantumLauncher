package com.quantumos.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * QUARK's voice model on disk: one folder that is either whole or not there.
 *
 * An import goes to a folder of its own. Only when every file of the archive has arrived in its full
 * size does it get its marker, and only then does it take the live folder's place, by renaming. So a
 * stopped import leaves the old voice as it was. [settle] finishes or clears whatever a crash left.
 */
class VoicePack(private val root: File) {

    val live = File(root, "kokoro")
    private val incoming = File(root, "kokoro.incoming")
    private val previous = File(root, "kokoro.previous")

    /** Call once per process, before anything else and never during an import. */
    fun settle() {
        if (File(incoming, MARKER).exists() && missing(incoming).isEmpty()) swap()
        if (!live.exists() && previous.exists()) previous.renameTo(live)
        if (live.exists()) previous.deleteRecursively()
        incoming.deleteRecursively()
    }

    /** What keeps this voice from starting; empty means it's whole. */
    fun missing(dir: File = live): List<String> {
        val listed = manifest(dir)?.filter { (path, size) -> File(dir, path).length() != size }?.keys.orEmpty()
        return (foundations(dir) + listed).distinct()
    }

    fun hasMarker(): Boolean = manifest(live) != null

    /** Gives an install from before the marker existed its own, once it has proved that it runs. */
    fun adopt() {
        if (hasMarker() || foundations(live).isNotEmpty()) return
        val files = live.walkTopDown().filter { it.isFile && it.name != MARKER && it.name != PATCHED_VOICES }
        writeManifest(live, files.associate { it.relativeTo(live).invariantSeparatorsPath to it.length() })
    }

    /** One import. Any exception means it failed; the live voice is untouched until [install]. */
    inner class Intake {
        private val taken = LinkedHashMap<String, Long>()

        init {
            incoming.deleteRecursively()
            if (!incoming.mkdirs()) throw IOException("NO ROOM FOR THE VOICE")
        }

        /** [declared] is the size the archive gives for this file. */
        fun take(path: String, declared: Long, from: InputStream) {
            val target = File(incoming, path)
            if (!target.canonicalPath.startsWith(incoming.canonicalPath + File.separator)) {
                throw IOException("ARCHIVE POINTS OUTSIDE ITS FOLDER")
            }
            target.parentFile?.mkdirs()
            FileOutputStream(target).use { out ->
                from.copyTo(out)
                out.fd.sync()
            }
            if (target.length() != declared) throw IOException("ARCHIVE CUT SHORT AT $path")
            taken[path] = declared
        }

        /** Checks everything against the archive's own list, then puts it in place of the old voice. */
        fun install() {
            val gone = taken.filter { (path, size) -> File(incoming, path).length() != size }.keys
            val problems = (foundations(incoming) + gone).distinct()
            if (problems.isNotEmpty()) throw IOException("INCOMPLETE // " + problems.take(4).joinToString(" "))
            writeManifest(incoming, taken)
            if (!swap()) throw IOException("COULD NOT SWITCH VOICES")
        }

        fun discard() {
            incoming.deleteRecursively()
        }
    }

    private fun swap(): Boolean {
        previous.deleteRecursively()
        if (live.exists() && !live.renameTo(previous)) return false
        if (!incoming.renameTo(live)) {
            previous.renameTo(live)
            return false
        }
        previous.deleteRecursively()
        return true
    }

    /**
     * The files the engine can't do without, and whether they can be real. It has to be cheap and to
     * hold for installs without a marker, so it reads structure, not content.
     */
    private fun foundations(dir: File): List<String> = buildList {
        val model = File(dir, MODEL)
        if (!model.isFile) add(MODEL) else if (!isWholeOnnx(model)) add("$MODEL (CUT SHORT)")
        if (File(dir, TOKENS).length() == 0L) add(TOKENS)
        val voices = File(dir, VOICES).length()
        if (voices == 0L || voices % VOICE_BLOCK_BYTES != 0L) add(VOICES)
        DATA_FILES.forEach { if (File(dir, "$DATA_DIR/$it").length() == 0L) add("$DATA_DIR/$it") }
    }

    private fun writeManifest(dir: File, files: Map<String, Long>) {
        val text = files.entries.joinToString("\n") { (path, size) -> "$size\t$path" } + "\n$END ${files.size}\n"
        FileOutputStream(File(dir, MARKER)).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
    }

    /** Null when there's no marker, or only half of one. */
    private fun manifest(dir: File): Map<String, Long>? = runCatching {
        val lines = File(dir, MARKER).readLines()
        val files = lines.dropLast(1).associate { it.substringAfter('\t') to it.substringBefore('\t').toLong() }
        files.takeIf { lines.last() == "$END ${files.size}" }
    }.getOrNull()

    companion object {
        const val MODEL = "model.onnx"
        const val TOKENS = "tokens.txt"
        const val VOICES = "voices.bin"
        const val DATA_DIR = "espeak-ng-data"
        const val PATCHED_VOICES = "voices-quark-h2.bin"
        const val VOICE_BLOCK_BYTES = 510 * 256 * 4   // one speaker's float32 block

        private const val MARKER = "import-complete.txt"
        private const val END = "COMPLETE"

        // The first four are what sherpa-onnx itself insists on. Without the last, English fails.
        private val DATA_FILES = listOf("phontab", "phonindex", "phondata", "intonations", "en_dict")

        /**
         * An .onnx file is one protobuf message: fields with lengths, end to end. In a cut file the
         * graph's length points past the end, which shows without reading 300 MB.
         */
        internal fun isWholeOnnx(file: File): Boolean = runCatching {
            RandomAccessFile(file, "r").use { f ->
                val end = f.length()
                fun varint(): Long {
                    var value = 0L
                    var shift = 0
                    while (shift < 64) {
                        val byte = f.readUnsignedByte()
                        value = value or ((byte and 0x7F).toLong() shl shift)
                        if (byte and 0x80 == 0) return value
                        shift += 7
                    }
                    throw IOException("not a varint")
                }
                var hasGraph = false
                while (f.filePointer < end) {
                    val tag = varint()
                    val length = when ((tag and 7).toInt()) {
                        0 -> { varint(); 0L }
                        1 -> 8L
                        2 -> varint()
                        5 -> 4L
                        else -> return@use false
                    }
                    if (length < 0 || length > end - f.filePointer) return@use false
                    if (tag ushr 3 == 7L && length > 0) hasGraph = true
                    f.seek(f.filePointer + length)
                }
                hasGraph
            }
        }.getOrDefault(false)
    }
}
