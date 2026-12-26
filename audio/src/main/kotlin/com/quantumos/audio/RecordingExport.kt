package com.quantumos.audio

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File

/*
 * Copies recordings out of the app, into the phone's own Recordings/QuantumOS folder.
 *
 * Android erases everything inside an app when it's uninstalled, and that was the only place these
 * files existed. A copy in the shared folder stays, and any player or cable can reach it. Other apps
 * with access to sound files can read it too, so it happens only when the Operator asks.
 */
object RecordingExport {

    val FOLDER = "${Environment.DIRECTORY_RECORDINGS}/QuantumOS/"

    data class Result(val copied: Int, val already: Int, val failed: Int)

    fun copyAll(context: Context, files: List<File>): Result {
        val there = alreadyThere(context)
        var copied = 0
        var already = 0
        var failed = 0
        for (file in files) {
            when {
                there[RecordingFiles.exportName(file.name)] == file.length() -> already++
                copy(context, file) -> copied++
                else -> failed++
            }
        }
        return Result(copied, already, failed)
    }

    private val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** Name and size of the copies this app has made. */
    private fun alreadyThere(context: Context): Map<String, Long> = runCatching {
        val found = HashMap<String, Long>()
        context.contentResolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(FOLDER), null
        )?.use { while (it.moveToNext()) found[it.getString(0)] = it.getLong(1) }
        found
    }.getOrDefault(emptyMap())

    private fun copy(context: Context, file: File): Boolean {
        val name = RecordingFiles.exportName(file.name)
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.').lowercase())
        val row = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, type?.takeIf { it.startsWith("audio/") } ?: "audio/aac")
            put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = runCatching { resolver.insert(collection, row) }.getOrNull() ?: return false
        val whole = runCatching {
            val written = resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            check(written == file.length())
            val shown = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            check(resolver.update(uri, shown, null, null) == 1)
        }.isSuccess
        // Half a copy must never look like a copy.
        if (!whole) runCatching { resolver.delete(uri, null, null) }
        return whole
    }
}
