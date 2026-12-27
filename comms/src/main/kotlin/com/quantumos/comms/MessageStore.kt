package com.quantumos.comms

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32

/** The saved form of the log: one line for each message, each with its own checksum. */
object LogCodec {

    private const val HEADER = "QOS-COMMS-LOG 1"
    private const val FIELDS = 12

    data class Decoded(val entries: List<LogEntry>, val damaged: Boolean)

    fun encode(entries: List<LogEntry>): ByteArray = buildString {
        append(HEADER).append('\n')
        entries.forEach { e ->
            val body = listOf(
                e.id.toString(),
                e.timeMs.toString(),
                if (e.outgoing) "O" else "I",
                e.from,
                e.to,
                e.thread.orEmpty(),
                e.delivery?.status?.name.orEmpty(),
                (e.delivery?.units ?: 0).toString(),
                (e.delivery?.listeners ?: 0).toString(),
                (e.delivery?.missed ?: 0).toString(),
                e.delivery?.reason.orEmpty(),
                e.text,
            ).joinToString("\t") { escape(it) }
            append(checksum(body)).append('\t').append(body).append('\n')
        }
    }.toByteArray(Charsets.UTF_8)

    /** Every line that can still be read. One bad line costs that line and no other. */
    fun decode(bytes: ByteArray): Decoded {
        val lines = String(bytes, Charsets.UTF_8).split('\n').filter { it.isNotEmpty() }
        val sound = lines.firstOrNull() == HEADER
        val read = lines.filterIndexed { i, line -> i > 0 || line != HEADER }.map { line(it) }
        return Decoded(read.filterNotNull(), damaged = !sound || null in read)
    }

    private fun line(line: String): LogEntry? {
        val body = line.substringAfter('\t', "")
        if (line.substringBefore('\t') != checksum(body)) return null
        val f = body.split('\t').map { unescape(it) }
        if (f.size != FIELDS) return null
        val status = if (f[6].isEmpty()) null else SendStatus.entries.firstOrNull { it.name == f[6] } ?: return null
        return LogEntry(
            id = f[0].toLongOrNull() ?: return null,
            timeMs = f[1].toLongOrNull() ?: return null,
            from = f[3],
            to = f[4],
            text = f[11],
            outgoing = f[2] == "O",
            thread = f[5].ifEmpty { null },
            delivery = status?.let {
                Delivery(it, f[7].toIntOrNull() ?: 0, f[8].toIntOrNull() ?: 0, f[9].toIntOrNull() ?: 0, f[10])
            },
        )
    }

    private fun checksum(body: String): String =
        CRC32().apply { update(body.toByteArray(Charsets.UTF_8)) }.value.toString(16).padStart(8, '0')

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unescape(s: String): String {
        if ('\\' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val next = s.getOrNull(i + 1)
            if (s[i] == '\\' && next != null) {
                out.append(when (next) { 't' -> '\t'; 'n' -> '\n'; 'r' -> '\r'; else -> next })
                i += 2
            } else {
                out.append(s[i])
                i += 1
            }
        }
        return out.toString()
    }
}

/**
 * The log's file in [dir].
 *
 * The old version stays until the new one is safely on storage. A file that can't be fully read is
 * copied aside before anything is written over it.
 */
class MessageStore(private val dir: File) {

    data class Loaded(val entries: List<LogEntry>, val damaged: Boolean)

    private val file = File(dir, "messages.log")
    private val fresh = File(dir, "messages.log.saving")
    private val damagedCopies = (1..3).map { File(dir, "messages.damaged-$it.log") }

    /** The file on storage holds something this app couldn't read, and no copy of it was made yet. */
    private var unread = false

    fun load(): Loaded {
        // Only a first save that was cut short leaves the new file without an old one.
        val source = listOf(file, fresh).firstOrNull { it.exists() } ?: return Loaded(emptyList(), damaged = false)
        val decoded = runCatching { LogCodec.decode(source.readBytes()) }.getOrNull()
        unread = source == file && (decoded == null || decoded.damaged)
        return Loaded(decoded?.entries.orEmpty(), damaged = unread)
    }

    fun save(entries: List<LogEntry>): Boolean = runCatching {
        dir.mkdirs()
        if (unread) {
            val copy = damagedCopies.firstOrNull { !it.exists() } ?: damagedCopies.last()
            Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING)
            unread = false
        }
        FileOutputStream(fresh).use {
            it.write(LogCodec.encode(entries))
            it.fd.sync()
        }
        Files.move(
            fresh.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
        )
        true
    }.getOrDefault(false)

    /** Erases the log and every copy of it. True once none is left. */
    fun clear(): Boolean {
        val all = damagedCopies + fresh + file
        all.forEach { it.delete() }
        unread = false
        return all.none { it.exists() }
    }
}
