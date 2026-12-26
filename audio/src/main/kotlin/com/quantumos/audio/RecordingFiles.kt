package com.quantumos.audio

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** How recordings are named and what each storage level allows. Plain logic, so it can be tested. */
object RecordingFiles {

    /*
     * Recordings are AAC frames with no index to write at the end (ADTS, `.aac`). The old `.mp4`
     * files got theirs only at stop(), so a crash, a flat battery or a back swipe lost the whole
     * recording. Here a cut costs the last moment at most.
     */
    const val EXTENSION = "aac"

    /** Refuse to start below this, and stop and save below the second. */
    const val MIN_FREE_TO_START = 50L * 1024 * 1024
    const val MIN_FREE_TO_CONTINUE = 20L * 1024 * 1024

    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")

    /** Named by time, never by counting: a counted name can already belong to another recording. */
    fun newName(epochMs: Long, zone: ZoneId, taken: Set<String>): String {
        val base = "field_log_" + stamp.format(Instant.ofEpochMilli(epochMs).atZone(zone))
        return free("$base.$EXTENSION", taken)
    }

    /** [name], or the first "name-2", "name-3" that isn't taken. */
    fun free(name: String, taken: Set<String>): String {
        if (name !in taken) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        return generateSequence(2) { it + 1 }
            .map { name.substring(0, dot) + "-$it" + name.substring(dot) }
            .first { it !in taken }
    }

    /** A sound-only `.mp4` counts as a video outside this app, so its copy is named `.m4a`. */
    fun exportName(name: String): String =
        if (name.endsWith(".mp4", ignoreCase = true)) name.dropLast(4) + ".m4a" else name

    /** A name handed over by another app, without anything that could point to another folder. */
    fun safeName(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\').trim().trimStart('.').ifBlank { "import" }
}
