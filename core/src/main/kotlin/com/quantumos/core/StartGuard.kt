package com.quantumos.core

import java.io.File
import java.io.FileOutputStream

/**
 * Remembers across a crash that something dangerous was being started.
 *
 * QUARK's voice and brain are native code. When they fail they can end the whole app at once, with
 * nothing to catch, and this app is the Home screen, so Android starts it again straight away. The
 * flag is on disk before the start and gone after it; still there at the next launch means the last
 * start never came back.
 */
class StartGuard(private val flag: File) {

    private var open = 0

    /** When the start that never came back began, or null when there is none. */
    val leftAtMs: Long? = flag.takeIf { it.exists() }?.lastModified()

    /** The last start didn't finish, and it may have ended the app. Nothing starts by itself until [release]. */
    @Volatile
    var held: Boolean = flag.exists()
        private set

    /** False when it's held, or when the flag can't be written: an unguarded start is no start. */
    @Synchronized
    fun arm(): Boolean {
        if (held) return false
        if (open == 0 && !write()) return false
        open++
        return true
    }

    /** The start came back, working or not. Starts can overlap, so the last one out clears it. */
    @Synchronized
    fun done() {
        if (open > 0 && --open == 0) flag.delete()
    }

    /** The Operator says: try again. */
    @Synchronized
    fun release() {
        held = false
        if (open == 0) flag.delete()
    }

    private fun write(): Boolean = runCatching {
        flag.parentFile?.mkdirs()
        FileOutputStream(flag).use {
            it.write("starting".toByteArray())
            it.fd.sync()
        }
    }.isSuccess
}
