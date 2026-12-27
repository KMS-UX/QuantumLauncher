package com.quantumos.core

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

/** A JMA warning area: the office code its feed is filed under, and the name the panel shows. */
data class JmaArea(val code: String, val label: String)

/**
 * One area a position may be in.
 *
 * @param towns the JMA town codes whose box holds the position. The feed carries the same codes, so
 *   these say whether a warning covers the Operator or another part of the same area.
 */
data class JmaMatch(val area: JmaArea, val towns: Set<String>, val offshore: Boolean = false)

/*
 * Position to JMA warning area.
 *
 * THE RULE: never pick one area silently when the position could be in two. This file used to hold
 * about fifty hand-drawn rectangles, first match wins, and Sapporo read Kamikawa's warnings, Karuizawa
 * read Gunma's, Amagasaki read Kyoto's. Tightening the rectangles only moved the mistake.
 *
 * WHY THIS CAN'T DO THAT. [JmaTowns] holds JMA's own box around every town. A town lies wholly inside
 * its box, so the town the Operator stands in is ALWAYS among the boxes that hold the position. If all
 * of those towns belong to one office, the area is certain. If not, the position is near a border and
 * every office in question is returned, nearest first, and the panel shows the warnings of each.
 *
 * Codes and names are JMA's, from https://www.jma.go.jp/bosai/common/const/area.json (27 Dec 2026).
 * The code is the prefecture's number times 10000, except in Hokkaido, Kagoshima and Okinawa, which
 * JMA splits between offices; those three are written out town by town.
 */
object JmaAreas {

    /** Beyond the coast by this much, the nearest area is still offered; further out, none is. */
    private const val OFFSHORE_KM = 25.0
    /** A rougher position than this is still looked up, but the panel says that it can't be trusted. */
    const val MAX_MARGIN_KM = 25.0
    private const val KM_PER_DEGREE = 111.2

    /** All 58 offices, in JMA's order. */
    val ALL: List<JmaArea> by lazy { OFFICES.map { (code, label) -> JmaArea(code, label) } }

    private val byCode: Map<String, JmaArea> by lazy { ALL.associateBy { it.code } }
    private val districts: Map<String, String> by lazy { DISTRICTS.toMap() }

    fun byCode(code: String?): JmaArea? = code?.let { byCode[it] }

    /** The name of a district (JMA's class10 area), or null for a code this unit doesn't know. */
    fun districtLabel(code: String): String? = districts[code]

    /**
     * Every area the position may be in, likeliest first. Empty when it is nowhere near Japan.
     *
     * @param marginKm how far the position itself may be off, so that a rough fix widens the answer
     *   instead of choosing the wrong side of a border.
     */
    fun near(latitude: Double, longitude: Double, marginKm: Double = 0.0): List<JmaMatch> {
        val margin = if (marginKm.isNaN()) 0.0 else marginKm.coerceIn(0.0, MAX_MARGIN_KM)
        val measured = JmaTowns.ALL.map { it to distanceKm(it, latitude, longitude) }
        val nearest = measured.minOf { it.second }
        if (nearest.isNaN() || nearest > OFFSHORE_KM + margin) return emptyList()

        val offshore = nearest > margin
        val reach = if (offshore) nearest + margin + 5.0 else margin
        return measured
            .filter { it.second <= reach }
            .map { it.first }
            .sortedBy { offCentre(it, latitude, longitude) }
            .groupBy { officeOf(it.code) }
            .mapNotNull { (office, towns) ->
                byCode(office)?.let { JmaMatch(it, towns.map { t -> t.code }.toSet(), offshore) }
            }
    }

    /** The one area the position is in, or null when there is none or more than one. */
    fun resolve(latitude: Double, longitude: Double): JmaArea? =
        near(latitude, longitude).singleOrNull()?.takeIf { !it.offshore }?.area

    /** The office that issues a town's warnings. */
    fun officeOf(town: String): String {
        val prefecture = town.take(2)
        val name = town.drop(2).take(3)
        return when (prefecture) {
            "01" -> hokkaido[name] ?: ""
            "46" -> if (name in AMAMI) "460040" else "460100"
            "47" -> OUTER_OKINAWA[name] ?: "471000"
            else -> prefecture + "0000"
        }
    }

    private fun distanceKm(t: JmaTowns.Town, latitude: Double, longitude: Double): Double {
        val dLat = max(max(t.south - latitude, latitude - t.north), 0.0)
        val dLon = max(max(t.west - longitude, longitude - t.east), 0.0)
        return hypot(dLat * KM_PER_DEGREE, dLon * KM_PER_DEGREE * cos(Math.toRadians(latitude)))
    }

    /** How far from the middle of the town's box, in box widths. Only orders the answers. */
    private fun offCentre(t: JmaTowns.Town, latitude: Double, longitude: Double): Double = hypot(
        (latitude - (t.south + t.north) / 2) / (t.north - t.south),
        (longitude - (t.west + t.east) / 2) / (t.east - t.west),
    )

