package com.quantumos.core

import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * The warning feeds, read as they really come.
 *
 * TOKYO is cut down from https://www.jma.go.jp/bosai/warning/data/r8/130000.json as it stood on
 * 27 Dec 2026: the bulletins, codes and statuses are JMA's, with most of the towns left out.
 */
class WarningFeedsTest {

    private val none = """{"status":"発表警報・注意報はなし"}"""

    private fun area(code: String, vararg kinds: String) =
        """{"areaCode":"$code","kinds":[${kinds.joinToString(",")}]}"""

    private fun kind(code: String, status: String) = """{"code":"$code","status":"$status"}"""

    private fun bulletin(type: String, at: String, districts: String, towns: String = "") =
        """{"controlDatetime":"2026-12-27T01:08:53Z","reportDatetime":"$at","infoType":"発表",""" +
            """"publishingOffice":"気象庁","headlineText":"注意報を解除します。","warning":""" +
            """{"class10Items":[$districts],"class20Items":[$towns]},"dataTypeCode":"$type"}"""

    private val tokyo = "[" + listOf(
        bulletin(
            "VPWW55", "2026-11-28T11:30:00+09:00",
            listOf(area("130010", none), area("130020", none), area("130030", kind("10", "解除"))).joinToString(","),
            listOf(area("1310400", none), area("1340100", kind("10", "解除"))).joinToString(","),
        ),
        bulletin(
            "VPWW58", "2026-12-27T03:33:00+09:00",
            listOf(area("130010", none), area("130020", kind("15", "継続")), area("130030", kind("15", "継続")))
                .joinToString(","),
            listOf(area("1310400", none), area("1336100", kind("15", "発表")), area("1340100", kind("15", "継続")))
                .joinToString(","),
        ),
        bulletin(
            "VPWW59", "2026-12-27T10:08:00+09:00",
            listOf(
                area("130010", none), area("130020", kind("16", "継続")),
                area("130040", """{"code":"16","status":"継続","additions":["うねり"]}"""),
            ).joinToString(","),
            listOf(area("1310400", none), area("1336100", kind("16", "継続"))).joinToString(","),
        ),
    ).joinToString(",") + "]"

    private fun ms(text: String) = OffsetDateTime.parse(text).toInstant().toEpochMilli()

    // ---------- JMA ----------

    @Test
    fun `every bulletin is read and lifted warnings are left out`() {
        val r = JmaFeed.read(tokyo, "130000")
        assertEquals(listOf("STRONG WIND ADVISORY", "HIGH WAVE ADVISORY"), r.alerts.map { it.name })
        assertEquals(listOf("NORTHERN IZU ISLANDS", "SOUTHERN IZU ISLANDS"), r.alerts[0].where)
        assertEquals(listOf("NORTHERN IZU ISLANDS", "OGASAWARA ISLANDS"), r.alerts[1].where)
        assertTrue(r.complete)
    }

    @Test
    fun `the feed's time is its newest bulletin's, and each warning keeps its own`() {
        val r = JmaFeed.read(tokyo, "130000")
        assertEquals(ms("2026-12-27T10:08:00+09:00"), r.newestReportMs)
        assertEquals(ms("2026-12-27T03:33:00+09:00"), r.alerts[0].reportedAtMs)
    }

    @Test
    fun `a warning is told apart by whether it covers the position`() {
        fun here(vararg towns: String) = JmaFeed.read(tokyo, "130000", towns.toSet()).alerts.map { it.here }
        assertEquals(listOf<Boolean?>(false, false), here("1310400"))           // Shinjuku
        assertEquals(listOf<Boolean?>(true, true), here("1336100"))             // Oshima
        assertEquals(listOf<Boolean?>(true, true), here("1310400", "1336100"), "either one is enough")
        // Not told where, or about a town the bulletin doesn't list: it can't be ruled out.
        assertEquals(listOf<Boolean?>(null, null), here())
        assertEquals(listOf<Boolean?>(null, null), here("1310400", "1399900"))
    }

