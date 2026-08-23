package com.quantumos.radio.stream

import android.content.Context
import com.quantumos.core.AlertCoverage
import com.quantumos.core.RadioBand
import com.quantumos.core.RadioStation
import com.quantumos.core.WxAlert
import com.quantumos.core.WxReading
import com.quantumos.core.WxRegions
import com.quantumos.core.WxState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/*
 * RADIO's network layer: the live station directory, the Operator's pinned set, and the WX band.
 *
 * No new dependency. JSON comes from `org.json`, which is part of Android; HTTP from
 * `HttpURLConnection`. Adding a client library here would buy nothing these three endpoints need.
 */

private const val TIMEOUT_MS = 8_000

private suspend fun fetch(url: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            // Radio Browser asks callers to identify themselves; a generic agent gets rate-limited.
            setRequestProperty("User-Agent", "QuantumOS-Radio/1.0")
            setRequestProperty("Accept", "application/json")
        }
        conn.inputStream.use { it.readNBytes(1 shl 20).toString(Charsets.UTF_8) }
    }.getOrNull()
}

// -------------------------------------------------------------------------------------------------
// Live directory
// -------------------------------------------------------------------------------------------------

/*
 * Radio Browser — the open, key-free community station directory.
 *
 * The Director's call was "live directory, with the bundled list as fallback if it goes down". That
 * fallback is not a catch block here: the bundled catalogue is ALWAYS present in the band lists, and
 * a directory search only ever ADDS to what is on the dial. So a directory outage costs the Operator
 * a search box, never a working station -- which is the behaviour a field unit needs.
 */
object RadioDirectory {

    private const val BASE = "https://all.api.radio-browser.info/json/stations/search"

    suspend fun search(query: String, limit: Int = 25): List<RadioStation> {
        if (query.isBlank()) return emptyList()
        val url = BASE +
            "?name=" + URLEncoder.encode(query.trim(), "UTF-8") +
            "&limit=$limit&hidebroken=true&order=clickcount&reverse=true"
        val body = fetch(url) ?: return emptyList()
        return runCatching { parse(body) }.getOrDefault(emptyList())
    }

    private fun parse(body: String): List<RadioStation> {
        val arr = JSONArray(body)
        val out = mutableListOf<RadioStation>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            // `url_resolved` is the directory's own already-followed URL and is preferred: it skips
            // a redirect hop and is more often a direct mount than the submitted `url`.
            val stream = o.optString("url_resolved").ifBlank { o.optString("url") }
            if (stream.isBlank()) continue
            val name = o.optString("name").trim().ifBlank { "UNNAMED" }
            val country = o.optString("country").trim()
            val codec = o.optString("codec").trim()
            val bitrate = o.optInt("bitrate")
            out += RadioStation(
                id = "rb-" + o.optString("stationuuid").ifBlank { name.hashCode().toString() },
                name = name.uppercase(),
                band = RadioBand.FM,
                dial = "--",
                url = stream,
                description = listOf(country, codec, if (bitrate > 0) "${bitrate}k" else "")
                    .filter { it.isNotBlank() }.joinToString(" · "),
                pinned = false,
            )
        }
        return out
    }
}

/*
 * The Operator's own stations, persisted.
 *
 * This is the Director's "pin what you have actually heard working" answer to the bundled-list
 * problem: rather than either of us guessing at stream URLs, the offline set fills itself with
 * stations that were confirmed playing on this device.
 *
 * Stored as JSON in preferences rather than a database: it is a short list of five fields, and a
 * Room table for it would be more machinery than the data.
 */
class PinnedStations(context: Context) {

    private val prefs = context.getSharedPreferences("radio_pinned", Context.MODE_PRIVATE)

