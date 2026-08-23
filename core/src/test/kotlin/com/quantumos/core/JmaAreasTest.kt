package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * The JMA area resolver, checked against real city coordinates.
 *
 * THIS TEST IS THE POINT, NOT A FORMALITY. The bounding boxes were written from geography, and a box
 * that is slightly wrong does not fail loudly — it resolves to a NEIGHBOURING prefecture and shows
 * that prefecture's warnings, which look exactly as authoritative as the right ones. There is no
 * way to eyeball 50 overlapping boxes and know they are correct. So every one that matters is pinned
 * to a city whose position is not in dispute.
 *
 * Same discipline as the Orbital assertion from Phase 32, and the lesson from it applies here too:
 * the assertion is only as good as the geography in it, so these are capital cities and major ports
 * rather than clever edge cases.
 */
class JmaAreasTest {

    private fun areaAt(lat: Double, lon: Double) = JmaAreas.resolve(lat, lon)

    @Test
    fun `the major cities resolve to their own prefecture`() {
        val cities = listOf(
            Triple("Osaka", 34.6937 to 135.5023, "270000"),
            Triple("Kyoto", 35.0116 to 135.7681, "260000"),
            Triple("Otsu", 35.0045 to 135.8686, "250000"),
            Triple("Nagoya", 35.1815 to 136.9066, "230000"),
            Triple("Gifu", 35.4233 to 136.7606, "210000"),
            Triple("Tsu", 34.7303 to 136.5086, "240000"),
            Triple("Kobe", 34.6901 to 135.1955, "280000"),
            Triple("Nara", 34.6851 to 135.8048, "290000"),
            Triple("Wakayama", 34.2261 to 135.1675, "300000"),
            Triple("Sendai", 38.2682 to 140.8694, "040000"),
            Triple("Hiroshima", 34.3853 to 132.4553, "340000"),
            Triple("Fukuoka", 33.5904 to 130.4017, "400000"),
            Triple("Niigata", 37.9161 to 139.0364, "150000"),
            Triple("Naha", 26.2124 to 127.6809, "471000"),
            Triple("Kanazawa", 36.5613 to 136.6562, "170000"),
            Triple("Matsuyama", 33.8416 to 132.7657, "380000"),
            Triple("Kagoshima", 31.5966 to 130.5571, "460100"),
            Triple("Nagasaki", 32.7503 to 129.8779, "420000"),
            Triple("Kumamoto", 32.8032 to 130.7079, "430000"),
            Triple("Okayama", 34.6551 to 133.9195, "330000"),
            Triple("Shizuoka", 34.9756 to 138.3828, "220000"),
            Triple("Nagano", 36.6485 to 138.1950, "200000"),
            Triple("Aomori", 40.8244 to 140.7400, "020000"),
            Triple("Akita", 39.7186 to 140.1024, "050000"),
            Triple("Tottori", 35.5011 to 134.2350, "310000"),
            Triple("Matsue", 35.4723 to 133.0505, "320000"),
            Triple("Yamaguchi", 34.1859 to 131.4706, "350000"),
            Triple("Tokushima", 34.0658 to 134.5593, "360000"),
            Triple("Takamatsu", 34.3401 to 134.0434, "370000"),
            Triple("Kochi", 33.5597 to 133.5311, "390000"),
            Triple("Saga", 33.2494 to 130.2988, "410000"),
            Triple("Oita", 33.2382 to 131.6126, "440000"),
            Triple("Miyazaki", 31.9077 to 131.4202, "450000"),
            Triple("Fukui", 36.0652 to 136.2216, "180000"),
            Triple("Toyama", 36.6953 to 137.2113, "160000"),
            Triple("Kofu", 35.6642 to 138.5684, "190000"),
            Triple("Maebashi", 36.3895 to 139.0634, "100000"),
            Triple("Utsunomiya", 36.5658 to 139.8836, "090000"),
            Triple("Mito", 36.3418 to 140.4468, "080000"),
            Triple("Saitama", 35.8617 to 139.6455, "110000"),
            Triple("Chiba", 35.6074 to 140.1065, "120000"),
            Triple("Yokohama", 35.4437 to 139.6380, "140000"),
            Triple("Morioka", 39.7036 to 141.1527, "030000"),
            Triple("Yamagata", 38.2404 to 140.3633, "060000"),
            Triple("Fukushima", 37.7503 to 140.4676, "070000"),
        )
        cities.forEach { (name, pos, expected) ->
            val area = areaAt(pos.first, pos.second)
            assertNotNull(area, "$name resolved to nothing")
            assertEquals(expected, area.code, "$name resolved to ${area.label}")
        }
    }