    @Test
    fun `an unknown code is listed as unknown, high up`() {
        val body = "[" + bulletin(
            "VPWW62", "2026-12-27T10:08:00+09:00",
            area("130010", kind("14", "発表"), kind("77", "発表"), kind("33", "発表")),
        ) + "]"
        val r = JmaFeed.read(body, "130000")
        assertEquals(
            listOf("EMERGENCY HEAVY RAIN WARNING", "WARNING CODE 77", "THUNDERSTORM ADVISORY"),
            r.alerts.map { it.name },
        )
        assertEquals("LEVEL NOT KNOWN", r.alerts[1].level)
    }

    @Test
    fun `a status other than lifted or none counts as in force`() {
        // JMA words a lowered warning as "from warning to advisory", and may add words of its own.
        for (status in listOf("警報から注意報", "特別警報から危険警報", "なにか新しい")) {
            val body = "[" + bulletin("VPWW55", "2026-12-27T10:08:00+09:00", area("130010", kind("10", status))) + "]"
            assertEquals(1, JmaFeed.read(body, "130000").alerts.size, status)
        }
    }

    @Test
    fun `an entry with no code that isn't nothing marks the reading incomplete`() {
        val body = "[" + bulletin(
            "VPWW55", "2026-12-27T10:08:00+09:00", area("130010", """{"status":"発表"}"""),
        ) + "]"
        val r = JmaFeed.read(body, "130000")
        assertEquals(emptyList(), r.alerts)
        assertFalse(r.complete)
    }

    @Test
    fun `a bulletin that can't be read doesn't hide the others, and is owned up to`() {
        val good = bulletin("VPWW59", "2026-12-27T10:08:00+09:00", area("130010", kind("07", "発表")))
        val r = JmaFeed.read("""[$good,{"reportDatetime":"2026-12-27T10:08:00+09:00","alerts":[]}]""", "130000")
        assertEquals(listOf("HIGH WAVE WARNING"), r.alerts.map { it.name })
        assertFalse(r.complete)
    }

    @Test
    fun `a warning listed for a town alone is still listed`() {
        val body = "[" + bulletin(
            "VPWW55", "2026-12-27T10:08:00+09:00", area("130010", none), area("1310400", kind("43", "発表")),
        ) + "]"
        assertEquals("HEAVY RAIN DANGER WARNING", JmaFeed.read(body, "130000", setOf("1310400")).alerts.single().name)
        assertEquals(true, JmaFeed.read(body, "130000", setOf("1310400")).alerts.single().here)
        assertNull(JmaFeed.read(body, "130000").alerts.single().here)
    }

    @Test
    fun `a feed of another shape is an error, never an empty list`() {
        val good = bulletin("VPWW55", "2026-12-27T10:08:00+09:00", area("130010", none))
        listOf(
            "",
            "<html>moved</html>",
            "[]",
            "{}",
            "null",
            """{"reportDatetime":"x"}""",
            // The old feed, frozen since 28 May 2026.
            """{"reportDatetime":"2026-05-28T10:16:00+09:00","areaTypes":[{"areas":[]}]}""",
            """[{"reportDatetime":"2026-12-27T10:08:00+09:00"}]""",
            """[{"warning":{"class10Items":[]}}]""",
            """[{"warning":{"class10Items":[{"areaCode":130010}]}}]""",
            "[$good",                       // cut short
            "[$good] trailing",
        ).forEach { body ->
            assertFailsWith<UnreadableFeed>(body.take(40)) { JmaFeed.read(body, "130000") }
        }
        assertEquals(emptyList(), JmaFeed.read("[$good]", "130000").alerts)
    }

