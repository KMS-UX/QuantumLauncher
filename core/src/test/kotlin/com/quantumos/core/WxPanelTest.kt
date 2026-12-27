package com.quantumos.core

import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * What the warnings panel says, and above all what it must never say: "no warnings" when the feed was
 * old, partly unread, unreachable or still being asked.
 */
class WxPanelTest {

    private val now = OffsetDateTime.parse("2026-12-27T12:00:00+09:00").toInstant().toEpochMilli()
    private val hour = 3_600_000L
    private val zone = ZoneId.of("Asia/Tokyo")

    private val tokyo = WxRegions.alertSourceAt(35.6895, 139.6917)
    private val hongKong = WxRegions.alertSourceAt(22.3193, 114.1694)

    private fun alert(name: String, here: Boolean? = null) =
        WxAlert(name, "ADVISORY", rank = 4, where = listOf("NORTHERN IZU ISLANDS"), here = here, reportedAtMs = now)

    private fun japan(
        alerts: List<WxAlert> = emptyList(),
        reportedMs: Long? = now - hour,
        complete: Boolean = true,
        outcome: FeedOutcome = FeedOutcome.READ,
        loading: Boolean = false,
    ) = WxState(
        region = WxRegion.JAPAN,
        alertSource = tokyo,
        reports = listOf(
            WxAreaReport(
                "TOKYO", outcome,
                if (outcome == FeedOutcome.READ) FeedReading(alerts, reportedMs, complete) else null,
            ),
        ),
        loading = loading,
        readAtMs = now - 60_000,
        positionAtMs = now - 10 * 60_000,
    )

    private fun lines(state: WxState, at: Long = now) = WxPanel.lines(state, at, zone)

    private fun List<WxLine>.has(text: String) = any { text in it.text }

    /** Every wording by which the panel says that nothing is in force. */
    private fun List<WxLine>.allClear() =
        has("NO WARNINGS") || has("NONE REPORTED")

    @Test
    fun `a fresh empty feed says so, with when and where`() {
        val l = lines(japan())
        assertTrue(l.has("NO WARNINGS REPORTED"))
        assertTrue(l.has("TOKYO: REPORTED 12-27 11:00 JST, 1 H AGO"), "$l")
        assertTrue(l.has("WARNINGS READ 12-27 11:59, 1 MIN AGO"), "$l")
        assertTrue(l.has("POSITION TAKEN 10 MIN AGO"), "$l")
        assertTrue(l.has("RIVER FLOOD WARNINGS"), "what isn't checked is said")
        assertTrue(l.has("MAY BE INCOMPLETE"))
        assertFalse(l.has("IN FORCE"), "only a documented feed may claim that")
        assertTrue(l.none { it.tone == WxLine.Tone.WARN || it.tone == WxLine.Tone.ALARM }, "$l")
    }

    @Test
    fun `an old report is in the warn colour and never an all-clear`() {
        // The May list, as this unit went on showing it.
        val may = OffsetDateTime.parse("2026-05-28T10:16:00+09:00").toInstant().toEpochMilli()
        val empty = lines(japan(reportedMs = may))
        assertFalse(empty.allClear(), "$empty")
        val head = empty.single { it.text.startsWith("TOKYO:") }
        assertEquals(WxLine.Tone.WARN, head.tone)
        assertTrue("STALE" in head.text && "05-28 10:16 JST" in head.text && "213 D AGO" in head.text, head.text)
        assertTrue(empty.has("STATE UNKNOWN"))

        val listed = lines(japan(alerts = listOf(alert("HIGH WAVE ADVISORY")), reportedMs = may))
        assertTrue(listed.has("STALE") && listed.has("HIGH WAVE ADVISORY"))
    }

    @Test
    fun `stale begins after 48 hours, counted to now and not to when it was read`() {
        val state = japan(reportedMs = now - 47 * hour)
        assertFalse(lines(state).has("STALE"))
        assertTrue(lines(state, now + 2 * hour).has("STALE"))
    }

    @Test
    fun `a report with no time is not passed off as current`() {
        val l = lines(japan(reportedMs = null))
        assertEquals(WxLine.Tone.WARN, l.single { it.text.startsWith("TOKYO:") }.tone)
    }

