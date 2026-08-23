package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WeatherTest {

    @Test
    fun `the four operating regions are recognised`() {
        assertEquals(WxRegion.HONG_KONG, WxRegions.classify(22.3193, 114.1694))   // Hong Kong
        assertEquals(WxRegion.MACAO, WxRegions.classify(22.1667, 113.5500))       // Macao
        assertEquals(WxRegion.JAPAN, WxRegions.classify(35.6895, 139.6917))       // Tokyo
        assertEquals(WxRegion.MAINLAND_CHINA, WxRegions.classify(39.9042, 116.4074)) // Beijing
    }

    @Test
    fun `hong kong is matched before mainland china`() {
        // HK sits inside the mainland bounding box, so ordering in `classify` is load-bearing:
        // get it wrong and the one region with a real alert feed silently loses it.
        assertEquals(WxRegion.HONG_KONG, WxRegions.classify(22.3193, 114.1694))
    }

    @Test
    fun `macao is matched before mainland china`() {
        assertEquals(WxRegion.MACAO, WxRegions.classify(22.1900, 113.5400))
    }

    @Test
    fun `anywhere else is unsurveyed rather than guessed at`() {
        assertEquals(WxRegion.ELSEWHERE, WxRegions.classify(51.5074, -0.1278))    // London
    }

    @Test
    fun `only hong kong claims an official alert source`() {
        val official = WxRegion.entries
            .map { WxRegions.alertSource(it) }
            .filter { it.coverage == AlertCoverage.OFFICIAL }
        assertEquals(listOf(WxRegion.HONG_KONG), official.map { it.region })
    }

    @Test
    fun `every region without an official source explains itself`() {
        // The rule that stops an empty alert panel reading as "all clear".
        for (r in WxRegion.entries) {
            val src = WxRegions.alertSource(r)
            if (src.coverage != AlertCoverage.OFFICIAL) {
                assertTrue(src.note.isNotBlank(), "${r.name} has no note explaining the gap")
            }
        }
    }

    @Test
    fun `an endpoint only exists where coverage is real`() {
        for (r in WxRegion.entries) {
            val src = WxRegions.alertSource(r)
            if (src.coverage == AlertCoverage.NONE) {
                assertTrue(src.endpoint == null, "${r.name} claims an endpoint it cannot use")
            }
        }
    }

    @Test
    fun `forecast endpoint carries the position and every field the readout needs`() {
        val url = WxRegions.forecastEndpoint(22.3193, 114.1694)
        assertTrue(url.contains("latitude=22.3193"))
        assertTrue(url.contains("longitude=114.1694"))
        // A mistyped parameter returns a valid response with a missing field, which shows up as a
        // blank readout rather than an error -- so the field list is pinned here.
        for (field in listOf(
            "temperature_2m", "relative_humidity_2m", "apparent_temperature",
            "precipitation", "weather_code", "surface_pressure",
            "wind_speed_10m", "wind_direction_10m",
        )) {
            assertTrue(url.contains(field), "forecast query is missing $field")
        }
    }

    @Test
    fun `alerts are only authoritative when a real source answered`() {
        val hk = WxRegions.alertSource(WxRegion.HONG_KONG)
        assertTrue(WxState(region = WxRegion.HONG_KONG, alertSource = hk).alertsAreAuthoritative)
        // Same empty list, but the source could not be reached: must NOT read as "no warnings".
        assertFalse(
            WxState(region = WxRegion.HONG_KONG, alertSource = hk, error = "NO ROUTE")
                .alertsAreAuthoritative
        )
        assertFalse(
            WxState(region = WxRegion.JAPAN, alertSource = WxRegions.alertSource(WxRegion.JAPAN))
                .alertsAreAuthoritative
        )
    }

    @Test
    fun `wind bearing becomes a compass point`() {
        fun w(deg: Int) = WxReading(0.0, 0.0, 0, 0.0, 0.0, 0.0, deg, 0).windCardinal
        assertEquals("N", w(0))
        assertEquals("E", w(90))
        assertEquals("S", w(180))
        assertEquals("W", w(270))
        assertEquals("N", w(359))
        assertEquals("NW", w(315))
    }

    @Test
    fun `weather codes read in the house register`() {
        assertEquals("CLEAR", WmoCodes.describe(0))
        assertEquals("THUNDERSTORM", WmoCodes.describe(95))
        assertEquals("UNCLASSIFIED", WmoCodes.describe(4242))
    }
}
