package com.quantumos.comms

import android.content.Context
import java.io.File
import java.util.concurrent.Executors

/**
 * The app's one [MessageLog].
 *
 * Its folder is one that Android's cloud backup leaves alone. These are other people's words too,
 * and nobody here has agreed to send them anywhere.
 */
object MessageLogRuntime {

    @Volatile private var shared: MessageLog? = null

    fun of(context: Context): MessageLog = shared ?: synchronized(this) {
        shared ?: MessageLog(
            MessageStore(File(context.applicationContext.noBackupFilesDir, "comms")),
            Executors.newSingleThreadExecutor(),
        ).also { shared = it }
    }
}
