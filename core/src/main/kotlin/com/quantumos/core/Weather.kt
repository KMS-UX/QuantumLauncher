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

/**
 * One feed to read.
 *
 * @param office the JMA office it belongs to, or null for a feed that isn't JMA's.
 * @param towns the JMA towns the position may be in, so that the feed can be asked about them.
 */
data class AlertTarget(
    val label: String,
    val endpoint: String,
    val office: String? = null,
    val towns: Set<String> = emptySet(),
)

data class AlertSource(
    val region: WxRegion,
    val coverage: AlertCoverage,
    /** Shown verbatim when coverage is not OFFICIAL, so the gap is never silent. */
    val note: String,
    /** The feeds to read: more than one near a border, none where there is no source. */
    val targets: List<AlertTarget> = emptyList(),
    /** Which area was chosen and how, in words. Empty where the region has only one. */
    val place: String = "",
    /** The choice of area needs the Operator's eye. */
    val placeInDoubt: Boolean = false,
)

object WxRegions {

    /*
     * Which ALERT source to consult. The forecast doesn't depend on it: that is global.
     *
     * Hong Kong and Macao are small boxes, tested first because they sit inside the mainland's. Japan
     * is known town by town ([JmaAreas]), so it needs no box, only a coarse one for its open sea, where
     * the panel then says that the position is in no JMA area. The box used to be the whole answer, and
     * it named Seoul and Vladivostok JAPAN.
     *
     * The mainland box is still coarse and takes in parts of its neighbours. It has no alert source,
     * so what it can get wrong is the name on the panel, never a warning.
     */
    fun classify(latitude: Double, longitude: Double): WxRegion = when {
        latitude in 22.13..22.58 && longitude in 113.82..114.45 -> WxRegion.HONG_KONG
        latitude in 22.10..22.23 && longitude in 113.52..113.60 -> WxRegion.MACAO
        JmaAreas.near(latitude, longitude).isNotEmpty() -> WxRegion.JAPAN
        latitude in 24.0..33.0 && longitude in 124.0..146.0 -> WxRegion.JAPAN
        latitude in 33.0..45.6 && longitude in 136.0..146.0 -> WxRegion.JAPAN
        latitude in 33.0..38.6 && longitude in 124.6..132.0 -> WxRegion.ELSEWHERE   // Korea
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
            "HONG KONG OBSERVATORY",
            listOf(
                AlertTarget(
                    "HONG KONG",
                    "https://data.weather.gov.hk/weatherAPI/opendata/opendata.php?dataType=warnsum&lang=en",
                ),
            ),
        )
        // Japan needs a position to build its endpoint, unlike Hong Kong's single territory-wide
        // summary, so `alertSource(region)` alone cannot produce one. Use `alertSourceAt` when a
        // position is available; this overload stays honest about what it can say without one.
        WxRegion.JAPAN -> AlertSource(
            region, AlertCoverage.BEST_EFFORT,
            "JMA FEED IS AREA-KEYED — POSITION REQUIRED",
        )
        WxRegion.MACAO -> AlertSource(
            region, AlertCoverage.NONE,
            "NO PUBLIC ALERT SOURCE FOR THIS REGION — FORECAST ONLY",
        )
        WxRegion.MAINLAND_CHINA -> AlertSource(
            region, AlertCoverage.NONE,
            "NO PUBLIC ALERT SOURCE FOR THIS REGION — FORECAST ONLY",
        )
        WxRegion.ELSEWHERE -> AlertSource(
            region, AlertCoverage.NONE,
            "NO ALERT SOURCE FOR THIS REGION — FORECAST ONLY",
        )
    }

    /**
     * The alert source for a POSITION, which is what Japan needs and Hong Kong does not.
     *
     * JMA files warnings by area, so choosing the area is part of choosing the source. Near a border
     * every area the position may be in is read, and [AlertSource.place] says so.
     *
     * An area the Operator set by hand settles a border. It never hides where they are: when the
     * position is somewhere else altogether, that area is read as well and the panel says that the two
     * disagree.
     *
     * BEST_EFFORT, not OFFICIAL, and that is a deliberate line: Japanese warnings will show but will
     * never claim the standing that Hong Kong's do. The feed is JMA's own, and undocumented; it has
     * already been moved once, and the old address went on answering with the last day's warnings.
     *
     * @param accuracyKm how far off the position may be.
     * @param handSet the JMA office code the Operator chose, or null.
     */
    fun alertSourceAt(
        latitude: Double,
        longitude: Double,
        accuracyKm: Double = 0.0,
        handSet: String? = null,
    ): AlertSource {
        val region = classify(latitude, longitude)
        val chosen = JmaAreas.byCode(handSet)
        if (region != WxRegion.JAPAN) {
            val source = alertSource(region)
            return if (chosen == null) source else source.copy(
                place = "POSITION READS ${region.label}. ${chosen.label}, SET BY HAND, IS NOT CHECKED. " +
                    "TO CHECK IT, FORCE JAPAN IN CONFIG",
                placeInDoubt = true,
            )
        }

        val matches = JmaAreas.near(latitude, longitude, accuracyKm)
        val chosenMatch = matches.find { it.area == chosen }
        return when {
            chosen != null && chosenMatch != null ->
                jma(listOf(chosenMatch), "AREA SET BY HAND: ${chosen.label}")
            chosen != null && matches.isEmpty() ->
                jma(listOf(byHand(chosen)), "AREA SET BY HAND: ${chosen.label}. POSITION IS IN NO JMA AREA", true)
            chosen != null -> {
                val all = listOf(byHand(chosen)) + matches
                jma(all, "POSITION IS NOT IN ${chosen.label}, SET BY HAND. SHOWING ${names(all)}", true)
            }
            matches.isEmpty() -> AlertSource(
                region, AlertCoverage.NONE,
                "POSITION NOT MAPPED TO A JMA AREA \u2014 FORECAST ONLY. SET THE AREA BY HAND",
            )
            matches.size > 1 ->
                jma(matches, "NEAR A BORDER. SHOWING ${names(matches)}. SET THE AREA TO SETTLE IT", true)
            matches[0].offshore ->
                jma(matches, "OFFSHORE. NEAREST AREA: ${matches[0].area.label}", true)
            else -> jma(matches, "AREA FROM POSITION: ${matches[0].area.label}")
        }
    }

    /** The source for an area set by hand when there is no position to check it against. */
    fun alertSourceByHand(handSet: String?): AlertSource? = JmaAreas.byCode(handSet)?.let {
        jma(listOf(byHand(it)), "AREA SET BY HAND: ${it.label}")
    }

    private fun byHand(area: JmaArea) = JmaMatch(area, emptySet())

    private fun names(matches: List<JmaMatch>): String =
        matches.map { it.area.label }.let { names ->
            if (names.size < 2) names.joinToString()
            else names.dropLast(1).joinToString() + " AND " + names.last()
        }

    private fun jma(matches: List<JmaMatch>, place: String, inDoubt: Boolean = false) = AlertSource(
        region = WxRegion.JAPAN,
        coverage = AlertCoverage.BEST_EFFORT,
        note = "JMA \u00b7 UNDOCUMENTED FEED",
        targets = matches.map {
            AlertTarget(it.area.label, JmaFeed.endpoint(it.area.code), it.area.code, it.towns)
        },
        place = place,
        placeInDoubt = inDoubt,
    )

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

    /**
     * A representative position for a region, used ONLY when the region has been forced in CONFIG.
     *
     * The override existed to make the Japanese feed testable from Hong Kong, and on its first
     * hardware outing it could not do that job at all: the fetch bailed out on a missing GPS fix
     * BEFORE the override was ever read, so forcing a region changed nothing. Forcing a region is
     * saying "pretend I am there", and that is meaningless without somewhere to be.
     *
     * Deliberately the region's principal city, not its centroid: the point is a position whose
     * alert area is the one an Operator would expect, and for Japan the resolver has to land on a
     * real prefecture rather than in the sea between two.
     */
    fun referencePosition(region: WxRegion): Pair<Double, Double>? = when (region) {
        WxRegion.HONG_KONG -> 22.3193 to 114.1694
        WxRegion.MACAO -> 22.1667 to 113.5500
        WxRegion.JAPAN -> 35.6895 to 139.6917        // Tokyo
        WxRegion.MAINLAND_CHINA -> 39.9042 to 116.4074
        WxRegion.ELSEWHERE -> null
    }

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
            // Sixteen points of 22.5 degrees, each centred on its own bearing.
            val bearing = ((windDirectionDeg % 360) + 360) % 360
            return points[((bearing + 11.25) / 22.5).toInt() % 16]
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
