package com.quantumos.optics

import com.quantumos.optics.capture.CamFaults
import com.quantumos.optics.capture.CamMath
import com.quantumos.optics.capture.CamSettings
import com.quantumos.optics.capture.ExposureReading
import com.quantumos.optics.capture.FilmProfile
import com.quantumos.optics.capture.Fix
import com.quantumos.optics.capture.Imprint
import com.quantumos.optics.capture.JpegCheck
import com.quantumos.optics.capture.PhotoNames
import com.quantumos.optics.capture.Pointing
import com.quantumos.optics.capture.PositionText
import com.quantumos.optics.capture.SpoolLabels
import com.quantumos.optics.ui.camera.DialMode
import com.quantumos.optics.ui.camera.ReticleStyle
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.TimeZone

class CamLogicTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val hongKong = Fix(22.27832, 114.17469, 12f, 31.0, measuredAtMs = 1_000)

    // ---------- Settings ----------

    @Test
    fun settingsSurviveSavingAndLoading() {
        val chosen = CamSettings(
            film = FilmProfile.COL_PORTRA, filmIso = 800, exposureStops = -2, focalLength = 90,
            manualFocus = true, focusDistance = 5.0f, defocusFx = true, fxSubjectDistance = 3.5f,
            fxFromTilt = true, burn = false, stampPosition = false, goodOldTimes = true,
            developDelay = false, doubleExposure = true, telemetryHud = false,
            reticle = ReticleStyle.GRID, bracketAlpha = 0.3f, dial = DialMode.SYS,
        )
        assertEquals(chosen, CamSettings.fromSaved(chosen.toSaved()))
    }

    @Test
    fun nonsenseInStorageFallsBackOneValueAtATime() {
        assertEquals(CamSettings(), CamSettings.fromSaved(emptyMap()))
        val saved = CamSettings.fromSaved(
            mapOf("film" to "KODACHROME", "film_iso" to "0", "focus_distance" to "NaN", "burn" to "false")
        )
        assertEquals(CamSettings(burn = false), saved)
    }

    // ---------- The effect ----------

    @Test
    fun nothingIsBlurredUntilTheEffectIsTurnedOn() {
        val off = CamSettings(focusDistance = 2.0f, fxSubjectDistance = 10.0f, fxFromTilt = true)
        assertFalse(CamSettings().defocusFx)
        assertEquals(0f, CamMath.defocusError(off, pitch = -60f), 0f)
        assertEquals(8f, CamMath.defocusError(off.copy(defocusFx = true, fxFromTilt = false), null), 0.001f)
    }

    @Test
    fun tiltReadsLevelAsFarAndDownAsNear() {
        assertEquals(10.0f, CamMath.tiltDistance(0f), 0.001f)
        assertEquals(0.7f, CamMath.tiltDistance(-60f), 0.001f)
        assertEquals(0.7f, CamMath.tiltDistance(-90f), 0.001f)
    }

    // ---------- Position ----------

    @Test
    fun noFixMeansNoPositionLine() {
        val lines = imprint(fix = null)
        assertTrue(lines.none { it.contains("GPS") || it.contains("35.68") })
        assertEquals(3, lines.size)
    }

    @Test
    fun positionIsPrintedWithItsHemisphereAndAccuracy() {
        assertEquals("GPS: 22.2783N  114.1747E  ±12M", PositionText.line(hongKong))
        assertEquals("33.87S", PositionText.latitude(-33.8688, 1_500f))
        assertEquals("±1.5KM", PositionText.accuracy(1_500f))
    }

    @Test
    fun anOldFixIsNotCurrent() {
        assertTrue(hongKong.isCurrent(1_000 + Fix.MAX_AGE_MS))
        assertFalse(hongKong.isCurrent(1_001 + Fix.MAX_AGE_MS))
    }

    // ---------- Imprint ----------

    private fun imprint(
        fix: Fix? = hongKong,
        exposure: ExposureReading = ExposureReading.of(64, 0.008333, 1.7),
        pointing: Pointing? = Pointing(215.2f, 3.4f, 0f),
        defocused: Boolean = false,
    ) = Imprint.lines(1_766_800_000_000, exposure, CamSettings(), fix, pointing, 5, defocused, utc)

    @Test
    fun imprintPrintsWhatTheCameraReported() {
        assertEquals("ISO 64  1/120  f/1.7  TRI-X 400", imprint()[1])
        assertEquals("HDG: 215° P: 3°  EXP-#05", imprint()[3])
    }

    @Test
    fun imprintLeavesOutWhatNothingMeasured() {
        val lines = imprint(fix = null, exposure = ExposureReading.of(0, 0.0, 0.0), pointing = null)
        assertEquals("TRI-X 400", lines[1])
        assertEquals("EXP-#05", lines[2])
        assertEquals(3, lines.size)
    }

    @Test
    fun theEffectIsLabelledOnThePhoto() {
        assertEquals(Imprint.DEFOCUS_LABEL, imprint(defocused = true).last())
        assertFalse(imprint().contains(Imprint.DEFOCUS_LABEL))
        assertEquals("TRI-X 400 [DBL EXP] [DEFOCUS FX]", SpoolLabels.film(FilmProfile.BW_TRI_X, true, true))
    }

    @Test
    fun longAndShortExposuresAreWrittenAsPhotographersDo() {
        assertEquals("1/500", ExposureReading.of(100, 0.002, 0.0).shutter)
        assertEquals("1.5s", ExposureReading.of(100, 1.5, 0.0).shutter)
        assertFalse(ExposureReading.of(0, 0.0, 1.8).isMeasured)
    }

    @Test
    fun stopsBecomeTheCamerasOwnSteps() {
        assertEquals(6, CamMath.exposureIndex(1, 1f / 6f, -24, 24))
        assertEquals(-4, CamMath.exposureIndex(-2, 0.5f, -4, 4))
        assertEquals(-3, CamMath.exposureIndex(-2, 1f / 3f, -3, 3))
        assertEquals(0, CamMath.exposureIndex(1, 0f, 0, 0))
    }

    // ---------- Direction ----------

    /** Rows east, north, up. Columns the unit's x (right), y (top) and z (out of the screen). */
    private fun matrix(x: FloatArray, y: FloatArray, z: FloatArray) =
        floatArrayOf(x[0], y[0], z[0], x[1], y[1], z[1], x[2], y[2], z[2])

    private val east = floatArrayOf(1f, 0f, 0f)
    private val west = floatArrayOf(-1f, 0f, 0f)
    private val north = floatArrayOf(0f, 1f, 0f)
    private val south = floatArrayOf(0f, -1f, 0f)
    private val up = floatArrayOf(0f, 0f, 1f)
    private val down = floatArrayOf(0f, 0f, -1f)

    private fun check(p: Pointing, heading: Float, pitch: Float, roll: Float) {
        assertEquals(heading, p.heading, 0.1f)
        assertEquals(pitch, p.pitch, 0.1f)
        assertEquals(roll, p.roll, 0.1f)
    }

    @Test
    fun heldUprightTheCameraLooksLevel() {
        check(Pointing.fromMatrix(matrix(east, up, south), 0), 0f, 0f, 0f)      // facing north
        check(Pointing.fromMatrix(matrix(south, up, west), 0), 90f, 0f, 0f)     // facing east
    }

    @Test
    fun heldSidewaysTheScreenIsStillLevel() {
        // Turned a quarter anticlockwise, facing north: the unit's right side is up.
        check(Pointing.fromMatrix(matrix(up, west, south), 1), 0f, 0f, 0f)
        // Turned a quarter clockwise, facing north: the unit's left side is up.
        check(Pointing.fromMatrix(matrix(down, east, south), 3), 0f, 0f, 0f)
        // The same with the screen locked upright reads as a quarter clockwise roll.
        check(Pointing.fromMatrix(matrix(down, east, south), 0), 0f, 0f, 90f)
    }

    @Test
    fun lyingFlatTheTopOfTheScreenGivesTheHeading() {
        check(Pointing.fromMatrix(matrix(south, east, up), 0), 90f, -90f, Pointing.fromMatrix(matrix(south, east, up), 0).roll)
    }

    @Test
    fun compassPointsFollowTheHeading() {
        assertEquals("N", Pointing.compassPoint(359f))
        assertEquals("SW", Pointing.compassPoint(225f))
        assertEquals("000° N", Pointing.headingText(359.8f))
    }

    @Test
    fun photosTurnWithTheUnit() {
        assertEquals(0, CamMath.photoRotation(10))
        assertEquals(3, CamMath.photoRotation(90))
        assertEquals(2, CamMath.photoRotation(180))
        assertEquals(1, CamMath.photoRotation(270))
        assertEquals(0, CamMath.photoRotation(350))
    }

    // ---------- Double exposure ----------

    @Test
    fun theSecondExposureIsCroppedNotStretched() {
        assertArrayEquals(intArrayOf(0, 0, 3000, 4000), CamMath.cropToFill(3000, 4000, 1500, 2000))
        assertArrayEquals(intArrayOf(875, 0, 3125, 3000), CamMath.cropToFill(4000, 3000, 3000, 4000))
    }

    // ---------- Sidereal time ----------

    @Test
    fun siderealTimeMatchesTheAlmanac() {
        // Greenwich at J2000.0, 2000-01-01 12:00 UT: 18h 41m 50s.
        assertEquals(18 * 3600 + 41 * 60 + 50, CamMath.siderealSeconds(946_728_000_000, 0.0))
        assertEquals("18h 41m 50s", CamMath.clockText(67_310))
    }

    // ---------- Files ----------

    @Test
    fun originalAndFilmVersionHaveDifferentNames() {
        val at = 1_766_800_000_123
        assertEquals("blackhole_20251227_014640_123_original", PhotoNames.original(at, zone = utc))
        assertEquals("blackhole_20251227_014640_123_original_de1", PhotoNames.original(at, "de1", utc))
        assertEquals("blackhole_20251227_014640_123_double_portra", PhotoNames.film(at, FilmProfile.COL_PORTRA, true, false, utc))
        assertEquals("blackhole_20251227_014640_123_trix_defocusfx", PhotoNames.film(at, FilmProfile.BW_TRI_X, false, true, utc))
        assertTrue(PhotoNames.isSimulated("file:///data/cache/blackhole_sim_1_0.jpg"))
        assertFalse(PhotoNames.isSimulated("content://media/external/images/media/12"))
    }

    @Test
    fun fixingTwiceDoesNotPileUpTheLabel() {
        assertEquals("TRI-X 400 [FIXED]", SpoolLabels.fixed(SpoolLabels.fixed("TRI-X 400")))
    }

    @Test
    fun aCutOffJpegIsNotWhole() {
        val dir = File(System.getProperty("java.io.tmpdir"), "optics_jpeg_check").apply { mkdirs() }
        val whole = ByteArray(500).also { it[0] = -1; it[1] = 0xD8.toByte(); it[498] = -1; it[499] = 0xD9.toByte() }
        val file = File(dir, "photo.jpg")
        try {
            file.writeBytes(whole)
            assertTrue(JpegCheck.isWhole(file))
            file.writeBytes(whole.copyOf(400))
            assertFalse(JpegCheck.isWhole(file))
            assertFalse(JpegCheck.isWhole(File(dir, "missing.jpg")))
        } finally {
            file.delete()
            dir.delete()
        }
        assertTrue(JpegCheck.same(whole.inputStream(), whole.copyOf().inputStream()))
        assertFalse(JpegCheck.same(whole.inputStream(), whole.copyOf(499).inputStream()))
    }

    @Test
    fun faultsSayWhatHappened() {
        assertTrue(CamFaults.camera(2).contains("ANOTHER APP"))
        assertTrue(CamFaults.capture(1).contains("STORAGE"))
        assertTrue(CamFaults.capture(99).startsWith("EXPOSURE FAILED"))
    }
}
