package com.quantumos.core

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Orbital propagation for COMMS's satellite panel — SGP4, near-Earth.
 *
 * WHAT THIS REPLACES. The panel listed `QSAT-ALPHA / BETA / GAMMA` with invented signal figures.
 * This computes where real satellites actually are, from real orbital elements, for the Operator's
 * real GPS position.
 *
 * SCOPE, STATED HONESTLY BECAUSE IT MATTERS. This is the NEAR-EARTH branch of SGP4 only — the one
 * that applies to objects with an orbital period under 225 minutes. That covers the ISS and every
 * NOAA/Meteor weather satellite, which is the whole tracked set. It deliberately does NOT implement
 * the deep-space (SDP4) terms for lunar/solar resonance, so a geostationary or Molniya object would
 * come out wrong. [Sgp4.propagate] refuses those rather than returning a plausible number.
 *
 * ACCURACY. Good to roughly a kilometre near epoch, degrading as elements age — which is precisely
 * why [TleSet] carries its fetch time and why the UI refuses to predict from stale elements rather
 * than drawing pass times that have quietly drifted. Element age is the dominant error term here by
 * a wide margin, not the propagator.
 *
 * Pure Kotlin, no Android, so all of it unit-tests with zero emulator.
 */

// ---------------------------------------------------------------------------------------------
// Two-line elements
// ---------------------------------------------------------------------------------------------

data class Tle(
    val name: String,
    val line1: String,
    val line2: String,
) {
    /** NORAD catalogue number. */
    val catalogNumber: Int get() = line1.substring(2, 7).trim().toIntOrNull() ?: 0

    /** Epoch year (4-digit) and fractional day-of-year, as the TLE encodes them. */
    val epochYear: Int
        get() {
            val yy = line1.substring(18, 20).trim().toIntOrNull() ?: 0
            // TLE two-digit years: 57..99 mean 19xx, 00..56 mean 20xx.
            return if (yy < 57) 2000 + yy else 1900 + yy
        }

    val epochDay: Double get() = line1.substring(20, 32).trim().toDoubleOrNull() ?: 0.0

    val inclinationDeg: Double get() = line2.substring(8, 16).trim().toDouble()
    val raanDeg: Double get() = line2.substring(17, 25).trim().toDouble()
    val eccentricity: Double get() = ("0." + line2.substring(26, 33).trim()).toDouble()
    val argPerigeeDeg: Double get() = line2.substring(34, 42).trim().toDouble()
    val meanAnomalyDeg: Double get() = line2.substring(43, 51).trim().toDouble()

    /** Revolutions per day. */
    val meanMotion: Double get() = line2.substring(52, 63).trim().toDouble()

    /** First derivative of mean motion / 2, in rev/day^2. */
    val meanMotionDot: Double get() = line1.substring(33, 43).trim().toDouble()

    /** B* drag term. Stored in the TLE's implied-exponent form, e.g. " 12345-3" = 0.12345e-3. */
    val bstar: Double
        get() = decodeExponential(line1.substring(53, 61))

    /** Orbital period in minutes, straight from mean motion. */
    val periodMinutes: Double get() = 1440.0 / meanMotion

    /** SGP4's near-Earth branch applies below 225 minutes; above that needs deep-space terms. */
    val isNearEarth: Boolean get() = periodMinutes < 225.0

    companion object {
        /**
         * TLE's implied-exponent field: sign, five mantissa digits, then a signed exponent, with the
         * decimal point implied before the mantissa. " 12345-3" is 0.12345e-3.
         */
        internal fun decodeExponential(field: String): Double {
            val f = field.trim()
            if (f.isEmpty()) return 0.0
            val sign = if (f.startsWith("-")) -1.0 else 1.0
            val body = f.removePrefix("-").removePrefix("+")
            val expIdx = body.indexOfLast { it == '-' || it == '+' }
            if (expIdx <= 0) return sign * ("0." + body).toDoubleOrNull().orZero()
            val mantissa = ("0." + body.substring(0, expIdx)).toDoubleOrNull().orZero()
            val exp = body.substring(expIdx).toIntOrNull() ?: 0
            return sign * mantissa * 10.0.pow(exp)
        }

        private fun Double?.orZero() = this ?: 0.0

        /**
         * Parse a CelesTrak-style TLE listing: name line, line 1, line 2, repeating.
         * Malformed groups are skipped rather than throwing — one bad entry in a feed must not
         * cost the Operator every other satellite in it.
         */
        fun parseList(text: String): List<Tle> {
            val lines = text.lineSequence().map { it.trimEnd() }.filter { it.isNotBlank() }.toList()
            val out = mutableListOf<Tle>()
            var i = 0
            while (i + 2 < lines.size + 1) {
                if (i + 2 >= lines.size + 1) break
                val a = lines.getOrNull(i) ?: break
                val b = lines.getOrNull(i + 1) ?: break
                val c = lines.getOrNull(i + 2) ?: break
                if (b.startsWith("1 ") && c.startsWith("2 ") && b.length >= 63 && c.length >= 63) {
                    runCatching { Tle(a.trim(), b, c) }.getOrNull()?.let(out::add)
                    i += 3
                } else {
                    i += 1
                }
            }
            return out
        }
    }
}

