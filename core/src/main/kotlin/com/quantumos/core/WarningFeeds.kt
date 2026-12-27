package com.quantumos.core

import java.time.OffsetDateTime

/** One warning in force. */
data class WxAlert(
    val name: String,
    val level: String,
    /** 0 is the most severe. A level this unit doesn't know ranks just under an emergency. */
    val rank: Int = 3,
    /** The parts of the area it is issued for. Empty when it covers the whole of a small region. */
    val where: List<String> = emptyList(),
    /**
     * Whether it covers the Operator's own position: false only when the feed says that every town
     * the position can be in is free of it, null when that can't be told.
     */
    val here: Boolean? = null,
    val reportedAtMs: Long? = null,
)

/**
 * What a feed said.
 *
 * @param newestReportMs when the newest bulletin in it was reported, by its own account.
 * @param complete false when some of it could not be read. More may then be in force than is listed,
 *   so an empty list is no all-clear.
 */
data class FeedReading(
    val alerts: List<WxAlert>,
    val newestReportMs: Long?,
    val complete: Boolean = true,
)

/*
 * JMA warning code to a readable name.
 *
 * From table 3 of JMA's manual for its 2026 warning bulletins (the "R06" bulletins, VPWW55 to VPWW61):
 * https://dmdata.jp/docs/jma/manual/0206-0206_appendix.pdf. Since 28 May 2026 heavy rain, landslide
 * and storm surge carry an alert level from 2 to 5, and level 4, the "danger warning", is new. Wind,
 * snow and waves carry no level, so none is claimed for them.
 *
 * An unrecognised code is rendered as `WARNING CODE nn`, NOT dropped and NOT guessed at. A dropped
 * code is a warning in force that the Operator never sees. 42, 45, 46 and 47 are reserved in JMA's
 * table and have no name yet, so they come out that way too.
 */
object JmaWarningCodes {

    private class Entry(val name: String, val level: String, val rank: Int)

    fun describe(code: String): String = TABLE[code]?.name ?: "WARNING CODE $code"

    fun level(code: String): String = TABLE[code]?.level ?: "LEVEL NOT KNOWN"

    fun rank(code: String): Int = TABLE[code]?.rank ?: UNKNOWN_RANK

    private const val UNKNOWN_RANK = 1

    private fun emergency(name: String) = Entry("EMERGENCY $name WARNING", "EMERGENCY", 0)
    private fun warning(name: String) = Entry("$name WARNING", "WARNING", 3)
    private fun advisory(name: String) = Entry("$name ADVISORY", "ADVISORY", 4)

    private val TABLE: Map<String, Entry> = mapOf(
        "33" to Entry("EMERGENCY HEAVY RAIN WARNING", "LEVEL 5", 0),
        "38" to Entry("EMERGENCY STORM SURGE WARNING", "LEVEL 5", 0),
        "39" to Entry("EMERGENCY LANDSLIDE WARNING", "LEVEL 5", 0),
        "32" to emergency("STORM AND SNOW"),
        "35" to emergency("STORM"),
        "36" to emergency("HEAVY SNOW"),
        "37" to emergency("HIGH WAVE"),

        "43" to Entry("HEAVY RAIN DANGER WARNING", "LEVEL 4", 2),
        "48" to Entry("STORM SURGE DANGER WARNING", "LEVEL 4", 2),
        "49" to Entry("LANDSLIDE DANGER WARNING", "LEVEL 4", 2),

        "03" to Entry("HEAVY RAIN WARNING", "LEVEL 3", 3),
        "08" to Entry("STORM SURGE WARNING", "LEVEL 3", 3),
        "09" to Entry("LANDSLIDE WARNING", "LEVEL 3", 3),
        "02" to warning("STORM AND SNOW"),
        "04" to warning("FLOOD"),
        "05" to warning("STORM"),
        "06" to warning("HEAVY SNOW"),
        "07" to warning("HIGH WAVE"),

        "10" to Entry("HEAVY RAIN ADVISORY", "LEVEL 2", 4),
        "19" to Entry("STORM SURGE ADVISORY", "LEVEL 2", 4),
        "29" to Entry("LANDSLIDE ADVISORY", "LEVEL 2", 4),
        "12" to advisory("HEAVY SNOW"),
        "13" to advisory("WIND AND SNOW"),
        "14" to advisory("THUNDERSTORM"),
        "15" to advisory("STRONG WIND"),
        "16" to advisory("HIGH WAVE"),
        "17" to advisory("SNOWMELT"),
        "18" to advisory("FLOOD"),
        "20" to advisory("DENSE FOG"),
        "21" to advisory("DRY AIR"),
        "22" to advisory("AVALANCHE"),
        "23" to advisory("LOW TEMPERATURE"),
        "24" to advisory("FROST"),
        "25" to advisory("ICING"),
        "26" to advisory("SNOW ACCRETION"),
        "27" to advisory("OTHER"),
    )
}