    private val OFFICES: List<Pair<String, String>> = listOf(
        "011000" to "SOYA",
        "012000" to "KAMIKAWA · RUMOI",
        "013000" to "ABASHIRI · KITAMI · MOMBETSU",
        "014030" to "TOKACHI",
        "014100" to "KUSHIRO · NEMURO",
        "015000" to "IBURI · HIDAKA",
        "016000" to "ISHIKARI · SORACHI · SHIRIBESHI",
        "017000" to "OSHIMA · HIYAMA",
        "020000" to "AOMORI",
        "030000" to "IWATE",
        "040000" to "MIYAGI",
        "050000" to "AKITA",
        "060000" to "YAMAGATA",
        "070000" to "FUKUSHIMA",
        "080000" to "IBARAKI",
        "090000" to "TOCHIGI",
        "100000" to "GUNMA",
        "110000" to "SAITAMA",
        "120000" to "CHIBA",
        "130000" to "TOKYO",
        "140000" to "KANAGAWA",
        "150000" to "NIIGATA",
        "160000" to "TOYAMA",
        "170000" to "ISHIKAWA",
        "180000" to "FUKUI",
        "190000" to "YAMANASHI",
        "200000" to "NAGANO",
        "210000" to "GIFU",
        "220000" to "SHIZUOKA",
        "230000" to "AICHI",
        "240000" to "MIE",
        "250000" to "SHIGA",
        "260000" to "KYOTO",
        "270000" to "OSAKA",
        "280000" to "HYOGO",
        "290000" to "NARA",
        "300000" to "WAKAYAMA",
        "310000" to "TOTTORI",
        "320000" to "SHIMANE",
        "330000" to "OKAYAMA",
        "340000" to "HIROSHIMA",
        "350000" to "YAMAGUCHI",
        "360000" to "TOKUSHIMA",
        "370000" to "KAGAWA",
        "380000" to "EHIME",
        "390000" to "KOCHI",
        "400000" to "FUKUOKA",
        "410000" to "SAGA",
        "420000" to "NAGASAKI",
        "430000" to "KUMAMOTO",
        "440000" to "OITA",
        "450000" to "MIYAZAKI",
        "460040" to "AMAMI",
        "460100" to "KAGOSHIMA",
        "471000" to "OKINAWA MAIN ISLAND",
        "472000" to "DAITO ISLANDS",
        "473000" to "MIYAKO ISLANDS",
        "474000" to "YAEYAMA ISLANDS",
    )