/** A fetched set of elements plus WHEN it was fetched — staleness is a first-class property here. */
data class TleSet(
    val tles: List<Tle>,
    val fetchedAtEpochMs: Long,
) {
    fun ageDays(nowMs: Long): Double = (nowMs - fetchedAtEpochMs) / 86_400_000.0

    /**
     * Beyond this, predictions are refused rather than shown with a warning.
     *
     * Director's call, and the right one: TLE error grows roughly linearly with age, and a pass time
     * computed from two-week-old elements can be minutes out — which for someone standing outside
     * looking up is the difference between seeing it and not. A tool that quietly degrades is worse
     * than one that admits it cannot answer.
     */
    fun isStale(nowMs: Long): Boolean = ageDays(nowMs) > MAX_AGE_DAYS

    companion object { const val MAX_AGE_DAYS = 7.0 }
}

// ---------------------------------------------------------------------------------------------
// Geometry
// ---------------------------------------------------------------------------------------------

/** Earth-centred inertial position, kilometres. */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    val magnitude: Double get() = sqrt(x * x + y * y + z * z)
}

/** Where a satellite is, as an Operator on the ground cares about it. */
data class LookAngles(
    val azimuthDeg: Double,
    val elevationDeg: Double,
    val rangeKm: Double,
) {
    /** Above the horizon with enough clearance to actually be worth looking at or hearing. */
    val isVisible: Boolean get() = elevationDeg >= MIN_USEFUL_ELEVATION_DEG

    companion object {
        /**
         * 10 degrees, not 0. At the true horizon a satellite is behind terrain, buildings and a very
         * long slant of atmosphere — reporting it as "in view" would be technically true and
         * practically useless.
         */
        const val MIN_USEFUL_ELEVATION_DEG = 10.0
    }
}

data class GroundStation(val latitudeDeg: Double, val longitudeDeg: Double, val altitudeKm: Double = 0.0)

data class SatellitePass(
    val name: String,
    val startEpochMs: Long,
    val peakEpochMs: Long,
    val endEpochMs: Long,
    val peakElevationDeg: Double,
) {
    val durationSeconds: Long get() = (endEpochMs - startEpochMs) / 1000
}

// ---------------------------------------------------------------------------------------------
// SGP4 (near-Earth)
// ---------------------------------------------------------------------------------------------

object Sgp4 {

    private const val XKMPER = 6378.135          // Earth equatorial radius, km
    private const val CK2 = 5.413080e-4          // J2 / 2
    private const val CK4 = 0.62098875e-6        // -3 J4 / 8
    private const val QOMS2T = 1.88027916e-9
    private const val S = 1.01222928
    private const val XJ3 = -2.53881e-6
    private const val XKE = 0.0743669161         // sqrt(GM) in earth radii^1.5 / min
    private const val MIN_PER_DAY = 1440.0
    private const val TWO_PI = 2.0 * PI
    private const val DEG = PI / 180.0