    @Test
    fun `a report from the future means that the clock can't be trusted`() {
        assertTrue(lines(japan(reportedMs = now + 3 * hour)).has("AHEAD OF THIS UNIT'S CLOCK"))
        assertFalse(lines(japan(reportedMs = now + 60_000)).has("AHEAD"))
    }

    @Test
    fun `unreachable, unreadable and partly read are never an all-clear`() {
        for (state in listOf(
            japan(outcome = FeedOutcome.UNREACHABLE),
            japan(outcome = FeedOutcome.UNREADABLE),
            japan(complete = false),
        )) {
            val l = lines(state)
            assertFalse(l.allClear(), "$l")
            assertTrue(l.any { it.tone == WxLine.Tone.WARN }, "$l")
            assertTrue(state.alertsUnreadable)
            assertFalse(state.alertsChecked)
        }
        assertTrue(lines(japan(outcome = FeedOutcome.UNREACHABLE)).has("STATE UNKNOWN"))
        assertTrue(lines(japan(outcome = FeedOutcome.UNREADABLE)).has("CAN'T READ THE FEED"))
    }

    @Test
    fun `while a new reading is under way there is no verdict, but warnings stay on the screen`() {
        val empty = lines(japan(loading = true))
        assertFalse(empty.allClear(), "$empty")
        assertTrue(empty.has("PLEASE STANDBY"))
        assertTrue(lines(japan(alerts = listOf(alert("HIGH WAVE ADVISORY")), loading = true)).has("HIGH WAVE"))
        val hk = WxState(
            region = WxRegion.HONG_KONG, alertSource = hongKong, readAtMs = now,
            reports = listOf(WxAreaReport("HONG KONG", FeedOutcome.READ, FeedReading(emptyList(), null))),
        )
        assertTrue(hk.alertsAreAuthoritative)
        assertFalse(hk.copy(loading = true).alertsAreAuthoritative)
        assertFalse(lines(hk.copy(loading = true)).allClear())
    }

    @Test
    fun `warnings for the position come first and others are placed`() {
        val l = lines(japan(alerts = listOf(alert("HIGH WAVE ADVISORY", false), alert("STORM WARNING", true))))
        assertEquals(WxLine.Tone.ALARM, l.single { "STORM WARNING" in it.text }.tone)
        assertEquals(WxLine.Tone.WARN, l.single { "HIGH WAVE" in it.text }.tone)
        assertTrue(l.indexOfFirst { "STORM" in it.text } < l.indexOfFirst { "ELSEWHERE IN TOKYO" in it.text })
        assertTrue(l.single { "HIGH WAVE" in it.text }.text.endsWith("NORTHERN IZU ISLANDS"))
        assertFalse(l.allClear())

        assertTrue(lines(japan(alerts = listOf(alert("HIGH WAVE ADVISORY", false)))).has("NONE REPORTED FOR YOUR POSITION"))
        // Can't tell where: treated as here.
        val unsure = lines(japan(alerts = listOf(alert("HIGH WAVE ADVISORY", null))))
        assertEquals(WxLine.Tone.ALARM, unsure.single { "HIGH WAVE" in it.text }.tone)
        assertFalse(unsure.allClear())
    }

    @Test
    fun `a stale report can't clear the position either`() {
        val l = lines(japan(alerts = listOf(alert("HIGH WAVE ADVISORY", false)), reportedMs = now - 72 * hour))
        assertFalse(l.allClear(), "$l")
    }

    @Test
    fun `a reading and a position left to age are flagged`() {
        val later = lines(japan(), now + 3 * hour)
        assertEquals(WxLine.Tone.WARN, later.single { "WARNINGS READ" in it.text }.tone)
        assertTrue(later.has("YOU MAY HAVE MOVED"))
        assertFalse(later.allClear(), "$later")
        assertTrue(later.has("NONE LISTED WHEN LAST READ"))
    }

    @Test
    fun `without a position that still holds, no warning is called somewhere else's`() {
        val state = japan(alerts = listOf(alert("HIGH WAVE ADVISORY", false)))
        for (l in listOf(
            lines(state.copy(positionAtMs = now - 3 * hour)),
            lines(state.copy(positionAtMs = now - 20 * 60_000)),
            lines(state.copy(positionRough = true)),
            lines(state.copy(positionAtMs = null, regionForced = true)),
        )) {
            assertFalse(l.has("ELSEWHERE") || l.has("YOUR POSITION") && !l.has("NOT YOUR POSITION"), "$l")
            assertEquals(WxLine.Tone.ALARM, l.single { "HIGH WAVE" in it.text }.tone)
            assertFalse(l.allClear(), "$l")
        }
    }

