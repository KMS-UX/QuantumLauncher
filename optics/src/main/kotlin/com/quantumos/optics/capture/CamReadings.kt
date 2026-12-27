package com.quantumos.optics.capture

import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/*
 * What CAM knows about a shot, and how it's put into words. Plain Kotlin, no Android.
 *
 * One rule runs through all of it: a value that wasn't measured is absent. It is never filled in.
 */

// ---------- Position ----------

/** A position the unit measured. [measuredAtMs] is on the clock that counts since boot. */
data class Fix(
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float,
    /** Height above mean sea level, or null when the unit doesn't know it. */
    val altitudeM: Double?,
    val measuredAtMs: Long,
) {
    fun ageMs(nowMs: Long): Long = (nowMs - measuredAtMs).coerceAtLeast(0)

    /** Fresh enough to say "this photo was taken here". */
    fun isCurrent(nowMs: Long): Boolean = ageMs(nowMs) <= MAX_AGE_MS

    fun isForStamp(nowMs: Long): Boolean = ageMs(nowMs) <= MAX_STAMP_AGE_MS

    companion object {
        const val MAX_AGE_MS = 120_000L

        /** For the print on a photo. New fixes come every few seconds, so an older one is from elsewhere. */
        const val MAX_STAMP_AGE_MS = 20_000L
    }
}

object PositionText {
    /** No more decimals than the accuracy supports: four are about 10 m, two about 1 km. */
    private fun decimals(accuracyM: Float): Int = when {
        accuracyM <= 25f -> 4
        accuracyM <= 250f -> 3
        accuracyM <= 2_500f -> 2
        else -> 1
    }

    fun latitude(value: Double, accuracyM: Float): String =
        String.format(Locale.US, "%.${decimals(accuracyM)}f%s", abs(value), if (value < 0) "S" else "N")

    fun longitude(value: Double, accuracyM: Float): String =
        String.format(Locale.US, "%.${decimals(accuracyM)}f%s", abs(value), if (value < 0) "W" else "E")

    fun accuracy(accuracyM: Float): String =
        if (accuracyM < 1_000f) "±${accuracyM.roundToInt().coerceAtLeast(1)}M"
        else String.format(Locale.US, "±%.1fKM", accuracyM / 1_000f)

    fun line(fix: Fix): String =
        "GPS: ${latitude(fix.latitude, fix.accuracyM)}  ${longitude(fix.longitude, fix.accuracyM)}  ${accuracy(fix.accuracyM)}"
}

// ---------- Direction ----------

/**
 * Where the back camera points. Heading in degrees from magnetic north, pitch above the horizon,
 * roll clockwise.
 */
data class Pointing(val heading: Float, val pitch: Float, val roll: Float) {

    companion object {
        /**
         * From Android's 3x3 rotation matrix, whose rows are east, north and up and whose columns are
         * the unit's own x, y and z. [displayRotation] is 0 to 3 quarter turns (Surface.ROTATION_*).
         *
         * `SensorManager.getOrientation` describes the unit's top edge instead, which is at its
         * unstable point whenever the unit is held up like a camera.
         */
        fun fromMatrix(m: FloatArray, displayRotation: Int): Pointing {
            // The camera looks out of the back, along -z.
            val east = -m[2]
            val north = -m[5]
            val up = -m[8]
            // The screen's right and top, in world up terms and as an east/north pair for the top.
            val (rightUp, topUp) = when (displayRotation) {
                1 -> -m[7] to m[6]
                2 -> -m[6] to -m[7]
                3 -> m[7] to -m[6]
                else -> m[6] to m[7]
            }
            val (topEast, topNorth) = when (displayRotation) {
                1 -> m[0] to m[3]
                2 -> -m[1] to -m[4]
                3 -> -m[0] to -m[3]
                else -> m[1] to m[4]
            }
            // Straight down or up, the camera has no compass direction. The top of the screen does.
            val steep = hypot(east, north) < 0.2f
            val sign = if (up < 0) 1f else -1f
            val heading = if (steep) degrees(atan2(sign * topEast, sign * topNorth)) else degrees(atan2(east, north))
            return Pointing(
                heading = (heading + 360f) % 360f,
                pitch = degrees(asin(up.coerceIn(-1f, 1f))),
                roll = degrees(atan2(-rightUp, topUp)),
            )
        }

        private fun degrees(radians: Float): Float = Math.toDegrees(radians.toDouble()).toFloat()

        private val POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

        fun compassPoint(heading: Float): String = POINTS[((heading / 45f).roundToInt() % 8 + 8) % 8]

        fun headingText(heading: Float): String =
            String.format(Locale.US, "%03d° %s", heading.roundToInt() % 360, compassPoint(heading))
    }
}