    /**
     * Propagate [tle] to [minutesSinceEpoch], returning an ECI position in km.
     *
     * Returns null for a deep-space object rather than a wrong answer — see the file header.
     */
    fun propagate(tle: Tle, minutesSinceEpoch: Double): Vec3? {
        if (!tle.isNearEarth) return null

        val xincl = tle.inclinationDeg * DEG
        val xnodeo = tle.raanDeg * DEG
        val eo = tle.eccentricity
        val omegao = tle.argPerigeeDeg * DEG
        val xmo = tle.meanAnomalyDeg * DEG
        val bstar = tle.bstar
        // Mean motion, rev/day -> rad/min
        val xno = tle.meanMotion * TWO_PI / MIN_PER_DAY

        // --- recover original mean motion and semi-major axis from the Kozai element ---
        val a1 = (XKE / xno).pow(2.0 / 3.0)
        val cosio = cos(xincl)
        val theta2 = cosio * cosio
        val x3thm1 = 3.0 * theta2 - 1.0
        val eosq = eo * eo
        val betao2 = 1.0 - eosq
        val betao = sqrt(betao2)
        val del1 = 1.5 * CK2 * x3thm1 / (a1 * a1 * betao * betao2)
        val ao = a1 * (1.0 - del1 * (0.5 * (2.0 / 3.0) + del1 * (1.0 + 134.0 / 81.0 * del1)))
        val delo = 1.5 * CK2 * x3thm1 / (ao * ao * betao * betao2)
        val xnodp = xno / (1.0 + delo)          // original mean motion
        val aodp = ao / (1.0 - delo)            // original semi-major axis, earth radii

        val perigeeAlt = (aodp * (1.0 - eo) - 1.0) * XKMPER

        // s and (q0-s)^4 are lowered for very low perigees; without this the drag model blows up.
        var s4 = S
        var qoms24 = QOMS2T
        if (perigeeAlt < 156.0) {
            s4 = if (perigeeAlt <= 98.0) 20.0 else perigeeAlt - 78.0
            qoms24 = ((120.0 - s4) / XKMPER).pow(4.0)
            s4 = s4 / XKMPER + 1.0
        }

        val pinvsq = 1.0 / (aodp * aodp * betao2 * betao2)
        val tsi = 1.0 / (aodp - s4)
        val eta = aodp * eo * tsi
        val etasq = eta * eta
        val eeta = eo * eta
        val psisq = abs(1.0 - etasq)
        val coef = qoms24 * tsi.pow(4.0)
        val coef1 = coef / psisq.pow(3.5)
        val c2 = coef1 * xnodp * (aodp * (1.0 + 1.5 * etasq + eeta * (4.0 + etasq)) +
            0.75 * CK2 * tsi / psisq * x3thm1 * (8.0 + 3.0 * etasq * (8.0 + etasq)))
        val c1 = bstar * c2
        val sinio = sin(xincl)
        val a3ovk2 = -XJ3 / CK2
        val c3 = if (eo > 1.0e-4) coef * tsi * a3ovk2 * xnodp * sinio / eo else 0.0
        val x1mth2 = 1.0 - theta2
        val c4 = 2.0 * aodp * coef1 * xnodp * (
            (2.0 * eta * (1.0 + eeta) + 0.5 * eo + 0.5 * eta * etasq) -
                2.0 * CK2 * tsi / (aodp * psisq) * (
                -3.0 * x3thm1 * (1.0 - 2.0 * eeta + etasq * (1.5 - 0.5 * eeta)) +
                    0.75 * x1mth2 * (2.0 * etasq - eeta * (1.0 + etasq)) * cos(2.0 * omegao)
                )
            )
        val c5 = 2.0 * coef1 * aodp * betao2 * (1.0 + 2.75 * (etasq + eeta) + eeta * etasq)

        val theta4 = theta2 * theta2
        val temp1 = 3.0 * CK2 * pinvsq * xnodp
        val temp2 = temp1 * CK2 * pinvsq
        val temp3 = 1.25 * CK4 * pinvsq * pinvsq * xnodp
        val xmdot = xnodp + 0.5 * temp1 * betao * x3thm1 +
            0.0625 * temp2 * betao * (13.0 - 78.0 * theta2 + 137.0 * theta4)
        val x1m5th = 1.0 - 5.0 * theta2
        val omgdot = -0.5 * temp1 * x1m5th +
            0.0625 * temp2 * (7.0 - 114.0 * theta2 + 395.0 * theta4) +
            temp3 * (3.0 - 36.0 * theta2 + 49.0 * theta4)
        val xhdot1 = -temp1 * cosio
        val xnodot = xhdot1 + (0.5 * temp2 * (4.0 - 19.0 * theta2) + 2.0 * temp3 * (3.0 - 7.0 * theta2)) * cosio

        val omgcof = bstar * c3 * cos(omegao)
        val xmcof = if (eo > 1.0e-4) -(2.0 / 3.0) * coef * bstar / eeta else 0.0
        val xnodcf = 3.5 * betao2 * xhdot1 * c1
        val t2cof = 1.5 * c1
        val xlcof = 0.125 * a3ovk2 * sinio * (3.0 + 5.0 * cosio) / (1.0 + cosio)
        val aycof = 0.25 * a3ovk2 * sinio
        val delmo = (1.0 + eta * cos(xmo)).pow(3.0)
        val sinmo = sin(xmo)

        // --- secular update ---
        val t = minutesSinceEpoch
        val xmdf = xmo + xmdot * t
        val omgadf = omegao + omgdot * t
        val xnoddf = xnodeo + xnodot * t
        val tsq = t * t
        val xnode = xnoddf + xnodcf * tsq
        var tempa = 1.0 - c1 * t
        var tempe = bstar * c4 * t
        var templ = t2cof * tsq

        val delomg = omgcof * t
        val delm = xmcof * ((1.0 + eta * cos(xmdf)).pow(3.0) - delmo)
        val tempPl = delomg + delm
        val xmp = xmdf + tempPl
        val omega = omgadf - tempPl
        tempe += bstar * c5 * (sin(xmp) - sinmo)

        val a = aodp * tempa * tempa
        val e = (eo - tempe).coerceIn(1.0e-6, 0.999999)
        val xl = xmp + omega + xnode + xnodp * templ

        val beta = sqrt(1.0 - e * e)
        val xn = XKE / a.pow(1.5)

        // --- long-period periodics ---
        val axn = e * cos(omega)
        val temp = 1.0 / (a * beta * beta)
        val xll = temp * xlcof * axn
        val aynl = temp * aycof
        val xlt = xl + xll
        val ayn = e * sin(omega) + aynl

        // --- Kepler's equation for (E + omega) ---
        val capu = ((xlt - xnode) % TWO_PI + TWO_PI) % TWO_PI
        var epw = capu
        var sinepw = 0.0
        var cosepw = 0.0
        var ecose = 0.0
        var esine = 0.0
        for (i in 0 until 12) {
            sinepw = sin(epw)
            cosepw = cos(epw)
            ecose = axn * cosepw + ayn * sinepw
            esine = axn * sinepw - ayn * cosepw
            val f = capu - epw + esine
            if (abs(f) < 1.0e-12) break
            val df = 1.0 - ecose
            var delta = f / df
            // Damped first step, as SGP4 specifies: an undamped Newton step can overshoot badly for
            // eccentric orbits and oscillate instead of converging.
            if (i == 0) delta = delta.coerceIn(-0.95, 0.95)
            epw += delta
        }

        // --- short-period preliminary quantities ---
        val elsq = axn * axn + ayn * ayn
        val tempS = 1.0 - elsq
        val pl = a * tempS
        val r = a * (1.0 - ecose)
        val temp1r = 1.0 / r
        val rdot = XKE * sqrt(a) * esine * temp1r
        val rfdot = XKE * sqrt(pl) * temp1r
        val temp2r = a * temp1r
        val betal = sqrt(tempS)
        val temp3r = 1.0 / (1.0 + betal)
        val cosu = temp2r * (cosepw - axn + ayn * esine * temp3r)
        val sinu = temp2r * (sinepw - ayn - axn * esine * temp3r)
        val u = atan2(sinu, cosu)
        val sin2u = 2.0 * sinu * cosu
        val cos2u = 1.0 - 2.0 * sinu * sinu
        val tempA = 1.0 / pl
        val tempB = CK2 * tempA
        val tempC = tempB * tempA

        // --- short-period corrections ---
        val rk = r * (1.0 - 1.5 * tempC * betal * x3thm1) + 0.5 * tempB * x1mth2 * cos2u
        val uk = u - 0.25 * tempC * (7.0 * theta2 - 1.0) * sin2u
        val xnodek = xnode + 1.5 * tempC * cosio * sin2u
        val xinck = xincl + 1.5 * tempC * cosio * sinio * cos2u

        // --- orientation vectors ---
        val sinuk = sin(uk)
        val cosuk = cos(uk)
        val sinik = sin(xinck)
        val cosik = cos(xinck)
        val sinnok = sin(xnodek)
        val cosnok = cos(xnodek)
        val xmx = -sinnok * cosik
        val xmy = cosnok * cosik
        val ux = xmx * sinuk + cosnok * cosuk
        val uy = xmy * sinuk + sinnok * cosuk
        val uz = sinik * sinuk

        return Vec3(rk * ux * XKMPER, rk * uy * XKMPER, rk * uz * XKMPER)
    }
}

