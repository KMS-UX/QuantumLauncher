package com.quantumos.optics.capture

import com.quantumos.optics.ui.camera.DialMode
import com.quantumos.optics.ui.camera.ReticleStyle

/*
 * Everything the Operator can choose in CAM. Held by OpticsViewModel, so turning the unit keeps it,
 * and written to storage on every change, so leaving CAM keeps it too.
 *
 * No Android here: the reading and writing of the saved form is plain text in and out, and tested.
 */
data class CamSettings(
    val film: FilmProfile = FilmProfile.BW_TRI_X,
    /** Grain only. The sensor's own ISO is the camera's business, and is read back from the photo. */
    val filmIso: Int = 200,
    /** Exposure compensation in whole stops. */
    val exposureStops: Int = 0,
    val focalLength: Int = 50,
    /** False is autofocus, and a tap focuses. True holds the lens at [focusDistance]. */
    val manualFocus: Boolean = false,
    val focusDistance: Float = 2.0f,
    /** The simulated lens blur. An effect, off until the Operator turns it on, and labelled when on. */
    val defocusFx: Boolean = false,
    val fxSubjectDistance: Float = 1.5f,
    val fxFromTilt: Boolean = false,
    val burn: Boolean = true,
    val stampPosition: Boolean = false,
    val goodOldTimes: Boolean = false,
    val developDelay: Boolean = true,
    val doubleExposure: Boolean = false,
    val telemetryHud: Boolean = true,
    val reticle: ReticleStyle = ReticleStyle.CORNERS,
    val bracketAlpha: Float = 1f,
    val dial: DialMode = DialMode.EXP,
) {
    fun toSaved(): Map<String, String> = mapOf(
        "film" to film.name,
        "film_iso" to filmIso.toString(),
        "exposure_stops" to exposureStops.toString(),
        "focal_length" to focalLength.toString(),
        "manual_focus" to manualFocus.toString(),
        "focus_distance" to focusDistance.toString(),
        "defocus_fx" to defocusFx.toString(),
        "fx_subject_distance" to fxSubjectDistance.toString(),
        "fx_from_tilt" to fxFromTilt.toString(),
        "burn" to burn.toString(),
        "stamp_position" to stampPosition.toString(),
        "good_old_times" to goodOldTimes.toString(),
        "develop_delay" to developDelay.toString(),
        "double_exposure" to doubleExposure.toString(),
        "telemetry_hud" to telemetryHud.toString(),
        "reticle" to reticle.name,
        "bracket_alpha" to bracketAlpha.toString(),
        "dial" to dial.name,
    )

    companion object {
        val FILM_ISO = listOf(100, 200, 400, 800)
        val EXPOSURE_STOPS = listOf(1, 0, -1, -2)
        val FOCAL_LENGTHS = listOf(35, 50, 90)
        const val NEAREST_M = 0.7f
        const val INFINITY_M = 10.0f

        /** Any value that is missing or makes no sense falls back to its default, one by one. */
        fun fromSaved(saved: Map<String, String?>): CamSettings {
            val d = CamSettings()
            fun flag(key: String, fallback: Boolean) = saved[key]?.toBooleanStrictOrNull() ?: fallback
            fun oneOf(key: String, allowed: List<Int>, fallback: Int) =
                saved[key]?.toIntOrNull()?.takeIf { it in allowed } ?: fallback
            fun within(key: String, low: Float, high: Float, fallback: Float) =
                saved[key]?.toFloatOrNull()?.takeIf { it in low..high } ?: fallback
            return CamSettings(
                film = FilmProfile.entries.firstOrNull { it.name == saved["film"] } ?: d.film,
                filmIso = oneOf("film_iso", FILM_ISO, d.filmIso),
                exposureStops = oneOf("exposure_stops", EXPOSURE_STOPS, d.exposureStops),
                focalLength = oneOf("focal_length", FOCAL_LENGTHS, d.focalLength),
                manualFocus = flag("manual_focus", d.manualFocus),
                focusDistance = within("focus_distance", NEAREST_M, INFINITY_M, d.focusDistance),
                defocusFx = flag("defocus_fx", d.defocusFx),
                fxSubjectDistance = within("fx_subject_distance", NEAREST_M, INFINITY_M, d.fxSubjectDistance),
                fxFromTilt = flag("fx_from_tilt", d.fxFromTilt),
                burn = flag("burn", d.burn),
                stampPosition = flag("stamp_position", d.stampPosition),
                goodOldTimes = flag("good_old_times", d.goodOldTimes),
                developDelay = flag("develop_delay", d.developDelay),
                doubleExposure = flag("double_exposure", d.doubleExposure),
                telemetryHud = flag("telemetry_hud", d.telemetryHud),
                reticle = ReticleStyle.entries.firstOrNull { it.name == saved["reticle"] } ?: d.reticle,
                bracketAlpha = within("bracket_alpha", 0f, 1f, d.bracketAlpha),
                dial = DialMode.entries.firstOrNull { it.name == saved["dial"] } ?: d.dial,
            )
        }
    }
}