// ---------- Exposure ----------

/** What the camera wrote into the photo about its own exposure. Blank or 0 where it wrote nothing. */
data class ExposureReading(val iso: Int, val shutter: String, val aperture: String) {
    val isMeasured: Boolean get() = iso > 0 || shutter.isNotEmpty()

    companion object {
        fun of(iso: Int, exposureSeconds: Double, fNumber: Double) = ExposureReading(
            iso = iso.coerceAtLeast(0),
            shutter = when {
                exposureSeconds <= 0.0 -> ""
                exposureSeconds >= 0.3 -> String.format(Locale.US, "%.1fs", exposureSeconds)
                else -> "1/${(1.0 / exposureSeconds).roundToInt()}"
            },
            aperture = if (fNumber > 0.0) String.format(Locale.US, "f/%.1f", fNumber) else "",
        )
    }
}

object CamMath {
    /** Whole stops into the camera's own compensation steps, whose size differs from unit to unit. */
    fun exposureIndex(stops: Int, stepEv: Float, lowest: Int, highest: Int): Int =
        if (stepEv <= 0f) 0 else (stops / stepEv).roundToInt().coerceIn(lowest, highest)

    fun stopsText(stops: Int): String = if (stops > 0) "+$stops EV" else "$stops EV"

    /** The effect's subject distance from the camera's pitch: level is the horizon, 60° down is close. */
    fun tiltDistance(pitch: Float): Float = 0.7f + ((pitch + 60f) / 60f).coerceIn(0f, 1f) * 9.3f

    /** How far out of focus the effect pretends to be. 0, and so no blur at all, while it's off. */
    fun defocusError(settings: CamSettings, pitch: Float?): Float {
        if (!settings.defocusFx) return 0f
        val subject = if (settings.fxFromTilt && pitch != null) tiltDistance(pitch) else settings.fxSubjectDistance
        return abs(settings.focusDistance - subject)
    }

    /** Quarter turns for the photo from how the unit is really held (OrientationEventListener degrees). */
    fun photoRotation(orientationDegrees: Int): Int = when (orientationDegrees) {
        in 45 until 135 -> 3
        in 135 until 225 -> 2
        in 225 until 315 -> 1
        else -> 0
    }

    /** The middle part of a picture that fills another's frame unstretched: left, top, right, bottom. */
    fun cropToFill(width: Int, height: Int, frameWidth: Int, frameHeight: Int): IntArray {
        val wide = width.toLong() * frameHeight > height.toLong() * frameWidth
        val w = if (wide) (height.toLong() * frameWidth / frameHeight).toInt().coerceIn(1, width) else width
        val h = if (wide) height else (width.toLong() * frameHeight / frameWidth).toInt().coerceIn(1, height)
        val left = (width - w) / 2
        val top = (height - h) / 2
        return intArrayOf(left, top, left + w, top + h)
    }

    /** Sidereal time in seconds of the day at a longitude, east positive. Good to about a second. */
    fun siderealSeconds(epochMs: Long, longitude: Double): Int {
        val daysSinceJ2000 = epochMs / 86_400_000.0 + 2_440_587.5 - 2_451_545.0
        val hours = 18.697374558 + 24.06570982441908 * daysSinceJ2000 + longitude / 15.0
        return ((((hours % 24.0) + 24.0) % 24.0) * 3_600.0).toInt() % 86_400
    }

    fun clockText(seconds: Int): String =
        String.format(Locale.US, "%02dh %02dm %02ds", seconds / 3_600, seconds / 60 % 60, seconds % 60)
}

// ---------- Text on the film version ----------

object Imprint {
    const val DEFOCUS_LABEL = "DEFOCUS FX // SIMULATED BLUR"