    @Test
    fun `Tokyo resolves to Tokyo across the whole city`() {
        /*
         * THE TEST THAT SHOULD HAVE EXISTED FIRST, and the reason the rest of this file grew.
         *
         * The capitals sweep used ONE coordinate per prefecture, and for Tokyo it used
         * 35.6895/139.6917 — which sits 0.008 degrees, about 700 metres, west of where Chiba's box
         * began. Chiba was tested first, so **Tokyo Station, Shinjuku, Shibuya, Ginza, Asakusa and
         * Haneda all resolved to CHIBA** and the one point representing the largest city in the
         * country was the one point in it that happened to pass.
         *
         * The Director found it by standing in Tokyo and seeing no prefecture named. A test can be
         * lucky; a test of one point per region is lucky often. Density is the fix, not a number.
         */
        val tokyo = listOf(
            "Tokyo Station" to (35.6812 to 139.7671),
            "Shinjuku" to (35.6896 to 139.7006),
            "Shibuya" to (35.6580 to 139.7016),
            "Ginza" to (35.6717 to 139.7650),
            "Asakusa" to (35.7148 to 139.7967),
            "Kasai, far east" to (35.6636 to 139.8730),
            "Adachi, far north" to (35.7750 to 139.8046),
            "Haneda, far south" to (35.5494 to 139.7798),
            "Tachikawa, Tama" to (35.6939 to 139.4197),
            "Hachioji, far west" to (35.6664 to 139.3160),
        )
        tokyo.forEach { (name, pos) ->
            val area = areaAt(pos.first, pos.second)
            assertNotNull(area, "$name resolved to nothing")
            assertEquals("130000", area.code, "$name resolved to ${area.label}")
        }
    }

    @Test
    fun `Tokyo does not swallow the prefectures around it`() {
        // The other half of the same fix. Tokyo is now tested BEFORE its neighbours, so its bounds
        // are the ones that have to be tight -- and a box drawn generously to catch all of Tokyo
        // would take Kawaguchi, Kawasaki and Funabashi with it.
        val neighbours = listOf(
            Triple("Kawasaki", 35.5308 to 139.7029, "140000"),
            Triple("Kawaguchi", 35.8078 to 139.7241, "110000"),
            Triple("Saitama", 35.8617 to 139.6455, "110000"),
            Triple("Funabashi", 35.6947 to 139.9825, "120000"),
            Triple("Kashiwa", 35.8676 to 139.9758, "120000"),
            Triple("Yokohama", 35.4437 to 139.6380, "140000"),
        )
        neighbours.forEach { (name, pos, expected) ->
            val area = areaAt(pos.first, pos.second)
            assertNotNull(area, "$name resolved to nothing")
            assertEquals(expected, area.code, "$name resolved to ${area.label}")
        }
    }

    @Test
    fun `second cities resolve too, not only prefectural capitals`() {
        // A capital sits near the middle of its prefecture by construction, which is exactly why a
        // capitals-only sweep is a weak test of a bounding box. These are the big cities that sit
        // near a border -- Kitakyushu is across a strait from Yamaguchi and was taken by it.
        val cities = listOf(
            Triple("Kitakyushu", 33.8834 to 130.8752, "400000"),
            Triple("Shimonoseki", 33.9578 to 130.9410, "350000"),
            Triple("Himeji", 34.8154 to 134.6855, "280000"),
            Triple("Kurashiki", 34.5850 to 133.7720, "330000"),
            Triple("Hamamatsu", 34.7108 to 137.7261, "220000"),
            Triple("Toyota", 35.0824 to 137.1563, "230000"),
            Triple("Sakai", 34.5733 to 135.4830, "270000"),
        )
        cities.forEach { (name, pos, expected) ->
            val area = areaAt(pos.first, pos.second)
            assertNotNull(area, "$name resolved to nothing")
            assertEquals(expected, area.code, "$name resolved to ${area.label}")
        }
    }

