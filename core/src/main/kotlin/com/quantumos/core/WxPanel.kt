package com.quantumos.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Where the unit last was, as far as it knows. */
data class WxFix(
    val latitude: Double,
    val longitude: Double,
    val atMs: Long? = null,
    val accuracyKm: Double = 0.0,
)

/** What a WX reading is to fetch. */
data class WxPlan(
    val region: WxRegion,
    val source: AlertSource,
    /** Where the forecast is for, or null when only an area is known. */
    val latitude: Double?,
    val longitude: Double?,
    /** How old the position is, or null when the reading isn't for the unit's own position. */
    val positionAtMs: Long?,
    val forced: Boolean,
    /** The position is too rough to say what is here and what is elsewhere. */
    val positionRough: Boolean = false,
)

object WxPlanner {

    /**
     * @param forced the region set in CONFIG, or null for the one the position is in.
     * @param handSet the JMA office the Operator chose in WX, or null.
     * @return null when nothing says where to look.
     */
    fun plan(fix: WxFix?, forced: WxRegion?, handSet: String?): WxPlan? {
        val here = fix?.let { WxRegions.classify(it.latitude, it.longitude) }

        // The unit's own position serves when nothing is forced, or when it is in the forced region.
        if (fix != null && (forced == null || forced == here)) {
            val source = WxRegions.alertSourceAt(fix.latitude, fix.longitude, fix.accuracyKm, handSet)
            return WxPlan(
                source.region, source, fix.latitude, fix.longitude, fix.atMs, forced != null,
                positionRough = fix.accuracyKm.isNaN() || fix.accuracyKm > JmaAreas.MAX_MARGIN_KM,
            )
        }

        val byHand = WxRegions.alertSourceByHand(handSet)
        if (byHand != null && (forced == null || forced == WxRegion.JAPAN)) {
            return WxPlan(WxRegion.JAPAN, byHand, null, null, null, forced != null)
        }

        // "Pretend I am there": the forecast and the warnings are both for the region's own position.
        val at = forced?.let { WxRegions.referencePosition(it) } ?: return null
        return WxPlan(forced, WxRegions.alertSourceAt(at.first, at.second), at.first, at.second, null, true)
    }
}

enum class FeedOutcome { READ, UNREACHABLE, UNREADABLE }

/** What became of one [AlertTarget]. */
data class WxAreaReport(
    val area: String,
    val outcome: FeedOutcome,
    val reading: FeedReading? = null,
) {
    /** Read, and all of it. Only then may an empty list be taken for an answer. */
    val answered: Boolean get() = outcome == FeedOutcome.READ && reading?.complete == true
}

/** Everything the WX band shows, including the honest account of what it could not get. */
data class WxState(
    val region: WxRegion = WxRegion.ELSEWHERE,
    val reading: WxReading? = null,
    /** Why there is no forecast. The warnings have their own account in [reports]. */
    val forecastError: String? = null,
    val alertSource: AlertSource? = null,
    /** One for each of the source's targets, once they have been asked. */
    val reports: List<WxAreaReport> = emptyList(),
    val loading: Boolean = false,
    /** True when the region was forced in CONFIG rather than derived from the position. */
    val regionForced: Boolean = false,
    /** When this reading was taken, by the unit's clock. */
    val readAtMs: Long? = null,
    /** When the position it is for was taken. */
    val positionAtMs: Long? = null,
    /** See [WxPlan.positionRough]. */
    val positionRough: Boolean = false,
) {
    val alerts: List<WxAlert> get() = reports.flatMap { it.reading?.alerts.orEmpty() }

    /**
     * True when every feed was reached AND read whole. Not while a new reading is under way: until it
     * ends, the unit has no idea whether the last answer still holds.
     */
    val alertsChecked: Boolean
        get() = !loading && reports.isNotEmpty() && reports.all { it.answered }

    /**
     * True only when an empty list may be read as "no warnings in force".
     *
     * The distinction this draws is the reason the type exists: "no warnings in force" and "we
     * cannot see whether there are warnings" must never render the same way.
     */
    val alertsAreAuthoritative: Boolean
        get() = alertsChecked && alertSource?.coverage == AlertCoverage.OFFICIAL

    /** A source exists and we could not read all of it. Must never render like an empty list. */
    val alertsUnreadable: Boolean
        get() = !loading && !alertsChecked && !alertSource?.targets.isNullOrEmpty()
}

