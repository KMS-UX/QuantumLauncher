package com.quantumos.radio.stream

import android.content.Context
import com.quantumos.core.AlertTarget
import com.quantumos.core.FeedOutcome
import com.quantumos.core.HkoFeed
import com.quantumos.core.JmaFeed
import com.quantumos.core.RadioBand
import com.quantumos.core.RadioStation
import com.quantumos.core.WxAreaReport
import com.quantumos.core.WxPlan
import com.quantumos.core.WxReading
import com.quantumos.core.WxRegions
import com.quantumos.core.WxState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
     * Fetch the forecast for a plan, and the warnings of every area it names.
     *
     * They fail INDEPENDENTLY on purpose: a forecast that arrives while a warning feed is down is still
     * worth showing, and each feed says separately that it could not be reached or read. What to ask
     * for is decided in :core ([com.quantumos.core.WxPlanner]), and so is what the answers mean.
     *
     * The requests run side by side, so that two areas near a border take no longer than one.
     */
    suspend fun load(plan: WxPlan): WxState = coroutineScope {
        val latitude = plan.latitude
        val longitude = plan.longitude
        val forecast = async {
            if (latitude == null || longitude == null) null
            else fetch(WxRegions.forecastEndpoint(latitude, longitude))
                ?.let { runCatching { parseForecast(it) }.getOrNull() }
        }
        val reports = plan.source.targets.map { target -> async { report(target) } }.awaitAll()
        val reading = forecast.await()

        WxState(
            region = plan.region,
            reading = reading,
            forecastError = when {
                reading != null -> null
                latitude == null || longitude == null -> "NO POSITION FIX — NO FORECAST"
                else -> "NO FORECAST — LINK UNAVAILABLE"
            },
            alertSource = plan.source,
            reports = reports,
            loading = false,
            regionForced = plan.forced,
            readAtMs = System.currentTimeMillis(),
            positionAtMs = plan.positionAtMs,
            positionRough = plan.positionRough,
        )
    }

    private suspend fun report(target: AlertTarget): WxAreaReport {
        val body = fetch(target.endpoint)
            ?: return WxAreaReport(target.label, FeedOutcome.UNREACHABLE)
        val office = target.office
        // A parse failure is NOT an empty alert list. A feed changing shape is the single most likely
        // way this breaks, and it would otherwise render as a clean "no warnings".
        val reading = runCatching {
            if (office != null) JmaFeed.read(body, office, target.towns) else HkoFeed.read(body)
        }.getOrNull() ?: return WxAreaReport(target.label, FeedOutcome.UNREADABLE)
        return WxAreaReport(target.label, FeedOutcome.READ, reading)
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
}