    @Test
    fun `only Hong Kong's documented feed may say that none is in force`() {
        val l = lines(
            WxState(
                region = WxRegion.HONG_KONG, alertSource = hongKong, readAtMs = now,
                reports = listOf(WxAreaReport("HONG KONG", FeedOutcome.READ, FeedReading(emptyList(), null))),
            ),
        )
        assertTrue(l.has("NO WARNINGS IN FORCE. HONG KONG OBSERVATORY"), "$l")
        assertTrue(l.has("NO REPORT TIME IN THE FEED"))
        assertFalse(l.has("RIVER FLOOD"))
    }

    @Test
    fun `a region with no source says that, and an unread one doesn't claim to be read`() {
        val macao = WxState(region = WxRegion.MACAO, alertSource = WxRegions.alertSource(WxRegion.MACAO))
        assertTrue(lines(macao).has("NO PUBLIC ALERT SOURCE"))
        assertFalse(lines(macao).allClear())
        assertFalse(macao.alertsUnreadable, "there was nothing to read")
        assertFalse(lines(WxState()).allClear())
        assertFalse(lines(WxState(region = WxRegion.JAPAN, alertSource = tokyo)).allClear())
        assertFalse(WxState(region = WxRegion.HONG_KONG, alertSource = hongKong).alertsAreAuthoritative)
    }

    // ---------- what to fetch ----------

    private val inTokyo = WxFix(35.6895, 139.6917, atMs = now)
    private val inHongKong = WxFix(22.3193, 114.1694, atMs = now)

    @Test
    fun `the unit's own position is used, with its age`() {
        val p = assertNotNull(WxPlanner.plan(inTokyo, forced = null, handSet = null))
        assertEquals(WxRegion.JAPAN, p.region)
        assertEquals(35.6895, p.latitude)
        assertEquals(now, p.positionAtMs)
        assertFalse(p.forced)
    }

    @Test
    fun `with nothing to go by there is no plan`() {
        assertNull(WxPlanner.plan(null, null, null))
        assertNull(WxPlanner.plan(null, null, "nonsense"))
    }

    @Test
    fun `an area set by hand works with no position, and claims no forecast`() {
        val p = assertNotNull(WxPlanner.plan(null, null, "473000"))
        assertEquals(listOf("473000"), p.source.targets.map { it.office })
        assertNull(p.latitude)
    }

    @Test
    fun `a forced region is read from its own position, forecast and warnings alike`() {
        val p = assertNotNull(WxPlanner.plan(inHongKong, WxRegion.JAPAN, null))
        assertEquals(WxRegion.JAPAN, p.region)
        assertEquals(WxRegions.referencePosition(WxRegion.JAPAN), p.latitude!! to p.longitude!!)
        assertEquals(listOf("130000"), p.source.targets.map { it.office })
        assertNull(p.positionAtMs, "it isn't the unit's position")
        assertTrue(p.forced)
        assertEquals(
            listOf("016000"),
            WxPlanner.plan(inHongKong, WxRegion.JAPAN, "016000")!!.source.targets.map { it.office },
        )
    }

    @Test
    fun `forcing the region one is standing in keeps one's own position`() {
        val fukuoka = WxFix(33.5904, 130.4017, atMs = now)
        val p = assertNotNull(WxPlanner.plan(fukuoka, WxRegion.JAPAN, null))
        assertEquals(listOf("400000"), p.source.targets.map { it.office })
        assertEquals(now, p.positionAtMs)
    }

    @Test
    fun `a rough fix reads both sides of a border`() {
        val nara = WxFix(34.6851, 135.8048, atMs = now, accuracyKm = 5.0)
        val offices = WxPlanner.plan(nara, null, null)!!.source.targets.map { it.office }
        assertEquals("290000", offices.first())
        assertTrue("260000" in offices, "Kyoto's border is 4 km off")
    }

    @Test
    fun `a position good to 80 km is rough, and one good to 5 km is not`() {
        fun plan(km: Double) = WxPlanner.plan(WxFix(43.0618, 141.3545, atMs = now, accuracyKm = km), null, null)!!
        assertTrue(plan(80.0).positionRough)
        assertFalse(plan(5.0).positionRough)
    }
}
