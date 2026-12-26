package com.quantumos.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * SGP4 fails SILENTLY when it is wrong — it returns a plausible-looking vector, and a pass time that
 * is twenty minutes out looks exactly like one that is right. So these tests check PHYSICS rather
 * than trusting the arithmetic: altitude band, orbital period, speed, and continuity. A transcription
 * error in any of the ~40 constants shows up as one of these going out of range.
 *
 * This is the same discipline the avatar track landed on with the mesh topology check — verify the
 * property that matters, not the intermediate the code happens to produce.
 */
class OrbitalTest {

    // A real ISS TLE. Used for shape/physics only, never for an absolute position assertion, since
    // the expected value would itself have to come from an implementation.
    private val iss = Tle(
        "ISS (ZARYA)",
        "1 25544U 98067A   24001.50000000  .00016717  00000-0  30777-3 0  9993",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.49309239 33333",
    )

    private val noaa = Tle(
        "NOAA 19",
        "1 33591U 09005A   24001.50000000  .00000151  00000-0  10270-3 0  9995",
        "2 33591  99.1500 320.0000 0014000  90.0000 270.0000 14.12500000 77777",
    )

    // ---------------------------------------------------------------- TLE parsing

    @Test
    fun `tle fields decode`() {
        assertEquals(25544, iss.catalogNumber)
        assertEquals(2024, iss.epochYear)
        assertEquals(51.6416, iss.inclinationDeg, 1e-4)
        assertEquals(0.0006703, iss.eccentricity, 1e-7)
        assertEquals(15.49309239, iss.meanMotion, 1e-6)
    }

    @Test
    fun `implied-exponent bstar decodes`() {
        // " 30777-3" is 0.30777e-3. Getting this wrong is a classic silent TLE bug: drag goes
        // three orders out and the orbit decays visibly over a day of propagation.
        assertEquals(0.30777e-3, Tle.decodeExponential(" 30777-3"), 1e-12)
        assertEquals(-0.12345e-4, Tle.decodeExponential("-12345-4"), 1e-12)
        assertEquals(0.0, Tle.decodeExponential("        "), 1e-12)
    }

    @Test
    fun `a tle listing parses and skips malformed groups`() {
        val text = """
            ISS (ZARYA)
            ${iss.line1}
            ${iss.line2}
            GARBAGE ENTRY
            not a line one
            NOAA 19
            ${noaa.line1}
            ${noaa.line2}
        """.trimIndent()
        val parsed = Tle.parseList(text)
        // One bad entry in a feed must not cost the Operator the rest of it.
        assertTrue(parsed.any { it.catalogNumber == 25544 })
        assertTrue(parsed.any { it.catalogNumber == 33591 })
    }

    // ---------------------------------------------------------------- physics

    @Test
    fun `iss period matches its mean motion`() {
        assertEquals(1440.0 / 15.49309239, iss.periodMinutes, 1e-6)
        assertTrue(iss.periodMinutes in 92.0..93.5, "ISS period ${iss.periodMinutes}")
    }

    @Test
    fun `iss stays in low earth orbit throughout a full revolution`() {
        // The single most valuable check here. A transcription error in the J2 or drag constants
        // shows up immediately as an altitude that drifts, spikes, or goes negative.
        var minAlt = Double.MAX_VALUE
        var maxAlt = -Double.MAX_VALUE
        var m = 0.0
        while (m <= 95.0) {
            val p = Sgp4.propagate(iss, m)
            assertNotNull(p, "propagation failed at $m min")
            val alt = p.magnitude - 6378.135
            minAlt = minOf(minAlt, alt)
            maxAlt = maxOf(maxAlt, alt)
            m += 1.0
        }
        assertTrue(minAlt > 350.0, "min altitude $minAlt km is too low for the ISS")
        assertTrue(maxAlt < 480.0, "max altitude $maxAlt km is too high for the ISS")
    }

    @Test
    fun `orbital speed is physically right for the altitude`() {
        // ~7.66 km/s at ISS altitude. Derived from successive positions, so it also catches a
        // propagator that is internally consistent but running at the wrong rate.
        val a = Sgp4.propagate(iss, 0.0)!!
        val b = Sgp4.propagate(iss, 1.0)!!
        val dx = b.x - a.x; val dy = b.y - a.y; val dz = b.z - a.z
        val kmPerSec = Math.sqrt(dx * dx + dy * dy + dz * dz) / 60.0
        assertTrue(kmPerSec in 7.0..8.2, "orbital speed $kmPerSec km/s is not LEO")
    }

    @Test
    fun `the orbit closes after one period`() {
        // After one full revolution the satellite should be near where it started. Not exact --
        // nodal regression and drag both move it -- but a propagator with a bad angular term will
        // be thousands of km out rather than tens.
        val start = Sgp4.propagate(iss, 0.0)!!
        val after = Sgp4.propagate(iss, iss.periodMinutes)!!
        val sep = Math.sqrt(
            (after.x - start.x).let { it * it } +
                (after.y - start.y).let { it * it } +
                (after.z - start.z).let { it * it }
        )
        assertTrue(sep < 600.0, "orbit did not close: $sep km apart after one period")
    }