/** One line of the warnings panel. */
data class WxLine(val text: String, val tone: Tone, val trailing: String = "") {
    enum class Tone {
        BRIGHT, DIM,
        /** In the warn colour. */
        WARN,
        /** A warning that may cover the Operator: the warn colour, in bold. */
        ALARM,
    }
}

/*
 * The warnings panel, line by line. The screen only draws them.
 *
 * It is here, not in the screen, because every one of these lines is a claim about safety, and the
 * ways it can be wrong (old, partial, for the wrong place) are worth a test each.
 */
object WxPanel {

    /**
     * When the newest report in a feed is too old to pass for current: 48 hours.
     *
     * JMA reports when something changes, not by the clock, so a quiet area can rightly go a day
     * without one. Two days is longer than any of the offices read on 26 and 27 Dec 2026 had gone, and
     * shorter than the spells of weather a warning is about. In a long calm it will mark a feed that is
     * alive. That is the side to err on: from the feed alone, calm and frozen look the same, and a
     * frozen one passed for current for seven months.
     */
    const val STALE_REPORT_MS = 48 * 3_600_000L

    /** A warning can be issued at any minute, so a reading left on the screen stops counting after an hour. */
    const val STALE_READING_MS = 3_600_000L

    /** Time enough to be in another town. A train crosses a prefecture in less than two of these. */
    const val STALE_POSITION_MS = 15 * 60_000L

    /** Clocks differ a little. Beyond this, the unit's own clock can't be used to tell an age. */
    private const val CLOCK_SLACK_MS = 15 * 60_000L

    fun isStale(report: FeedReading, nowMs: Long): Boolean {
        val at = report.newestReportMs ?: return false
        return nowMs - at > STALE_REPORT_MS
    }

    /** @param zone the unit's own time zone, for the time of the reading. */
    fun lines(state: WxState, nowMs: Long, zone: ZoneId): List<WxLine> = buildList {
        fun add(text: String, tone: WxLine.Tone, trailing: String = "") { add(WxLine(text, tone, trailing)) }

        if (state.loading) add("CHECKING WARNINGS. PLEASE STANDBY", WxLine.Tone.BRIGHT)

        // A forced region says so first: everything below it describes somewhere the Operator may not be.
        if (state.regionForced) {
            add(
                if (state.positionAtMs == null) "REGION FORCED IN CONFIG: ${state.region.label}, NOT YOUR POSITION"
                else "REGION FORCED IN CONFIG: ${state.region.label}",
                WxLine.Tone.WARN,
            )
        }

        val source = state.alertSource
        if (source == null) {
            if (!state.loading) add("WARNINGS NOT CHECKED", WxLine.Tone.DIM)
            return@buildList
        }
        val moved = state.positionAtMs?.let { nowMs - it > STALE_POSITION_MS } ?: false
        if (source.place.isNotEmpty()) {
            add(source.place, if (source.placeInDoubt || moved || state.positionRough) WxLine.Tone.WARN else WxLine.Tone.DIM)
        }
        state.positionAtMs?.let { at ->
            add(
                "POSITION TAKEN ${age(nowMs - at)}" + if (moved) ". YOU MAY HAVE MOVED" else "",
                if (moved) WxLine.Tone.WARN else WxLine.Tone.DIM,
            )
        }
        if (state.positionRough) add("POSITION IS ROUGH. THE AREA MAY BE WRONG", WxLine.Tone.WARN)

        if (source.targets.isEmpty()) {
            add(source.note, WxLine.Tone.DIM)
            return@buildList
        }
        state.readAtMs?.let { at ->
            val old = nowMs - at > STALE_READING_MS
            add(
                "WARNINGS READ ${clock(at, zone)}, ${age(nowMs - at)}" + if (old) ". READ AGAIN" else "",
                if (old) WxLine.Tone.WARN else WxLine.Tone.DIM,
            )
        }
        if (state.reports.isEmpty() && !state.loading) {
            add("WARNINGS NOT CHECKED. STATE UNKNOWN", WxLine.Tone.WARN)
        }
        state.reports.forEach { addAll(area(it, state, source, nowMs)) }

        if (source.coverage != AlertCoverage.OFFICIAL) {
            add("${source.note}. MAY BE INCOMPLETE", WxLine.Tone.DIM)
        }
        if (source.region == WxRegion.JAPAN) {
            add("RIVER FLOOD WARNINGS ARE A SEPARATE FEED, NOT CHECKED HERE", WxLine.Tone.DIM)
        }
    }

