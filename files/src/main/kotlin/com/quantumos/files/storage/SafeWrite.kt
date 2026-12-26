package com.quantumos.files.storage

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Replaces a file in one step: the old version stays until the new one is safely on storage. */
object SafeWrite {

    private const val SUFFIX = ".saving"

    fun isUnfinished(name: String) = name.startsWith(".") && name.endsWith(SUFFIX)

    /** Short whatever the name is, because a file name has a limit of its own. */
    fun unfinished(target: File) = File(target.parentFile, ".${Integer.toHexString(target.name.hashCode())}$SUFFIX")

    fun replace(target: File, bytes: ByteArray): Boolean {
        val fresh = unfinished(target)
        return runCatching {
            FileOutputStream(fresh).use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(
                fresh.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
            true
        }.getOrElse {
            fresh.delete()
            false
        }
    }
}