    @Test
    fun `Sapporo resolves inside Hokkaido rather than falling through`() {
        // Hokkaido is the one prefecture JMA does NOT key by a single code -- it is split into
        // forecast districts -- so it is the most likely place for the derivation rule to break.
        val area = areaAt(43.0618, 141.3545)
        assertNotNull(area, "Sapporo resolved to nothing")
        assertTrue(area.code.startsWith("01"), "Sapporo resolved to ${area.code} / ${area.label}")
    }

    @Test
    fun `Amami is separated from Kagoshima mainland`() {
        // The second exception to the JIS-times-10000 rule, and it is 380km from the prefecture's
        // capital -- showing Kagoshima city's warnings there would be actively misleading.
        assertEquals("460040", areaAt(28.3775, 129.4936)?.code)   // Amami
        assertEquals("460100", areaAt(31.5966, 130.5571)?.code)   // Kagoshima city
    }

    @Test
    fun `Okinawa is not swallowed by a mainland box`() {
        assertEquals("471000", areaAt(26.2124, 127.6809)?.code)   // Naha
        assertEquals("471000", areaAt(24.3448, 124.1572)?.code)   // Ishigaki
    }

    @Test
    fun `a position outside Japan resolves to nothing`() {
        // The resolver must not be asked to guess. Anything outside the boxes is unmapped, and the
        // caller reports that rather than defaulting to a prefecture.
        assertNull(areaAt(22.3193, 114.1694))    // Hong Kong
        assertNull(areaAt(37.5665, 126.9780))    // Seoul
        assertNull(areaAt(0.0, 0.0))
    }

    @Test
    fun `the alert source for a Japanese position carries a real endpoint`() {
        val src = WxRegions.alertSourceAt(35.6895, 139.6917)     // Tokyo
        assertEquals(WxRegion.JAPAN, src.region)
        assertEquals(AlertCoverage.BEST_EFFORT, src.coverage)
        assertNotNull(src.endpoint)
        assertTrue(src.endpoint.endsWith("/130000.json"), src.endpoint)
        // The area has to be named in the note, because a mis-resolved box is otherwise invisible.
        assertTrue(src.note.contains("TOKYO"), src.note)
    }

    @Test
    fun `an unmapped Japanese position reports NONE rather than a default prefecture`() {
        // Deep ocean inside the coarse Japan region box but inside no prefecture box. Warnings for
        // the wrong end of the country would look exactly as authoritative as the right ones.
        val src = WxRegions.alertSourceAt(30.0, 138.0)
        assertEquals(WxRegion.JAPAN, src.region)
        assertEquals(AlertCoverage.NONE, src.coverage)
        assertNull(src.endpoint)
    }

    @Test
    fun `Japan never claims authoritative coverage`() {
        // The endpoint is real and undocumented. `alertsAreAuthoritative` keys off OFFICIAL, so a
        // silent Japanese feed must never read as "no warnings in force" -- only Hong Kong's
        // documented API has earned that.
        val japan = WxState(
            region = WxRegion.JAPAN,
            alertSource = WxRegions.alertSourceAt(35.6895, 139.6917),
        )
        assertTrue(!japan.alertsAreAuthoritative)

        val hk = WxState(
            region = WxRegion.HONG_KONG,
            alertSource = WxRegions.alertSourceAt(22.3193, 114.1694),
        )
        assertTrue(hk.alertsAreAuthoritative)
    }

    @Test
    fun `alertSourceAt agrees with alertSource everywhere except Japan`() {
        val positions = listOf(
            22.3193 to 114.1694,     // Hong Kong
            22.1667 to 113.5500,     // Macao
            39.9042 to 116.4074,     // Beijing
            51.5074 to -0.1278,      // London
        )
        positions.forEach { (lat, lon) ->
            val region = WxRegions.classify(lat, lon)
            assertEquals(WxRegions.alertSource(region), WxRegions.alertSourceAt(lat, lon))
        }
    }

    // ---------- the three outcomes that collapsed on hardware ----------