    private fun area(
        report: WxAreaReport,
        state: WxState,
        source: AlertSource,
        nowMs: Long,
    ): List<WxLine> = buildList {
        val reading = report.reading
        if (report.outcome != FeedOutcome.READ || reading == null) {
            val what = if (report.outcome == FeedOutcome.UNREACHABLE) "FEED UNREACHABLE" else "CAN'T READ THE FEED"
            add(WxLine("${report.area}: $what. WARNING STATE UNKNOWN", WxLine.Tone.WARN))
            return@buildList
        }

        // Two days without a change means nothing at the Observatory: its list is made anew at each request.
        val stale = source.region == WxRegion.JAPAN && isStale(reading, nowMs)
        val at = reading.newestReportMs
        add(
            when {
                at == null && source.region == WxRegion.JAPAN ->
                    WxLine("${report.area}: NO REPORT TIME IN THE FEED. MAY BE OLD", WxLine.Tone.WARN)
                at == null -> WxLine("${report.area}: NO REPORT TIME IN THE FEED", WxLine.Tone.DIM)
                at - nowMs > CLOCK_SLACK_MS -> WxLine(
                    "${report.area}: REPORTED ${local(at, source.region)}, AHEAD OF THIS UNIT'S CLOCK. " +
                        "AGE UNKNOWN",
                    WxLine.Tone.WARN,
                )
                stale -> WxLine(
                    "${report.area}: STALE. LAST REPORT ${local(at, source.region)}, ${age(nowMs - at)}",
                    WxLine.Tone.WARN,
                )
                else -> WxLine(
                    "${report.area}: REPORTED ${local(at, source.region)}, ${age(nowMs - at)}",
                    WxLine.Tone.BRIGHT,
                )
            },
        )
        if (!reading.complete) {
            add(WxLine("PART OF THIS FEED CAN'T BE READ. MORE MAY BE IN FORCE", WxLine.Tone.WARN))
        }

        // "Elsewhere" is a statement about where the unit is. With an old or a rough position, or none, it can't be
        // made, and every warning counts as one for here.
        val placed = !state.positionRough && state.positionAtMs?.let { nowMs - it <= STALE_POSITION_MS } ?: false
        val (elsewhere, here) = reading.alerts.partition { placed && it.here == false }
        here.forEach { add(line(it, WxLine.Tone.ALARM)) }
        when {
            here.isNotEmpty() -> Unit
            // The old answer stays on the screen while a new one is fetched; a verdict on it doesn't.
            state.loading -> Unit
            !reading.complete -> Unit
            stale -> add(WxLine("NONE LISTED IN A STALE REPORT. STATE UNKNOWN", WxLine.Tone.WARN))
            state.readAtMs?.let { nowMs - it > STALE_READING_MS } ?: true ->
                add(WxLine("NONE LISTED WHEN LAST READ. STATE UNKNOWN", WxLine.Tone.WARN))
            elsewhere.isNotEmpty() -> add(WxLine("NONE REPORTED FOR YOUR POSITION", WxLine.Tone.BRIGHT))
            source.coverage == AlertCoverage.OFFICIAL ->
                add(WxLine("NO WARNINGS IN FORCE. ${source.note}", WxLine.Tone.BRIGHT))
            else -> add(WxLine("NO WARNINGS REPORTED", WxLine.Tone.BRIGHT))
        }
        if (elsewhere.isNotEmpty()) {
            add(WxLine("ELSEWHERE IN ${report.area}:", WxLine.Tone.DIM))
            elsewhere.forEach { add(line(it, WxLine.Tone.WARN)) }
        }
    }

    private fun line(alert: WxAlert, tone: WxLine.Tone): WxLine {
        val where = if (alert.where.isEmpty()) "" else ": " + alert.where.joinToString()
        return WxLine(alert.name + where, tone, alert.level)
    }

    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)

    private fun clock(ms: Long, zone: ZoneId): String = CLOCK.format(Instant.ofEpochMilli(ms).atZone(zone))

    /** The report's time as the place it is about has it. */
    private fun local(ms: Long, region: WxRegion): String =
        if (region == WxRegion.JAPAN) clock(ms, ZoneId.of("Asia/Tokyo")) + " JST"
        else clock(ms, ZoneId.of("Asia/Hong_Kong")) + " HKT"

    fun age(ms: Long): String {
        val minutes = ms / 60_000
        return when {
            minutes < 1 -> "JUST NOW"
            minutes < 60 -> "$minutes MIN AGO"
            minutes < 48 * 60 -> "${minutes / 60} H AGO"
            else -> "${minutes / (24 * 60)} D AGO"
        }
    }
}