    @Test
    fun `position is continuous - no jumps between adjacent samples`() {
        var prev = Sgp4.propagate(iss, 0.0)!!
        var m = 0.5
        while (m <= 40.0) {
            val cur = Sgp4.propagate(iss, m)!!
            val d = Math.sqrt(
                (cur.x - prev.x).let { it * it } +
                    (cur.y - prev.y).let { it * it } +
                    (cur.z - prev.z).let { it * it }
            )
            // Half a minute at ~7.7 km/s is ~230 km. Anything far beyond that is a solver that
            // failed to converge and jumped.
            assertTrue(d < 400.0, "discontinuity of $d km at $m min")
            prev = cur
            m += 0.5
        }
    }

    @Test
    fun `a sun-synchronous weather bird propagates in its own altitude band`() {
        val p = Sgp4.propagate(noaa, 10.0)
        assertNotNull(p)
        val alt = p.magnitude - 6378.135
        assertTrue(alt in 700.0..950.0, "NOAA altitude $alt km")
    }

    @Test
    fun `deep space objects are refused rather than answered wrongly`() {
        // A geostationary mean motion. SDP4's resonance terms are not implemented, so the honest
        // answer is no answer -- see the file header.
        val geo = Tle(
            "GEO TEST",
            "1 00001U 00001A   24001.50000000  .00000000  00000-0  00000-0 0  9990",
            "2 00001   0.0100 100.0000 0001000   0.0000   0.0000  1.00270000 10000",
        )
        assertFalse(geo.isNearEarth)
        assertNull(Sgp4.propagate(geo, 10.0))
    }

    // ---------------------------------------------------------------- look angles

    @Test
    fun `elevation is bounded and range is plausible`() {
        val tokyo = GroundStation(35.6895, 139.6917)
        val now = 1_704_067_200_000L      // 2024-01-01T00:00:00Z
        var t = now
        while (t < now + 6 * 3_600_000L) {
            val look = PassPredictor.lookAt(iss, tokyo, t)
            assertNotNull(look)
            assertTrue(look.elevationDeg in -90.0..90.0, "elevation ${look.elevationDeg}")
            assertTrue(look.azimuthDeg in 0.0..360.0, "azimuth ${look.azimuthDeg}")
            /*
             * Range is only small when the satellite is UP. Below the horizon it is on the far side
             * of the planet and the straight-line distance runs through the Earth -- up to about
             * 13,000 km for a 400 km orbit. The first version of this test asserted the visible-pass
             * bound unconditionally and failed at 11,502 km, which was correct geometry and a wrong
             * assertion. Bound each case to its own physics.
             */
            assertTrue(look.rangeKm in 300.0..13_500.0, "range ${look.rangeKm}")
            if (look.elevationDeg >= 0.0) {
                assertTrue(look.rangeKm < 2_800.0, "above the horizon but ${look.rangeKm} km away")
            }
            t += 10 * 60_000L
        }
    }

    @Test
    fun `the iss produces passes over a day and they are ordered and bounded`() {
        val tokyo = GroundStation(35.6895, 139.6917)
        val now = 1_704_067_200_000L
        val passes = PassPredictor.predict(iss, tokyo, now, hours = 24)
        // The ISS is over any mid-latitude site several times a day. Zero would mean the geometry
        // is broken even if the propagation is not.
        assertTrue(passes.isNotEmpty(), "no ISS passes found in 24h over Tokyo")
        for (p in passes) {
            assertTrue(p.startEpochMs <= p.peakEpochMs && p.peakEpochMs <= p.endEpochMs)
            assertTrue(p.peakElevationDeg >= LookAngles.MIN_USEFUL_ELEVATION_DEG)
            // A LEO pass is minutes, never hours.
            assertTrue(p.durationSeconds in 1..1800, "pass duration ${p.durationSeconds}s")
        }
        for (i in 1 until passes.size) {
            assertTrue(passes[i].startEpochMs > passes[i - 1].endEpochMs, "passes overlap")
        }
    }

    // ---------------------------------------------------------------- staleness

    @Test
    fun `element sets go stale after a week and say so`() {
        val now = 1_704_067_200_000L
        val fresh = TleSet(listOf(iss), now - 2 * 86_400_000L)
        val old = TleSet(listOf(iss), now - 9 * 86_400_000L)
        assertFalse(fresh.isStale(now))
        assertTrue(old.isStale(now))
        assertEquals(9.0, old.ageDays(now), 0.01)
    }

    @Test
    fun `the watched roster recognises the iss and the weather birds`() {
        assertTrue(SatelliteRoster.isWatched("ISS (ZARYA)"))
        assertTrue(SatelliteRoster.isWatched("NOAA 19"))
        assertFalse(SatelliteRoster.isWatched("STARLINK-1234"))
    }

    @Test
    fun an_element_set_is_dated_to_the_right_day() {
        // J2000.0, and the epoch of the ISS elements that are printed as the usual example.
        assertEquals(2451545.0, OrbitalTime.julianDateOfTleEpoch(2000, 1.5), 1e-9)
        assertEquals(2454730.01782528, OrbitalTime.julianDateOfTleEpoch(2008, 264.51782528), 1e-6)
        // The last day of a leap year, one day before the next one starts.
        assertEquals(1.0, OrbitalTime.julianDateOfTleEpoch(2025, 1.0) - OrbitalTime.julianDateOfTleEpoch(2024, 366.0), 1e-9)
    }
}