/*
 * JMA's warning feed for one office: https://www.jma.go.jp/bosai/warning/data/r8/{office}.json
 *
 * JMA documents the bulletins this is made from, but not the file itself. Read from several offices on
 * 27 Dec 2026, it is a list with the LAST bulletin of each kind (heavy rain, landslide, storm surge,
 * wind, waves, snow, other):
 *
 *     [ { "reportDatetime": "2026-12-27T10:08:00+09:00", "dataTypeCode": "VPWW59",
 *         "warning": {
 *           "class10Items": [ { "areaCode": "130020", "kinds": [ { "code": "16", "status": "継続" } ] } ],
 *           "class20Items": [ { "areaCode": "1336100", "kinds": [ ... ] } ] } } ]
 *
 * Three things follow from that:
 *  - EVERY bulletin has to be read, not the newest one, or most kinds of warning are lost.
 *  - A bulletin stands until the next of its kind, so one kind may rightly be months old. Only the
 *    newest report in the whole file says anything about whether the file is still being fed.
 *  - A lifted warning stays listed, with the status 解除, until the next bulletin. The code alone
 *    doesn't say that a warning is in force.
 *
 * WHAT IT DOES WITH THE UNFAMILIAR. An unknown code or status is listed as a warning, because only the
 * two statuses below are known to mean "not in force". A part that can't be read marks the reading
 * incomplete. A file with nothing readable in it throws, and is never "no warnings".
 *
 * River floods are NOT in here. Since May 2026 JMA files them by river, in a feed of their own.
 */
object JmaFeed {

    fun endpoint(office: String): String =
        "https://www.jma.go.jp/bosai/warning/data/r8/$office.json"

    private const val LIFTED = "解除"
    private const val NOTHING_ISSUED = "発表警報・注意報はなし"

    /**
     * @param office the office the file was asked for; a file about anywhere else is not accepted.
     * @param towns the town codes the position may be in, or empty when it isn't known.
     */
    fun read(body: String, office: String, towns: Set<String> = emptySet()): FeedReading {
        val bulletins = MiniJson.parse(body) as? List<*> ?: throw UnreadableFeed("not a list")
        var complete = true
        var readable = 0
        var newest: Long? = null
        val found = LinkedHashMap<String, Found>()

        for (entry in bulletins) {
            val bulletin = entry as? Map<*, *>
            val warning = bulletin?.get("warning") as? Map<*, *>
            val districts = warning?.get("class10Items") as? List<*>
            if (bulletin == null || warning == null || districts.isNullOrEmpty()) {
                complete = false
                continue
            }
            val reported = timeMs(bulletin["reportDatetime"])
            if (reported != null) newest = maxOf(newest ?: reported, reported)

            var usable = false
            for (item in districts) {
                val kinds = kindsOf(item)
                if (kinds == null) { complete = false; continue }
                if (!belongs(kinds.area, office)) { complete = false; continue }
                usable = true
                if (!kinds.whole) complete = false
                for (code in kinds.active) {
                    val f = found.getOrPut(code) { Found() }
                    f.where += JmaAreas.districtLabel(kinds.area) ?: "DISTRICT ${kinds.area}"
                    f.report(reported)
                }
            }
            if (usable) readable++

            val townItems = warning["class20Items"] as? List<*>
            val read = townItems.orEmpty().mapNotNull { kindsOf(it) }
            // A warning for a town that its district doesn't list would be odd, but not one to lose.
            for (town in read) for (code in town.active) {
                if (JmaAreas.officeOf(town.area) != office) continue
                val f = found.getOrPut(code) { Found() }
                f.report(reported)
                if (town.area in towns) f.covers = true
            }
            // "Not here" needs every town the position can be in to be listed, whole, without it.
            val mine = read.filter { it.area in towns && it.whole }
            if (towns.isEmpty() || mine.map { it.area }.toSet() != towns) {
                districts.mapNotNull { kindsOf(it) }.flatMap { it.active }
                    .forEach { found[it]?.unsure = true }
            }
        }

        if (readable == 0) throw UnreadableFeed("no bulletin for $office")

        val alerts = found.map { (code, f) ->
            WxAlert(
                name = JmaWarningCodes.describe(code),
                level = JmaWarningCodes.level(code),
                rank = JmaWarningCodes.rank(code),
                where = f.where.toList(),
                here = if (f.covers) true else if (f.unsure || f.where.isEmpty()) null else false,
                reportedAtMs = f.reportedAtMs,
            )
        }
        return FeedReading(alerts.sortedBy { it.rank }, newest, complete)
    }