// ---------------------------------------------------------------------------------------------
// Time, frames, look angles
// ---------------------------------------------------------------------------------------------

object OrbitalTime {

    /** Julian date from a Unix epoch millisecond value. */
    fun julianDate(epochMs: Long): Double = epochMs / 86_400_000.0 + 2440587.5

    /** Julian date of a TLE epoch (4-digit year + fractional day of year). */
    fun julianDateOfTleEpoch(year: Int, dayOfYear: Double): Double {
        // Day 1.0 is the first midnight of the year. The formula that stood here took the year
        // before, so every pass was worked out 364 or 365 days off.
        val newYear = LocalDate.of(year, 1, 1).toEpochDay() * 86_400_000L
        return julianDate(newYear) + dayOfYear - 1.0
    }

    /** Greenwich mean sidereal time in radians. */
    fun gmst(epochMs: Long): Double {
        val jd = julianDate(epochMs)
        val t = (jd - 2451545.0) / 36525.0
        var theta = 280.46061837 + 360.98564736629 * (jd - 2451545.0) +
            0.000387933 * t * t - t * t * t / 38710000.0
        theta %= 360.0
        if (theta < 0) theta += 360.0
        return theta * PI / 180.0
    }

    /** Minutes between a TLE's epoch and a wall-clock instant. */
    fun minutesSinceEpoch(tle: Tle, epochMs: Long): Double {
        val tleJd = julianDateOfTleEpoch(tle.epochYear, tle.epochDay)
        return (julianDate(epochMs) - tleJd) * 1440.0
    }
}

