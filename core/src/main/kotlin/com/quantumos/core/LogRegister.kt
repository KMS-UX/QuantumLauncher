package com.quantumos.core

/*
 * The LOG channel's register — reading the structure that was always in the log lines.
 *
 * WHY THIS IS A PARSER AND NOT A SCHEMA CHANGE. `QuantumStateEngine.systemLogs` is a
 * `List<String>`, and every line it emits already has a shape: `[<epoch millis>] SUBSYSTEM: text`.
 * That structure has been there since M2 and NOTHING has ever read it — the LOG channel stripped
 * the timestamp off with `substringAfter("] ")` and threw it away, then rendered the rest as one
 * flat string. A field log with no times in it is a much weaker instrument than one with them, and
 * the times were being computed and discarded.
 *
 * Changing the engine to emit a typed record would be the tidier design and a wider blast radius:
 * every `logEvent` call site in the OS, plus the two modules that write into it. Parsing what is
 * already emitted gets the same readout with no risk to the thing under test, and it is testable in
 * isolation, which the render-time string surgery never was.
 *
 * NO SEVERITY IS INVENTED. There is a real temptation to guess a level from the wording -- treat
 * anything containing "FAIL" as an error, and so on. That would be a confident-looking readout built
 * on keyword matching, and this project has now twice been bitten by a display that stated more than
 * the data supported. The SUBSYSTEM tag is real; a severity is not, so there isn't one.
 */

/** One parsed line of the system log. */
data class LogRecord(
    /** Epoch millis, or null when the line carried no parseable stamp. */
    val timeMs: Long?,
    /** The emitting subsystem (`SYSTEM`, `ENV`, `CONFIG`, `QUARK`, …), or null when untagged. */
    val subsystem: String?,
    /** The message with the stamp and tag removed. Never blank if the raw line was not. */
    val message: String,
    /** The line exactly as the engine emitted it. */
    val raw: String,
)

object LogRegister {

    /**
     * Parse one raw line.
     *
     * Every field is optional because the log is written by hand at ~40 call sites across the OS and
     * a line that does not match the convention must still be shown. Losing a log entry because it
     * was formatted unusually would be the worst possible failure for a diagnostic surface.
     */
    fun parse(raw: String): LogRecord {
        var rest = raw
        var timeMs: Long? = null

        if (rest.startsWith("[")) {
            val close = rest.indexOf(']')
            if (close > 0) {
                timeMs = rest.substring(1, close).trim().toLongOrNull()
                // Only consume the bracket when it really held a stamp; a line that opens with
                // "[INTERCEPT] ..." keeps its own text rather than losing the first word.
                if (timeMs != null) rest = rest.substring(close + 1).trimStart()
            }
        }

        val colon = rest.indexOf(':')
        val subsystem = if (colon > 0) {
            val candidate = rest.substring(0, colon)
            // A tag, not a sentence: upper-case, short, and no spaces. This is what keeps
            // "QUARK: online" apart from "Transmission uplinked on COMMAND: hello", whose colon
            // arrives in the middle of prose.
            if (candidate.length <= MAX_TAG_LENGTH &&
                candidate.isNotEmpty() &&
                candidate.none { it.isWhitespace() } &&
                candidate.none { it.isLowerCase() }
            ) candidate else null
        } else null

        if (subsystem != null) rest = rest.substring(colon + 1).trimStart()

        return LogRecord(timeMs = timeMs, subsystem = subsystem, message = rest, raw = raw)
    }

    fun parseAll(rawLines: List<String>): List<LogRecord> = rawLines.map(::parse)

    /**
     * The subsystems actually present, in the order they first appear.
     *
     * Derived from the log rather than from a fixed list: modules come and go, and a filter offering
     * a subsystem that has never emitted anything is a control that does nothing. Untagged lines are
     * not a subsystem and are never filtered out — see [matches].
     */
    fun subsystemsIn(records: List<LogRecord>): List<String> =
        records.mapNotNull { it.subsystem }.distinct()

    /**
     * Whether a record passes the given filter. A null [subsystem] filter means everything.
     *
     * An UNTAGGED line always passes. It has no subsystem to match, and hiding it would mean a
     * filter could silently conceal exactly the irregular line most likely to matter.
     */
    fun matches(record: LogRecord, subsystem: String?): Boolean =
        subsystem == null || record.subsystem == null || record.subsystem == subsystem

    /** Clock time for a stamp, as `HH:MM:SS`. Null in, null out — never a fabricated time. */
    fun clock(timeMs: Long?): String? {
        if (timeMs == null) return null
        val totalSeconds = timeMs / 1000
        val h = (totalSeconds / 3600) % 24
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return String.format(java.util.Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    /** Longest string still treated as a subsystem tag rather than as prose before a colon. */
    const val MAX_TAG_LENGTH = 12
}