    private class Found {
        val where = LinkedHashSet<String>()
        var covers = false
        var unsure = false
        var reportedAtMs: Long? = null

        fun report(ms: Long?) {
            if (ms != null) reportedAtMs = maxOf(reportedAtMs ?: ms, ms)
        }
    }

    /** What one area's entry says: the codes in force, and whether all of it could be read. */
    private class Kinds(val area: String, val active: List<String>, val whole: Boolean)

    private fun kindsOf(item: Any?): Kinds? {
        val map = item as? Map<*, *> ?: return null
        val area = map["areaCode"] as? String ?: return null
        val kinds = map["kinds"] as? List<*>
        if (kinds.isNullOrEmpty()) return Kinds(area, emptyList(), whole = false)

        val active = mutableListOf<String>()
        var whole = true
        for (k in kinds) {
            val kind = k as? Map<*, *>
            val status = kind?.get("status") as? String
            val code = (kind?.get("code") as? String)?.trim().orEmpty()
            when {
                status == LIFTED || status == NOTHING_ISSUED -> Unit
                // Something is said to be going on, and what it is can't be read.
                code.isEmpty() -> whole = false
                // Issued, continued, lowered from a higher level, or a status JMA adds later.
                else -> active += code
            }
        }
        return Kinds(area, active, whole)
    }

    /** A district belongs to the office asked for. One this unit has no name for gets the benefit of the doubt. */
    private fun belongs(district: String, office: String): Boolean {
        if (JmaAreas.districtLabel(district) == null) return district.take(2) == office.take(2)
        return districtOffice(district) == office
    }

    private fun districtOffice(district: String): String = when {
        JmaAreas.byCode(district) != null -> district
        district == "014010" || district == "014020" -> "014100"
        district == "460010" || district == "460020" || district == "460030" -> "460100"
        else -> district.take(3) + "000"
    }

    private fun timeMs(value: Any?): Long? = FeedTime.ms(value)
}

/*
 * The Hong Kong Observatory's warning summary: an object keyed by warning, each entry with a name, a
 * code, an action and its times. An empty object means that none is in
 * force.
 *
 * An entry whose action is CANCEL is a warning being lifted and is left out: it would show a cancelled
 * typhoon signal as though it were in force. Anything in the object that isn't such an entry means the
 * feed has changed, and is an error rather than an empty list.
 */
object HkoFeed {

    fun read(body: String): FeedReading {
        val root = MiniJson.parse(body) as? Map<*, *> ?: throw UnreadableFeed("not an object")
        var newest: Long? = null
        val alerts = root.entries.mapNotNull { (key, value) ->
            val o = value as? Map<*, *> ?: throw UnreadableFeed("entry $key")
            fun text(name: String) = (o[name] as? String)?.trim().orEmpty()
            if (text("name").isEmpty() && text("code").isEmpty()) throw UnreadableFeed("entry $key")

            val reported = listOfNotNull(FeedTime.ms(o["updateTime"]), FeedTime.ms(o["issueTime"])).maxOrNull()
            if (reported != null) newest = maxOf(newest ?: reported, reported)

            val action = text("actionCode")
            if (action.equals("CANCEL", ignoreCase = true)) null
            else WxAlert(
                name = text("name").ifEmpty { key.toString() }.uppercase(),
                level = text("code").ifEmpty { action }.uppercase(),
                here = true,
                reportedAtMs = reported,
            )
        }
        return FeedReading(alerts, newest)
    }
}

private object FeedTime {
    fun ms(value: Any?): Long? = (value as? String)?.let {
        runCatching { OffsetDateTime.parse(it.trim()).toInstant().toEpochMilli() }.getOrNull()
    }
}