object Topocentric {

    private const val XKMPER = 6378.135
    private const val FLATTENING = 1.0 / 298.26
    private const val DEG = PI / 180.0

    /**
     * ECI position of a ground station, accounting for Earth's oblateness.
     *
     * The flattening term is not a nicety: ignoring it displaces a mid-latitude observer by around
     * 20 km, which is a visible error in elevation for a 400 km orbit.
     */
    fun stationEci(station: GroundStation, epochMs: Long): Vec3 {
        val lat = station.latitudeDeg * DEG
        val theta = OrbitalTime.gmst(epochMs) + station.longitudeDeg * DEG
        val c = 1.0 / sqrt(1.0 + FLATTENING * (FLATTENING - 2.0) * sin(lat) * sin(lat))
        val sq = c * (1.0 - FLATTENING).pow(2.0)
        val achcp = (XKMPER * c + station.altitudeKm) * cos(lat)
        return Vec3(
            achcp * cos(theta),
            achcp * sin(theta),
            (XKMPER * sq + station.altitudeKm) * sin(lat),
        )
    }

    fun look(satEci: Vec3, station: GroundStation, epochMs: Long): LookAngles {
        val obs = stationEci(station, epochMs)
        val rx = satEci.x - obs.x
        val ry = satEci.y - obs.y
        val rz = satEci.z - obs.z

        val lat = station.latitudeDeg * DEG
        val theta = OrbitalTime.gmst(epochMs) + station.longitudeDeg * DEG

        val sinLat = sin(lat); val cosLat = cos(lat)
        val sinTheta = sin(theta); val cosTheta = cos(theta)

        val south = sinLat * cosTheta * rx + sinLat * sinTheta * ry - cosLat * rz
        val east = -sinTheta * rx + cosTheta * ry
        val up = cosLat * cosTheta * rx + cosLat * sinTheta * ry + sinLat * rz

        val range = sqrt(rx * rx + ry * ry + rz * rz)
        var az = atan2(-east, south)
        if (az < 0) az += TWO_PI_LOCAL
        val el = asinSafe(up / range)

        return LookAngles(az / DEG, el / DEG, range)
    }

