package com.quantumos.quarkbrain

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import com.quantumos.core.StartGuard

/**
 * Lets go of a [StartGuard] when Android says that the app ended for a reason of its own: an update, a
 * force stop, a permission taken away. The start that was under way then did nothing wrong.
 *
 * Only a stated harmless reason counts. A crash, a kill for memory, or no record at all keeps it held.
 */
fun StartGuard.excuseHarmlessExit(context: Context): StartGuard {
    val began = leftAtMs ?: return this
    if (!held) return this
    runCatching {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val end = manager.getHistoricalProcessExitReasons(null, 0, 8)
            .filter { it.processName == context.packageName && it.timestamp >= began - 1_000 }
            .minByOrNull { it.timestamp }
        if (end != null && end.reason in HARMLESS) release()
    }
    return this
}

/** 15 and 16 are REASON_PACKAGE_STATE_CHANGE and REASON_PACKAGE_UPDATED, named only from Android 14 on. */
private val HARMLESS = setOf(
    ApplicationExitInfo.REASON_USER_REQUESTED,
    ApplicationExitInfo.REASON_USER_STOPPED,
    ApplicationExitInfo.REASON_PERMISSION_CHANGE,
    15, 16,
)
