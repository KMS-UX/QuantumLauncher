package com.quantumos.comms.satellite

import android.content.Context
import com.quantumos.core.GroundStation
import com.quantumos.core.PassPredictor
import com.quantumos.core.SatelliteRoster
import com.quantumos.core.SatellitePass
import com.quantumos.core.Tle
import com.quantumos.core.TleSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/*
 * COMMS's satellite panel — real overhead passes, replacing QSAT-ALPHA / BETA / GAMMA.
 *
 * The orbital mathematics lives in :core (`Orbital.kt`, SGP4 near-Earth, physics-tested). This file
 * is only acquisition and policy: fetch orbital elements, cache them on disk, and decide when they
 * are too old to answer with.
 *
 * THE STALENESS RULE IS THE POINT, and it was the Director's explicit call. TLE error grows roughly
 * linearly with age, and a pass time computed from two-week-old elements can be minutes out — which,
 * for someone standing outside looking up, is the difference between seeing it and not. So past
 * [TleSet.MAX_AGE_DAYS] this REFUSES to predict rather than drawing pass times that have quietly
 * drifted. A tool that degrades silently is worse than one that admits it cannot answer, and that is
 * the same rule QUARK's MODEL: NOT IMPORTED and RADIO's NO ROUTE TO TRANSMITTER already follow.
 */

sealed interface TrackerState {
    data object Idle : TrackerState
    data object Fetching : TrackerState
    data class Ready(val passes: List<SatellitePass>, val ageDays: Double, val count: Int) : TrackerState

    /** Elements exist but are too old to answer with. Deliberately not a warning-and-predict. */
    data class Stale(val ageDays: Double) : TrackerState

    data class Unavailable(val reason: String) : TrackerState
}

class SatelliteTracker(private val context: Context) {

    private val cacheFile: File get() = File(context.filesDir, "tle_cache.txt")
    private val prefs get() = context.getSharedPreferences("comms_sat", Context.MODE_PRIVATE)

    /** Cached elements, or null if nothing has ever been fetched. */
    fun cached(): TleSet? {
        val f = cacheFile
        if (!f.exists()) return null
        val at = prefs.getLong(KEY_FETCHED_AT, 0L)
        if (at == 0L) return null
        val text = runCatching { f.readText() }.getOrNull() ?: return null
        val tles = Tle.parseList(text).filter { SatelliteRoster.isWatched(it.name) }
        return if (tles.isEmpty()) null else TleSet(tles, at)
    }

    /**
     * Fetch fresh elements for the watched groups.
     *
     * Groups are fetched separately and CONCATENATED before parsing: if one group's endpoint is down
     * the other still yields satellites, so a partial answer beats none. Only the watched names are
     * kept — the full feeds are thousands of objects and the panel tracks six.
     */
    suspend fun refresh(nowMs: Long): TrackerState = withContext(Dispatchers.IO) {
        val bodies = SatelliteRoster.CATALOG_GROUPS.mapNotNull { group ->
            fetchText("https://celestrak.org/NORAD/elements/gp.php?GROUP=$group&FORMAT=tle")
        }
        if (bodies.isEmpty()) {
            return@withContext TrackerState.Unavailable("NO ROUTE TO ELEMENT SOURCE")
        }
        val text = bodies.joinToString("\n")
        val watched = Tle.parseList(text).filter { SatelliteRoster.isWatched(it.name) }
        if (watched.isEmpty()) {
            return@withContext TrackerState.Unavailable("ELEMENT SOURCE HELD NO TRACKED OBJECTS")
        }
        runCatching {
            cacheFile.writeText(text)
            prefs.edit().putLong(KEY_FETCHED_AT, nowMs).apply()
        }
        TrackerState.Ready(emptyList(), 0.0, watched.size)
    }

    /**
     * Predict passes from whatever is cached.
     *
     * Returns [TrackerState.Stale] rather than a degraded prediction — see the file header.
     */
    fun predict(station: GroundStation, nowMs: Long, hours: Int = 24): TrackerState {
        val set = cached() ?: return TrackerState.Unavailable("NO ELEMENTS — ACQUIRE FIRST")
        if (set.isStale(nowMs)) return TrackerState.Stale(set.ageDays(nowMs))

        val passes = set.tles
            .flatMap { PassPredictor.predict(it, station, nowMs, hours) }
            .sortedBy { it.startEpochMs }
        return TrackerState.Ready(passes, set.ageDays(nowMs), set.tles.size)
    }

    private fun fetchText(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "QuantumOS-Comms/1.0")
        }
        conn.inputStream.use { it.readNBytes(4 shl 20).toString(Charsets.UTF_8) }
    }.getOrNull()

    private companion object { const val KEY_FETCHED_AT = "tle_fetched_at" }
}