    fun load(): List<RadioStation> = runCatching {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            RadioStation(
                id = o.optString("id"),
                name = o.optString("name"),
                band = runCatching { RadioBand.valueOf(o.optString("band")) }.getOrDefault(RadioBand.FM),
                dial = o.optString("dial", "--"),
                url = o.optString("url"),
                description = o.optString("description"),
                pinned = true,
            )
        }
    }.getOrDefault(emptyList())

    fun pin(station: RadioStation): List<RadioStation> {
        val current = load().toMutableList()
        if (current.none { it.id == station.id }) current += station.copy(pinned = true)
        save(current)
        return current
    }

    fun unpin(id: String): List<RadioStation> {
        val next = load().filterNot { it.id == id }
        save(next)
        return next
    }

    private fun save(list: List<RadioStation>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id).put("name", s.name).put("band", s.band.name)
                    .put("dial", s.dial).put("url", s.url).put("description", s.description)
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object { const val KEY = "stations" }
}

// -------------------------------------------------------------------------------------------------
// WX
// -------------------------------------------------------------------------------------------------

object WeatherClient {

    /**
     * Fetch the forecast for a position, and the region's alerts if a source exists.
     *
     * The two halves fail INDEPENDENTLY on purpose: a forecast that arrives while the alert feed is
     * down is still worth showing, and the alert panel says separately that it could not be reached.
     * Collapsing both into one failure would throw away the half that worked.
     */
    suspend fun load(latitude: Double, longitude: Double): WxState {
        val region = WxRegions.classify(latitude, longitude)
        val source = WxRegions.alertSource(region)

        val forecastBody = fetch(WxRegions.forecastEndpoint(latitude, longitude))
        val reading = forecastBody?.let { runCatching { parseForecast(it) }.getOrNull() }

        var alerts = emptyList<WxAlert>()
        var error: String? = null

        if (reading == null) error = "NO FORECAST — LINK UNAVAILABLE"

        val endpoint = source.endpoint
        if (source.coverage == AlertCoverage.OFFICIAL && endpoint != null) {
            val alertBody = fetch(endpoint)
            if (alertBody == null) {
                // Reported separately, and NOT as an empty alert list -- "cannot see" must never
                // render the same as "nothing in force".
                error = listOfNotNull(error, "ALERT FEED UNREACHABLE").joinToString(" · ")
            } else {
                alerts = runCatching { parseHkoWarnings(alertBody) }.getOrDefault(emptyList())
            }
        }

        return WxState(
            region = region,
            reading = reading,
            alerts = alerts,
            alertSource = source,
            error = error,
            loading = false,
        )
    }

    private fun parseForecast(body: String): WxReading? {
        val cur = JSONObject(body).optJSONObject("current") ?: return null
        return WxReading(
            temperatureC = cur.optDouble("temperature_2m", Double.NaN).takeIf { !it.isNaN() } ?: return null,
            feelsLikeC = cur.optDouble("apparent_temperature", 0.0),
            humidityPercent = cur.optInt("relative_humidity_2m"),
            precipitationMm = cur.optDouble("precipitation", 0.0),
            pressureHpa = cur.optDouble("surface_pressure", 0.0),
            windKph = cur.optDouble("wind_speed_10m", 0.0),
            windDirectionDeg = cur.optInt("wind_direction_10m"),
            conditionCode = cur.optInt("weather_code", -1),
        )
    }

    /*
     * The Hong Kong Observatory warning summary is an object keyed by warning code, each entry
     * carrying a name and an action. Entries whose action is CANCEL are warnings being LIFTED and
     * are dropped -- listing them would show a cancelled typhoon signal as though it were in force.
     */
    private fun parseHkoWarnings(body: String): List<WxAlert> {
        val root = JSONObject(body)
        val out = mutableListOf<WxAlert>()
        for (key in root.keys()) {
            val o = root.optJSONObject(key) ?: continue
            val action = o.optString("actionCode").uppercase()
            if (action == "CANCEL") continue
            val name = o.optString("name").ifBlank { key }
            val code = o.optString("code")
            out += WxAlert(
                name = name.uppercase(),
                level = code.ifBlank { action }.uppercase(),
                issuedAt = o.optString("updateTime"),
            )
        }
        return out
    }
}