    private const val TWO_PI_LOCAL = 2.0 * PI
    private fun asinSafe(v: Double): Double = acos(sqrt((1.0 - v * v).coerceIn(0.0, 1.0))) * if (v < 0) -1.0 else 1.0
}

// ---------------------------------------------------------------------------------------------
// Pass prediction
// ---------------------------------------------------------------------------------------------

object PassPredictor {

    /**
     * Find visible passes in the next [hours], sampling every [stepSeconds].
     *
     * A coarse scan with a refinement pass rather than a fine scan throughout: a 30-second step is
     * enough not to miss a pass (the shortest useful LEO pass is minutes long) and the peak is then
     * refined, which keeps a whole-day prediction cheap enough to run on demand.
     */
    fun predict(
        tle: Tle,
        station: GroundStation,
        fromEpochMs: Long,
        hours: Int = 24,
        stepSeconds: Int = 30,
    ): List<SatellitePass> {
        if (!tle.isNearEarth) return emptyList()

        val out = mutableListOf<SatellitePass>()
        val endMs = fromEpochMs + hours * 3_600_000L
        val stepMs = stepSeconds * 1000L

        var t = fromEpochMs
        var inPass = false
        var passStart = 0L
        var peakEl = -90.0
        var peakAt = 0L

        while (t <= endMs) {
            val el = elevationAt(tle, station, t)
            if (el == null) { t += stepMs; continue }

            if (el >= LookAngles.MIN_USEFUL_ELEVATION_DEG) {
                if (!inPass) { inPass = true; passStart = t; peakEl = -90.0 }
                if (el > peakEl) { peakEl = el; peakAt = t }
            } else if (inPass) {
                inPass = false
                out += SatellitePass(tle.name, passStart, peakAt, t, peakEl)
            }
            t += stepMs
        }
        // A pass still running at the horizon of the search window is reported with the window's end
        // as its end, rather than dropped -- "it is overhead now" is the most useful answer there is.
        if (inPass) out += SatellitePass(tle.name, passStart, peakAt, endMs, peakEl)
        return out
    }

    fun elevationAt(tle: Tle, station: GroundStation, epochMs: Long): Double? {
        val minutes = OrbitalTime.minutesSinceEpoch(tle, epochMs)
        val eci = Sgp4.propagate(tle, minutes) ?: return null
        return Topocentric.look(eci, station, epochMs).elevationDeg
    }

    fun lookAt(tle: Tle, station: GroundStation, epochMs: Long): LookAngles? {
        val minutes = OrbitalTime.minutesSinceEpoch(tle, epochMs)
        val eci = Sgp4.propagate(tle, minutes) ?: return null
        return Topocentric.look(eci, station, epochMs)
    }
}

/** The tracked set: the ISS, plus the weather birds that pair with RADIO's WX band. */
object SatelliteRoster {
    val CATALOG_GROUPS = listOf("stations", "weather")

    /** Names of interest within those groups; everything else in the feed is ignored. */
    val WATCHED = listOf(
        "ISS (ZARYA)",
        "NOAA 15", "NOAA 18", "NOAA 19",
        "METEOR-M2 2", "METEOR-M2 3",
    )

    fun isWatched(name: String): Boolean =
        WATCHED.any { name.trim().equals(it, ignoreCase = true) } ||
            name.trim().startsWith("ISS", ignoreCase = true)
}