    @Test
    fun `fetched-and-empty, never-fetched and unreadable are three different states`() {
        // THE REGRESSION THIS EXISTS FOR. When Japan's BEST_EFFORT feed became fetchable, the panel
        // was still keyed on OFFICIAL, so all three of these fell to the same branch and printed the
        // same source note -- a label, with no verdict about warnings in it anywhere. The Director
        // reported it as "nothing shows up". Three states, three flags, asserted separately.
        val source = WxRegions.alertSourceAt(35.6895, 139.6917)   // Tokyo, BEST_EFFORT

        val checkedAndEmpty = WxState(region = WxRegion.JAPAN, alertSource = source, alertsChecked = true)
        assertTrue(checkedAndEmpty.alertsCheckedButUnofficial, "asked and answered")
        assertTrue(!checkedAndEmpty.alertsUnreadable)
        assertTrue(!checkedAndEmpty.alertsAreAuthoritative, "BEST_EFFORT never claims standing")

        val unreadable = WxState(region = WxRegion.JAPAN, alertSource = source, alertsChecked = false)
        assertTrue(unreadable.alertsUnreadable, "a source exists and we could not read it")
        assertTrue(!unreadable.alertsCheckedButUnofficial)

        // No source at all is a fourth state, and must not read as unreadable -- there was nothing
        // to read.
        val noSource = WxState(
            region = WxRegion.MACAO,
            alertSource = WxRegions.alertSource(WxRegion.MACAO),
            alertsChecked = false,
        )
        assertTrue(!noSource.alertsUnreadable)
        assertTrue(!noSource.alertsCheckedButUnofficial)
    }

    @Test
    fun `Hong Kong keeps its standing and does not gain the unofficial one`() {
        val hk = WxState(
            region = WxRegion.HONG_KONG,
            alertSource = WxRegions.alertSourceAt(22.3193, 114.1694),
            alertsChecked = true,
        )
        assertTrue(hk.alertsAreAuthoritative)
        assertTrue(!hk.alertsCheckedButUnofficial, "OFFICIAL is not also BEST_EFFORT")
    }

    // ---------- the override's reference positions ----------

    @Test
    fun `every forceable region has a position to be forced to`() {
        // The override shipped unable to do its job: the fetch bailed on a missing GPS fix before
        // the override was read, so forcing a region did nothing. It now falls back to the region's
        // reference position, which only works if every offered region actually has one.
        listOf(WxRegion.HONG_KONG, WxRegion.JAPAN, WxRegion.MACAO, WxRegion.MAINLAND_CHINA).forEach {
            assertNotNull(WxRegions.referencePosition(it), "$it has no reference position")
        }
        // ELSEWHERE is deliberately not forceable: "unsurveyed" is what AUTO already reports.
        assertNull(WxRegions.referencePosition(WxRegion.ELSEWHERE))
    }

    @Test
    fun `each reference position classifies back to its own region`() {
        // A reference position that lands in the wrong region would make the override silently
        // select something other than what the Operator picked -- and Japan's has to resolve to a
        // real prefecture rather than the sea between two.
        listOf(WxRegion.HONG_KONG, WxRegion.JAPAN, WxRegion.MACAO, WxRegion.MAINLAND_CHINA).forEach { r ->
            val (lat, lon) = WxRegions.referencePosition(r)!!
            assertEquals(r, WxRegions.classify(lat, lon), "$r reference position misclassifies")
        }
        val (jlat, jlon) = WxRegions.referencePosition(WxRegion.JAPAN)!!
        assertNotNull(JmaAreas.resolve(jlat, jlon), "the Japan reference must land in a real area")
    }

    // ---------- warning codes ----------

    @Test
    fun `an unknown warning code is reported, never dropped or guessed`() {
        // A dropped code is a warning in force that the Operator never sees. The table is explicitly
        // best-effort, so this path is the ordinary one, not an edge case.
        assertEquals("WARNING CODE 99", JmaWarningCodes.describe("99"))
        assertEquals("HEAVY RAIN WARNING", JmaWarningCodes.describe("03"))
    }

    @Test
    fun `emergency warnings are distinguishable from advisories`() {
        assertTrue(JmaWarningCodes.isEmergency("33"))
        assertTrue(!JmaWarningCodes.isEmergency("03"))
        assertTrue(JmaWarningCodes.isAdvisory("14"))
        assertTrue(!JmaWarningCodes.isAdvisory("03"))
        // A code outside every band must not claim to be any of them.
        assertTrue(!JmaWarningCodes.isEmergency("99"))
        assertTrue(!JmaWarningCodes.isAdvisory("99"))
    }
}