    @Test
    fun `another office's file is not accepted`() {
        assertFailsWith<UnreadableFeed> { JmaFeed.read(tokyo, "140000") }
        // Offices whose districts don't share their first three digits, or whose code is a district too.
        for ((office, district) in listOf(
            "014100" to "014010", "014030" to "014030", "011000" to "011000",
            "460100" to "460030", "460040" to "460040", "474000" to "474020", "270000" to "270000",
        )) {
            val body = "[" + bulletin("VPWW55", "2026-12-27T10:08:00+09:00", area(district, none)) + "]"
            assertTrue(JmaFeed.read(body, office).complete, office)
        }
        val amami = "[" + bulletin("VPWW55", "2026-12-27T10:08:00+09:00", area("460040", none)) + "]"
        assertFailsWith<UnreadableFeed> { JmaFeed.read(amami, "460100") }
    }

    @Test
    fun `a missing report time is missing, not now`() {
        val body = "[" + bulletin("VPWW55", "soon", area("130010", kind("10", "発表"))) + "]"
        val r = JmaFeed.read(body, "130000")
        assertNull(r.newestReportMs)
        assertEquals(1, r.alerts.size)
    }

    // ---------- the codes ----------

    @Test
    fun `an unknown warning code is reported, never dropped or guessed`() {
        assertEquals("WARNING CODE 99", JmaWarningCodes.describe("99"))
        // Reserved in JMA's table, with no name yet.
        listOf("42", "45", "46", "47").forEach {
            assertEquals("WARNING CODE $it", JmaWarningCodes.describe(it))
            assertEquals("LEVEL NOT KNOWN", JmaWarningCodes.level(it))
        }
    }

    @Test
    fun `the levels of 2026 are carried only by the hazards that have them`() {
        assertEquals("LEVEL 2", JmaWarningCodes.level("29"))
        assertEquals("LEVEL 3", JmaWarningCodes.level("09"))
        assertEquals("LEVEL 4", JmaWarningCodes.level("49"))
        assertEquals("LEVEL 5", JmaWarningCodes.level("39"))
        assertEquals("WARNING", JmaWarningCodes.level("05"))
        assertEquals("EMERGENCY", JmaWarningCodes.level("35"))
        val ranks = listOf("33", "43", "03", "10").map { JmaWarningCodes.rank(it) }
        assertEquals(ranks.sorted(), ranks)
        assertEquals(4, ranks.toSet().size)
    }

    // ---------- Hong Kong ----------

    @Test
    fun `the observatory's summary is read and cancelled warnings are left out`() {
        val r = HkoFeed.read(
            """{"WTS":{"name":"Thunderstorm Warning","code":"WTS","actionCode":"EXTEND",
                "issueTime":"2026-07-01T10:00:00+08:00","updateTime":"2026-07-01T12:30:00+08:00"},
                "WHOT":{"name":"Very Hot Weather Warning","code":"WHOT","actionCode":"CANCEL",
                "updateTime":"2026-07-01T11:00:00+08:00"}}""",
        )
        assertEquals(listOf("THUNDERSTORM WARNING"), r.alerts.map { it.name })
        assertEquals(ms("2026-07-01T12:30:00+08:00"), r.newestReportMs)
    }

    @Test
    fun `an empty summary is an answer, and any other shape is not`() {
        assertEquals(FeedReading(emptyList(), null), HkoFeed.read("{}"))
        listOf("[]", "", "{", """{"error":"moved"}""", """{"WTS":{"x":1}}""", "<html>").forEach {
            assertFailsWith<UnreadableFeed>(it) { HkoFeed.read(it) }
        }
    }

    // ---------- the JSON reader ----------

    @Test
    fun `json is read strictly`() {
        assertEquals(
            mapOf("a" to listOf(1.0, -2.5, null, true, false), "b\n\"é" to emptyMap<String, Any?>()),
            MiniJson.parse(""" { "a" : [1, -2.5, null, true, false], "b\n\"\u00e9" : {} } """),
        )
        listOf("[1,]", "[1 2]", "{\"a\"}", "{a:1}", "\"open", "tru", "[1]]", "\"\\x\"", "[".repeat(5000)).forEach {
            assertFailsWith<UnreadableFeed>(it.take(20)) { MiniJson.parse(it) }
        }
    }
}
