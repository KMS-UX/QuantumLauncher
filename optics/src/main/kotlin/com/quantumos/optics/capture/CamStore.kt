package com.quantumos.optics.capture

import android.content.Context
import android.net.Uri

/*
 * CAM's memory between visits: the Operator's choices, a first exposure waiting for its second, and
 * the next frame number. Plain SharedPreferences, like the rest of the field unit.
 */
class CamStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("optics_settings", Context.MODE_PRIVATE)

    fun load(): CamSettings =
        CamSettings.fromSaved(prefs.all.mapValues { it.value as? String })

    fun save(settings: CamSettings) {
        prefs.edit().apply { for ((key, value) in settings.toSaved()) putString(key, value) }.apply()
    }

    var firstExposure: Uri?
        get() = (prefs.all[KEY_FIRST] as? String)?.let { Uri.parse(it) }
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_FIRST) else putString(KEY_FIRST, value.toString()) }.apply()
        }

    /** The number the next frame gets. It carries on after CLEAR SPOOL, so no number is used twice. */
    @Synchronized
    fun nextFrame(highestInSpool: Int): Int =
        maxOf((prefs.all[KEY_FRAME] as? Int) ?: 1, highestInSpool + 1)

    @Synchronized
    fun takeFrame(highestInSpool: Int): Int {
        val frame = nextFrame(highestInSpool)
        prefs.edit().putInt(KEY_FRAME, frame + 1).apply()
        return frame
    }

    private companion object {
        const val KEY_FIRST = "first_exposure"
        const val KEY_FRAME = "next_frame"
    }
}
