package com.quantumos.core

/*
 * RADIO's WX band — real weather, and an honest account of where alerts exist.
 *
 * WHAT THIS REPLACES. The WX band carried `WX-1 ATMO-ALERT — radiation levels and cloud metrics`
 * and `WX-2 CHEM-WARN — tox-cloud vectors`: invented readings on invented stations.
 *
 * THE ASYMMETRY THAT SHAPES THIS FILE. Forecast data is available everywhere with no key. Government
 * ALERT feeds are not: the clean, documented, key-free ones are US-centric, and of the Director's
 * four operating regions only Hong Kong publishes one this can rely on. Rather than build a panel
 * that works in one region and returns silence in the other three -- where silence reads as "no
 * warnings", the most dangerous possible misreport -- [AlertSource] is explicit about coverage and
 * the UI states which case it is in.
 *
 * That is the same rule the rest of this OS follows: QUARK says MODEL: NOT IMPORTED, SIGNAL reports
 * LINK UNAVAILABLE, RADIO says NO ROUTE TO TRANSMITTER. An absent source is a state to report, not a
 * blank to leave.
 *
 * Pure Kotlin: region geometry and source selection are logic, so they unit-test with no emulator.
 * The HTTP lives in :radio.
 */

enum class WxRegion(val label: String) {
    HONG_KONG("HONG KONG"),
    MACAO("MACAO"),
    JAPAN("JAPAN"),
    MAINLAND_CHINA("CHINA"),
    ELSEWHERE("UNSURVEYED"),
}

/** How much of the alert picture is actually available where the Operator is standing. */
enum class AlertCoverage {
    /** A documented, key-free official feed. Warnings shown are authoritative. */
    OFFICIAL,

    /** A feed that works but is not contractually stable; may break without notice. */
    BEST_EFFORT,

    /** No source this build can reach. The panel says so instead of showing an empty list. */
    NONE,
}

data class AlertSource(
    val region: WxRegion,
    val coverage: AlertCoverage,
    val endpoint: String?,
    /** Shown verbatim when coverage is not OFFICIAL, so the gap is never silent. */
    val note: String,
)

object WxRegions {

    /*
     * Bounding boxes, deliberately coarse.
     *
     * These decide which ALERT source to consult, not what the forecast says -- the forecast is
     * global and position-exact regardless. A coarse box that occasionally picks the neighbouring
     * region's alert feed is a far smaller error than a precise boundary this project would have to
     * maintain, and the panel names the region it chose so a wrong guess is visible rather than
     * silent.
     */
    fun classify(latitude: Double, longitude: Double): WxRegion = when {
        latitude in 22.13..22.58 && longitude in 113.82..114.45 -> WxRegion.HONG_KONG
        latitude in 22.10..22.23 && longitude in 113.52..113.60 -> WxRegion.MACAO
        latitude in 24.0..46.0 && longitude in 122.9..146.0 -> WxRegion.JAPAN
        latitude in 18.0..53.6 && longitude in 73.5..135.1 -> WxRegion.MAINLAND_CHINA
        else -> WxRegion.ELSEWHERE
    }

    /**
     * The alert source for a region — including, explicitly, the regions that have none.
     *
     * Hong Kong is the only OFFICIAL entry because the Hong Kong Observatory publishes a documented
     * key-free open-data API. Japan is BEST_EFFORT: JMA's JSON endpoints are widely used but not
     * formally documented or contractually stable, so they may break without notice and the panel
     * says as much. Mainland China and Macao have no key-free public alert API this build can reach,
     * and that is reported rather than papered over.
     */
    fun alertSource(region: WxRegion): AlertSource = when (region) {
        WxRegion.HONG_KONG -> AlertSource(
            region, AlertCoverage.OFFICIAL,
            "https://data.weather.gov.hk/weatherAPI/opendata/opendata.php?dataType=warnsum&lang=en",
            "HONG KONG OBSERVATORY",
        )
        WxRegion.JAPAN -> AlertSource(
            region, AlertCoverage.BEST_EFFORT, null,
            "NO STABLE PUBLIC ALERT FEED WIRED — FORECAST ONLY",
        )
        WxRegion.MACAO -> AlertSource(
            region, AlertCoverage.NONE, null,
            "NO PUBLIC ALERT SOURCE FOR THIS REGION — FORECAST ONLY",
        )
        WxRegion.MAINLAND_CHINA -> AlertSource(
            region, AlertCoverage.NONE, null,
            "NO PUBLIC ALERT SOURCE FOR THIS REGION — FORECAST ONLY",
        )
        WxRegion.ELSEWHERE -> AlertSource(
            region, AlertCoverage.NONE, null,
            "NO ALERT SOURCE FOR THIS REGION — FORECAST ONLY",
        )
    }

    /**
     * The forecast endpoint. Open-Meteo: no key, no account, global.
     *
     * Built here rather than in the HTTP layer so the query is testable — a mistyped parameter name
     * returns a valid response with a missing field, which is exactly the kind of failure that shows
     * up as a blank readout rather than an error.
     */
    fun forecastEndpoint(latitude: Double, longitude: Double): String =
        "https://api.open-meteo.com/v1/forecast" +
            "?latitude=" + trim(latitude) +
            "&longitude=" + trim(longitude) +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature," +
            "precipitation,weather_code,surface_pressure,wind_speed_10m,wind_direction_10m" +
            "&timezone=auto"

    private fun trim(v: Double): String = String.format(java.util.Locale.US, "%.4f", v)
}

data class WxReading(
    val temperatureC: Double,
    val feelsLikeC: Double,
    val humidityPercent: Int,
    val precipitationMm: Double,
    val pressureHpa: Double,
    val windKph: Double,
    val windDirectionDeg: Int,
    val conditionCode: Int,
) {
    /** Compass point for the wind, because a bearing in degrees is not what a hand reads. */
    val windCardinal: String
        get() {
            val points = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
                "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
            val idx = (((windDirectionDeg % 360) + 360) % 360 + 11) / 22
            return points[idx % 16]
        }

    /** WMO weather code, spoken in the house register. */
    val condition: String get() = WmoCodes.describe(conditionCode)
}

object WmoCodes {
    fun describe(code: Int): String = when (code) {
        0 -> "CLEAR"
        1, 2 -> "PARTIAL CLOUD"
        3 -> "OVERCAST"
        45, 48 -> "FOG"
        51, 53, 55 -> "DRIZZLE"
        56, 57 -> "FREEZING DRIZZLE"
        61, 63, 65 -> "RAIN"
        66, 67 -> "FREEZING RAIN"
        71, 73, 75, 77 -> "SNOW"
        80, 81, 82 -> "RAIN SQUALL"
        85, 86 -> "SNOW SQUALL"
        95 -> "THUNDERSTORM"
        96, 99 -> "THUNDERSTORM / HAIL"
        else -> "UNCLASSIFIED"
    }
}

data class WxAlert(val name: String, val level: String, val issuedAt: String = "")

/** Everything the WX band shows, including the honest account of what it could not get. */
data class WxState(
    val region: WxRegion = WxRegion.ELSEWHERE,
    val reading: WxReading? = null,
    val alerts: List<WxAlert> = emptyList(),
    val alertSource: AlertSource? = null,
    val error: String? = null,
    val loading: Boolean = false,
) {
    /**
     * True only when alerts were actually LOOKED FOR and none were found.
     *
     * The distinction this draws is the reason the type exists: "no warnings in force" and "we
     * cannot see whether there are warnings" must never render the same way.
     */
    val alertsAreAuthoritative: Boolean
        get() = alertSource?.coverage == AlertCoverage.OFFICIAL && error == null
}