    /** JMA's "class10" districts, the parts of an area that a warning is issued for. */
    private val DISTRICTS: List<Pair<String, String>> = listOf(
        "011000" to "SOYA",
        "012010" to "KAMIKAWA",
        "012020" to "RUMOI",
        "013010" to "ABASHIRI",
        "013020" to "KITAMI",
        "013030" to "MOMBETSU",
        "014010" to "NEMURO",
        "014020" to "KUSHIRO",
        "014030" to "TOKACHI",
        "015010" to "IBURI",
        "015020" to "HIDAKA",
        "016010" to "ISHIKARI",
        "016020" to "SORACHI",
        "016030" to "SHIRIBESHI",
        "017010" to "OSHIMA",
        "017020" to "HIYAMA",
        "020010" to "TSUGARU",
        "020020" to "SHIMOKITA",
        "020030" to "SANPACHI KAMIKITA",
        "030010" to "INLAND",
        "030020" to "NORTHERN COAST",
        "030030" to "SOUTHERN COAST",
        "040010" to "EASTERN",
        "040020" to "WESTERN",
        "050010" to "COAST",
        "050020" to "INLAND",
        "060010" to "MURAYAMA",
        "060020" to "OKITAMA",
        "060030" to "SHONAI",
        "060040" to "MOGAMI",
        "070010" to "NAKADORI",
        "070020" to "HAMADORI",
        "070030" to "AIZU",
        "080010" to "NORTHERN",
        "080020" to "SOUTHERN",
        "090010" to "SOUTHERN",
        "090020" to "NORTHERN",
        "100010" to "SOUTHERN",
        "100020" to "NORTHERN",
        "110010" to "SOUTHERN",
        "110020" to "NORTHERN",
        "110030" to "CHICHIBU",
        "120010" to "NORTH-WESTERN",
        "120020" to "NORTH-EASTERN",
        "120030" to "SOUTHERN",
        "130010" to "TOKYO REGION",
        "130020" to "NORTHERN IZU ISLANDS",
        "130030" to "SOUTHERN IZU ISLANDS",
        "130040" to "OGASAWARA ISLANDS",
        "140010" to "EASTERN",
        "140020" to "WESTERN",
        "150010" to "KAETSU",
        "150020" to "CHUETSU",
        "150030" to "JOETSU",
        "150040" to "SADO",
        "160010" to "EASTERN",
        "160020" to "WESTERN",
        "170010" to "KAGA",
        "170020" to "NOTO",
        "180010" to "REIHOKU",
        "180020" to "REINAN",
        "190010" to "CENTRAL WESTERN",
        "190020" to "EASTERN AND FUJI FIVE LAKES",
        "200010" to "NORTHERN",
        "200020" to "CENTRAL",
        "200030" to "SOUTHERN",
        "210010" to "MINO",
        "210020" to "HIDA",
        "220010" to "CENTRAL",
        "220020" to "IZU",
        "220030" to "EASTERN",
        "220040" to "WESTERN",
        "230010" to "WESTERN",
        "230020" to "EASTERN",
        "240010" to "NORTHERN CENTRAL",
        "240020" to "SOUTHERN",
        "250010" to "SOUTHERN",
        "250020" to "NORTHERN",
        "260010" to "SOUTHERN",
        "260020" to "NORTHERN",
        "270000" to "OSAKA PREFECTURE",
        "280010" to "SOUTHERN",
        "280020" to "NORTHERN",
        "290010" to "NORTHERN",
        "290020" to "SOUTHERN",
        "300010" to "NORTHERN",
        "300020" to "SOUTHERN",
        "310010" to "EASTERN",
        "310020" to "CENTRAL WESTERN",
        "320010" to "EASTERN",
        "320020" to "WESTERN",
        "320030" to "OKI",
        "330010" to "SOUTHERN",
        "330020" to "NORTHERN",
        "340010" to "SOUTHERN",
        "340020" to "NORTHERN",
        "350010" to "WESTERN",
        "350020" to "CENTRAL",
        "350030" to "EASTERN",
        "350040" to "NORTHERN",
        "360010" to "NORTHERN",
        "360020" to "SOUTHERN",
        "370000" to "KAGAWA PREFECTURE",
        "380010" to "CHUYO",
        "380020" to "TOYO",
        "380030" to "NAN-YO",
        "390010" to "CENTRAL",
        "390020" to "EASTERN",
        "390030" to "WESTERN",
        "400010" to "FUKUOKA",
        "400020" to "KITAKYUSHU",
        "400030" to "CHIKUHO",
        "400040" to "CHIKUGO",
        "410010" to "SOUTHERN",
        "410020" to "NORTHERN",
        "420010" to "SOUTHERN",
        "420020" to "NORTHERN",
        "420030" to "IKI TSUSHIMA",
        "420040" to "GOTO",
        "430010" to "KUMAMOTO",
        "430020" to "ASO",
        "430030" to "AMAKUSA ASHIKITA",
        "430040" to "KUMA",
        "440010" to "CENTRAL",
        "440020" to "NORTHERN",
        "440030" to "WESTERN",
        "440040" to "SOUTHERN",
        "450010" to "SOUTHERN PLAIN",
        "450020" to "NORTHERN PLAIN",
        "450030" to "SOUTHERN MOUNTAINS",
        "450040" to "NORTHERN MOUNTAINS",
        "460010" to "SATSUMA",
        "460020" to "OSUMI",
        "460030" to "TANEGASHIMA YAKUSHIMA",
        "460040" to "AMAMI",
        "471010" to "CENTRAL AND SOUTHERN MAIN ISLAND",
        "471020" to "NORTHERN MAIN ISLAND",
        "471030" to "KUMEJIMA",
        "472000" to "DAITOJIMA",
        "473000" to "MIYAKOJIMA",
        "474010" to "ISHIGAKIJIMA",
        "474020" to "YONAGUNIJIMA",
    )

    private val hokkaido: Map<String, String> by lazy {
        HOKKAIDO.flatMap { (office, towns) -> towns.split(' ').map { it to office } }.toMap()
    }

    private val HOKKAIDO: List<Pair<String, String>> = listOf(
        "011000" to
            "214 511 512 513 514 516 517 518 519 520",
        "012000" to
            "204 212 220 221 229 452 453 454 455 456 457 458 459 460 461 462 463 464 465 468 " +
            "469 470 471 472 481 482 483 484 485 486 487",
        "013000" to
            "208 211 219 543 544 545 546 547 549 550 552 555 559 560 561 562 563 564",
        "014030" to
            "207 631 632 633 634 635 636 637 638 639 641 642 643 644 645 646 647 648 649",
        "014100" to
            "206 223 661 662 663 664 665 667 668 691 692 693 694",
        "015000" to
            "205 213 230 233 571 575 578 581 584 585 586 601 602 604 607 608 609 610",
        "016000" to
            "100 203 209 210 215 216 217 218 222 224 225 226 227 228 231 234 235 303 304 391 " +
            "392 393 394 395 396 397 398 399 400 401 402 403 404 405 406 407 408 409 423 424 " +
            "425 427 428 429 430 431 432 433 434 436 437 438",
        "017000" to
            "202 236 331 332 333 334 337 343 345 346 347 361 362 363 364 367 370 371",
    )

    /** Amami's towns. Toshima village (304) is Amami's too, though it lies north of the islands. */
    private val AMAMI = setOf(
        "222", "304", "523", "524", "525", "527", "529", "530", "531", "532", "533", "534", "535",
    )

    private val OUTER_OKINAWA = mapOf(
        "357" to "472000", "358" to "472000",
        "214" to "473000", "375" to "473000",
        "207" to "474000", "381" to "474000", "382" to "474000",
    )
}