    /** Only what was measured or chosen. A missing reading leaves its place out. */
    fun lines(
        takenAt: Long,
        exposure: ExposureReading,
        settings: CamSettings,
        fix: Fix?,
        pointing: Pointing?,
        frame: Int,
        defocused: Boolean,
        zone: TimeZone = TimeZone.getDefault(),
    ): List<String> {
        val date = java.text.SimpleDateFormat("yy MM dd  HH:mm", Locale.US).apply { timeZone = zone }.format(Date(takenAt))
        val shot = listOfNotNull(
            exposure.iso.takeIf { it > 0 }?.let { "ISO $it" },
            exposure.shutter.ifEmpty { null },
            exposure.aperture.ifEmpty { null },
            settings.film.label,
        ).joinToString("  ")
        val aim = pointing?.let {
            "HDG: ${it.heading.roundToInt() % 360}° P: ${it.pitch.roundToInt()}°  "
        }.orEmpty()
        return listOfNotNull(
            date,
            shot,
            fix?.let { PositionText.line(it) },
            aim + "EXP-#" + String.format(Locale.US, "%02d", frame),
            DEFOCUS_LABEL.takeIf { defocused },
        )
    }
}

// ---------- Files ----------

object PhotoNames {
    const val PREFIX = "blackhole_"

    private fun stamp(at: Long, zone: TimeZone): String =
        java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).apply { timeZone = zone }.format(Date(at))

    fun original(takenAt: Long, role: String = "", zone: TimeZone = TimeZone.getDefault()): String =
        "$PREFIX${stamp(takenAt, zone)}_original" + if (role.isEmpty()) "" else "_$role"

    fun film(
        takenAt: Long, film: FilmProfile, double: Boolean, defocused: Boolean, zone: TimeZone = TimeZone.getDefault(),
    ): String =
        "$PREFIX${stamp(takenAt, zone)}_" + (if (double) "double_" else "") + when (film) {
            FilmProfile.BW_TRI_X -> "trix"
            FilmProfile.COL_PORTRA -> "portra"
        } + (if (defocused) "_defocusfx" else "")

    fun fixed(takenAt: Long, zone: TimeZone = TimeZone.getDefault()): String = "$PREFIX${stamp(takenAt, zone)}_fixed"

    /** Earlier versions drew a landscape when there was no camera, and filed it as an exposure. */
    fun isSimulated(uri: String): Boolean = uri.contains("blackhole_sim_")
}

object SpoolLabels {
    /** The untouched photo: before the film version exists, or because it couldn't be made. */
    const val ORIGINAL = "ORIGINAL"
    private const val FIXED = " [FIXED]"

    fun film(film: FilmProfile, double: Boolean, defocused: Boolean): String =
        film.label + (if (double) " [DBL EXP]" else "") + (if (defocused) " [DEFOCUS FX]" else "")

    fun fixed(label: String): String = if (label.endsWith(FIXED)) label else label + FIXED
}

object JpegCheck {
    /** Starts and ends as a JPEG does. Holds for files Android's encoder wrote in full. */
    fun isWhole(file: java.io.File): Boolean = runCatching {
        java.io.RandomAccessFile(file, "r").use {
            if (it.length() < 100) return@use false
            val head = it.readUnsignedShort()
            it.seek(it.length() - 2)
            head == 0xFFD8 && it.readUnsignedShort() == 0xFFD9
        }
    }.getOrDefault(false)

    /** True when both hold the same bytes to the end. */
    fun same(a: java.io.InputStream, b: java.io.InputStream): Boolean {
        val left = ByteArray(1 shl 16)
        val right = ByteArray(1 shl 16)
        while (true) {
            val n = a.readNBytes(left, 0, left.size)
            val m = b.readNBytes(right, 0, right.size)
            if (n != m) return false
            if (n == 0) return true
            for (i in 0 until n) if (left[i] != right[i]) return false
        }
    }
}

// ---------- Faults ----------

object CamFaults {
    /** Numbers from CameraX's CameraState errors. */
    fun camera(code: Int): String = when (code) {
        1, 2 -> "CAMERA IS IN USE BY ANOTHER APP"
        5 -> "CAMERA IS SWITCHED OFF BY THIS UNIT'S POLICY"
        7 -> "CAMERA IS BLOCKED BY DO NOT DISTURB"
        else -> "CAMERA DID NOT START"
    }

    /** Numbers from CameraX's ImageCaptureException. */
    fun capture(code: Int): String = when (code) {
        1 -> "EXPOSURE FAILED // STORAGE REFUSED IT"
        3 -> "EXPOSURE FAILED // CAMERA CLOSED"
        else -> "EXPOSURE FAILED // OPERATOR, TRY AGAIN"
    }
}
