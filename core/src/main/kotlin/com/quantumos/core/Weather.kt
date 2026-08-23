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
        // Japan needs a position to build its endpoint, unlike Hong Kong's single territory-wide
        // summary, so `alertSource(region)` alone cannot produce one. Use `alertSourceAt` when a
        // position is available; this overload stays honest about what it can say without one.
        WxRegion.JAPAN -> AlertSource(
            region, AlertCoverage.BEST_EFFORT, null,
            "JMA FEED IS AREA-KEYED — POSITION REQUIRED",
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
     * The alert source for a POSITION, which is what Japan needs and Hong Kong does not.
     *
     * JMA publishes warnings per prefecture-level area code, so unlike the Hong Kong Observatory's
     * one territory-wide summary there is no single Japanese endpoint to point at. Resolving the
     * area is therefore part of choosing the source, not part of parsing the response.
     *
     * An unmapped position inside Japan returns coverage NONE with a note saying so, rather than
     * falling back to some default prefecture -- warnings for the wrong end of the country are worse
     * than no warnings, because they look exactly as authoritative.
     */
    fun alertSourceAt(latitude: Double, longitude: Double): AlertSource {
        val region = classify(latitude, longitude)
        if (region != WxRegion.JAPAN) return alertSource(region)

        val area = JmaAreas.resolve(latitude, longitude)
            ?: return AlertSource(
                region, AlertCoverage.NONE, null,
                "POSITION NOT MAPPED TO A JMA AREA \u2014 FORECAST ONLY",
            )

        return AlertSource(
            region,
            // BEST_EFFORT, not OFFICIAL, and that is a deliberate line. `alertsAreAuthoritative`
            // keys off OFFICIAL, so Japanese warnings will show but will never claim the standing
            // that Hong Kong's do. The endpoint is real and widely used; it is also undocumented and
            // contractually unstable, and a feed that can vanish without notice has not earned the
            // right to have its silence read as "no warnings in force".
            AlertCoverage.BEST_EFFORT,
            "https://www.jma.go.jp/bosai/warning/data/warning/${area.code}.json",
            "JMA \u00b7 ${area.label} \u00b7 UNDOCUMENTED FEED",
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

/** A JMA warning area: the code its endpoint is keyed by, and a label the panel can show. */
data class JmaArea(val code: String, val label: String)

/*
 * Position to JMA warning area.
 *
 * WHY THE LABEL IS CARRIED ALONGSIDE THE CODE. These are coarse bounding boxes written from
 * geography, and a box that is slightly wrong resolves to a NEIGHBOURING prefecture -- which would
 * silently show the wrong prefecture's warnings with no sign anything had gone amiss. Carrying the
 * label means the panel can name the area it resolved, so a mis-resolution is visible to the
 * Operator the way `classify`'s region name already makes a wrong region visible. Same discipline,
 * one level finer.
 *
 * THE CODES ARE DERIVED, NOT MEMORISED. JMA keys warnings by the prefecture's JIS code times 10000
 * -- Tokyo is JIS 13, so 130000. That holds for 45 of the 47. The two exceptions are real and are
 * spelled out: Hokkaido is subdivided into several forecast districts rather than carrying one code,
 * and Kagoshima separates its mainland from the Amami islands.
 *
 * ORDER MATTERS. The boxes overlap at prefecture borders and the first match wins, so the smaller
 * and more distinctive areas are listed before the large ones that surround them.
 *
 * THIRTEEN OF THESE BOXES WERE WRONG ON THE FIRST WRITING, and every one failed the same way:
 * drawn generously into a neighbour that happens to be tested later, so the neighbour's capital
 * city silently took the wrong prefecture's warnings. Kyoto read as Shiga, Nagoya as Gifu,
 * Hiroshima as Shimane, Chiba as Ibaraki. NONE of that is visible by reading the table. They
 * were found by pinning all 46 prefectural capitals in `JmaAreasTest` and resolving them in a
 * batch -- and the batch mattered: fixing one box per test run would have taken thirteen runs
 * to learn what one sweep showed at once.
 *
 * So the boxes are deliberately TIGHT rather than generous. Where they are wrong now, they are
 * wrong over water or over sparsely-populated mountains, and a position that falls outside all
 * of them is reported as unmapped rather than assigned to a neighbour. If you widen one, run
 * the capitals test -- it is the only thing standing between this table and a confidently
 * wrong typhoon warning.
 */
object JmaAreas {

    fun resolve(latitude: Double, longitude: Double): JmaArea? =
        BOXES.firstOrNull { (lat0, lat1, lon0, lon1, _) ->
            latitude in lat0..lat1 && longitude in lon0..lon1
        }?.area

    private data class Box(
        val lat0: Double, val lat1: Double,
        val lon0: Double, val lon1: Double,
        val area: JmaArea,
    )

    private operator fun Box.component5() = area

    private val BOXES: List<Box> = listOf(
        // ---- islands and outliers first: they sit far from everything and must not be swallowed
        Box(24.0, 27.9, 122.9, 131.4, JmaArea("471000", "OKINAWA")),
        Box(27.0, 28.6, 128.4, 130.0, JmaArea("460040", "AMAMI")),

        // ---- Hokkaido, which JMA splits into districts rather than one prefecture code
        Box(43.0, 45.6, 141.0, 142.5, JmaArea("012000", "KAMIKAWA \u00b7 RUMOI")),
        Box(41.3, 43.6, 139.3, 141.4, JmaArea("017000", "ISHIKARI \u00b7 SORACHI \u00b7 SHIRIBESHI")),
        Box(41.5, 43.4, 142.4, 146.0, JmaArea("014100", "KUSHIRO \u00b7 NEMURO \u00b7 TOKACHI")),
        Box(43.0, 45.6, 142.5, 146.0, JmaArea("013000", "ABASHIRI \u00b7 KITAMI \u00b7 MONBETSU")),
        Box(41.3, 46.0, 139.0, 146.0, JmaArea("016000", "HOKKAIDO")),

        // ---- Tohoku
        Box(40.2, 41.6, 139.9, 141.7, JmaArea("020000", "AOMORI")),
        Box(38.7, 40.5, 140.7, 142.1, JmaArea("030000", "IWATE")),
        Box(38.7, 40.3, 139.6, 140.7, JmaArea("050000", "AKITA")),
        Box(37.9, 39.3, 139.5, 140.5, JmaArea("060000", "YAMAGATA")),
        Box(37.8, 39.0, 140.2, 141.7, JmaArea("040000", "MIYAGI")),
        Box(36.8, 37.98, 139.1, 141.1, JmaArea("070000", "FUKUSHIMA")),

        /*
         * ---- Kanto, and TOKYO GOES FIRST.
         *
         * The Director reported the WX band naming JAPAN but no prefecture while standing in Tokyo,
         * and the cause was ordering again: Chiba's box reached west to 139.7 and was tested before
         * Tokyo, so **Tokyo Station, Shinjuku, Shibuya, Ginza, Asakusa and Haneda all resolved to
         * CHIBA.** Practically the whole city.
         *
         * WHAT MAKES THIS WORTH A LONG COMMENT is how it survived the sweep that found thirteen
         * others. The capitals test used 35.6895/139.6917 for Tokyo -- which sits 0.008 degrees,
         * about 700 metres, west of Chiba's boundary. The single coordinate chosen to represent the
         * largest city in the country was the one point in it that happened to pass. A test can be
         * lucky, and one point per prefecture is lucky often; the real fix is the denser city list
         * in `JmaAreasTest`, not just these numbers.
         *
         * Tokyo is small, dense and surrounded on three sides, so it is tested before every
         * neighbour and its bounds are the tight ones: north stops below Saitama city, south above
         * Kawasaki, east at the Edogawa. Where this is still wrong it is wrong across a river in
         * Urayasu, which is the trade this table takes everywhere -- be wrong where nobody is.
         */
        Box(35.535, 35.80, 138.94, 139.92, JmaArea("130000", "TOKYO")),
        Box(35.1, 35.7, 138.9, 139.8, JmaArea("140000", "KANAGAWA")),
        Box(35.75, 36.3, 138.7, 139.9, JmaArea("110000", "SAITAMA")),
        Box(34.9, 36.1, 139.75, 140.9, JmaArea("120000", "CHIBA")),
        Box(35.75, 37.0, 140.0, 140.9, JmaArea("080000", "IBARAKI")),
        Box(36.2, 37.2, 139.3, 140.3, JmaArea("090000", "TOCHIGI")),
        Box(35.9, 37.1, 138.4, 139.7, JmaArea("100000", "GUNMA")),

        // ---- Chubu
        Box(36.7, 38.6, 137.6, 139.9, JmaArea("150000", "NIIGATA")),
        Box(36.2, 36.99, 136.7, 137.8, JmaArea("160000", "TOYAMA")),
        Box(36.2, 37.6, 136.2, 137.4, JmaArea("170000", "ISHIKAWA")),
        Box(35.3, 36.3, 135.4, 136.5, JmaArea("180000", "FUKUI")),
        Box(35.1, 35.95, 138.2, 139.15, JmaArea("190000", "YAMANASHI")),
        Box(35.15, 37.1, 137.3, 138.75, JmaArea("200000", "NAGANO")),
        // 35.33 south, not 35.1: Gifu is landlocked and sits NORTH of Aichi. The looser bound
        // reached down over Nagoya (35.18), and because Gifu is tested first Nagoya took Gifu's
        // warnings. Second boundary this table got wrong; both were found by the city test.
        Box(35.33, 36.5, 136.2, 137.7, JmaArea("210000", "GIFU")),
        Box(34.55, 35.7, 137.4, 139.2, JmaArea("220000", "SHIZUOKA")),
        Box(34.5, 35.4, 136.6, 137.9, JmaArea("230000", "AICHI")),

        // ---- Kansai
        // 135.95 west, not 135.8: at Otsu's latitude Mie does not reach anywhere near that far
        // west -- the Kii peninsula only swings out to 135.8 far to the SOUTH, and using the
        // southern extent as the whole box's bound put Lake Biwa inside Mie. The cost is that a
        // point in sparsely-populated southwest Kumano now reads as Wakayama, which is the correct
        // trade for a table of coarse boxes: be wrong where nobody is, not where the cities are.
        Box(33.6, 35.3, 135.95, 136.99, JmaArea("240000", "MIE")),
        // 135.85 west, not 135.75: Shiga is the Lake Biwa basin and starts EAST of Kyoto city
        // (135.768). The looser bound put Kyoto inside Shiga, and because Shiga is tested first
        // Kyoto silently took its warnings. Caught by the city test, not by reading the numbers.
        Box(34.7, 35.7, 135.85, 136.5, JmaArea("250000", "SHIGA")),
        Box(34.7, 35.8, 134.8, 136.05, JmaArea("260000", "KYOTO")),
        Box(34.2, 34.85, 135.3, 135.75, JmaArea("270000", "OSAKA")),
        Box(33.4, 34.4, 135.0, 136.05, JmaArea("300000", "WAKAYAMA")),
        Box(34.15, 35.7, 134.3, 135.45, JmaArea("280000", "HYOGO")),
        Box(33.85, 34.75, 135.6, 136.15, JmaArea("290000", "NARA")),
        
        // ---- Chugoku
        Box(35.0, 35.65, 133.1, 134.5, JmaArea("310000", "TOTTORI")),
        // 34.65 south, not 34.3: Shimane is the Sea of Japan coast and Hiroshima is the Inland Sea
        // coast, on the far side of the Chugoku mountains. The looser bound crossed the range and
        // took Hiroshima city. Third boundary error, same cause as the first two -- a box drawn
        // generously into a neighbour that happens to be tested later.
        Box(34.65, 35.7, 131.6, 133.4, JmaArea("320000", "SHIMANE")),
        Box(34.4, 35.4, 133.25, 134.45, JmaArea("330000", "OKAYAMA")),
        Box(34.0, 35.1, 132.0, 133.5, JmaArea("340000", "HIROSHIMA")),
        Box(33.95, 34.8, 130.8, 132.2, JmaArea("350000", "YAMAGUCHI")),

        // ---- Shikoku
        Box(33.5, 34.3, 133.6, 134.8, JmaArea("360000", "TOKUSHIMA")),
        Box(34.0, 34.6, 133.4, 134.5, JmaArea("370000", "KAGAWA")),
        Box(32.9, 34.35, 132.4, 133.3, JmaArea("380000", "EHIME")),
        Box(32.6, 33.9, 132.4, 134.4, JmaArea("390000", "KOCHI")),

        // ---- Kyushu
        Box(32.9, 33.55, 129.7, 130.6, JmaArea("410000", "SAGA")),
        Box(33.0, 34.0, 129.9, 131.3, JmaArea("400000", "FUKUOKA")),
                Box(32.5, 34.8, 128.5, 130.4, JmaArea("420000", "NAGASAKI")),
        Box(32.1, 33.3, 130.1, 131.3, JmaArea("430000", "KUMAMOTO")),
        Box(32.7, 33.75, 130.8, 132.1, JmaArea("440000", "OITA")),
        Box(31.3, 32.9, 130.7, 131.9, JmaArea("450000", "MIYAZAKI")),
        Box(30.9, 32.3, 129.9, 131.2, JmaArea("460100", "KAGOSHIMA")),
    )
}

/*
 * JMA warning code to a readable name.
 *
 * BEST EFFORT, AND SAID SO IN CODE RATHER THAN ONLY IN A COMMENT. JMA's own code table is not
 * formally published, so this covers the warnings and advisories that actually appear in ordinary
 * weather and does not pretend to be exhaustive. An unrecognised code is rendered as
 * `WARNING CODE nn` -- NOT dropped, and NOT guessed at. A dropped code is a warning in force that
 * the Operator never sees, which is the one outcome this whole subsystem exists to prevent.
 */
object JmaWarningCodes {

    fun describe(code: String): String = NAMES[code] ?: "WARNING CODE $code"

    /** Emergency warnings, which JMA numbers in the 30s. Shown at the top of the list. */
    fun isEmergency(code: String): Boolean = code.toIntOrNull()?.let { it in 32..39 } == true

    /** Advisories are the 10s and 20s; warnings are single digits. */
    fun isAdvisory(code: String): Boolean = code.toIntOrNull()?.let { it in 10..29 } == true

    private val NAMES = mapOf(
        "02" to "STORM AND SNOW WARNING",
        "03" to "HEAVY RAIN WARNING",
        "04" to "FLOOD WARNING",
        "05" to "STORM WARNING",
        "06" to "HEAVY SNOW WARNING",
        "07" to "HIGH WAVE WARNING",
        "08" to "STORM SURGE WARNING",
        "10" to "HEAVY RAIN ADVISORY",
        "12" to "HEAVY SNOW ADVISORY",
        "13" to "WIND AND SNOW ADVISORY",
        "14" to "THUNDERSTORM ADVISORY",
        "15" to "STRONG WIND ADVISORY",
        "16" to "HIGH WAVE ADVISORY",
        "17" to "SNOWMELT ADVISORY",
        "18" to "FLOOD ADVISORY",
        "19" to "STORM SURGE ADVISORY",
        "20" to "DENSE FOG ADVISORY",
        "21" to "DRY AIR ADVISORY",
        "22" to "AVALANCHE ADVISORY",
        "23" to "LOW TEMPERATURE ADVISORY",
        "24" to "FROST ADVISORY",
        "25" to "ICING ADVISORY",
        "26" to "SNOW ACCRETION ADVISORY",
        "32" to "EMERGENCY STORM AND SNOW WARNING",
        "33" to "EMERGENCY HEAVY RAIN WARNING",
        "35" to "EMERGENCY STORM WARNING",
        "36" to "EMERGENCY HEAVY SNOW WARNING",
        "37" to "EMERGENCY HIGH WAVE WARNING",
        "38" to "EMERGENCY STORM SURGE WARNING",
    )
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
    /**
     * True when the alert feed was actually reached AND read.
     *
     * ADDED AFTER A REAL-HARDWARE MISS. `alertsAreAuthoritative` answers "may an empty list be read
     * as 'no warnings in force'", and it is OFFICIAL-only by design. But when Japan's BEST_EFFORT
     * feed went live it produced a THIRD case nothing could express: fetched, read, and genuinely
     * empty. With only the authoritative flag to go on, the panel rendered that identically to
     * "never fetched" and to "fetch failed" — the exact collapse this whole type exists to prevent,
     * reintroduced by widening the fetch without widening the vocabulary.
     *
     * So: `alertsAreAuthoritative` is about STANDING, this is about whether the question was ASKED.
     */
    val alertsChecked: Boolean = false,
    /** True when the region was forced in CONFIG rather than derived from the position. */
    val regionForced: Boolean = false,
) {
    /**
     * True only when alerts were actually LOOKED FOR and none were found.
     *
     * The distinction this draws is the reason the type exists: "no warnings in force" and "we
     * cannot see whether there are warnings" must never render the same way.
     */
    val alertsAreAuthoritative: Boolean
        get() = alertSource?.coverage == AlertCoverage.OFFICIAL && error == null

    /**
     * The feed was reached and read, but does not carry OFFICIAL standing.
     *
     * "NO WARNINGS REPORTED" rather than "NO WARNINGS IN FORCE" — the difference between what a
     * source said and what is true.
     */
    val alertsCheckedButUnofficial: Boolean
        get() = alertsChecked && alertSource?.coverage == AlertCoverage.BEST_EFFORT

    /** A source exists and we could not read it. Must never render like an empty list. */
    val alertsUnreadable: Boolean
        get() = !alertsChecked && (alertSource?.endpoint != null)
}
