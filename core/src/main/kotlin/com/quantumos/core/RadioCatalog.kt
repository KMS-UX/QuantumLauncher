package com.quantumos.core

/*
 * RADIO's station model and the playlist handling every real stream URL turns out to need.
 *
 * Pure Kotlin, no Android: URL classification and playlist parsing are text processing, so they are
 * unit-tested with zero emulator. Fetching and playback live in :radio.
 *
 * WHY THIS IS NOT JUST "A LIST OF URLS". Of the ten stations the Director supplied, only three are
 * something a media player can open directly. The rest are indirections, and getting that wrong is
 * the difference between a dial that plays and a dial that silently fails:
 *
 *  - **`.m3u8` is HLS** and the platform player handles it natively. Three entries are this.
 *  - **`.m3u` is NOT `.m3u8`.** Despite the name it is a plain-text PLAYLIST listing other URLs, and
 *    Android's MediaPlayer does not parse it — hand it one and you get an error, not audio. All six
 *    SomaFM entries are `.m3u`, so without resolution the most on-theme half of the dial would be
 *    dead. They are fetched and parsed to the stream URL inside.
 *  - **`.pls`** is the other common playlist format and is handled for the same reason.
 */

enum class RadioBand { FM, AM, WX }

/**
 * How a stream URL has to be treated before it reaches the player.
 */
enum class StreamUrlKind {
    /** Openable as-is: a raw MP3/AAC mount, or HLS (`.m3u8`), which the platform player handles. */
    DIRECT,

    /** A playlist that must be fetched and parsed first to find the real stream. */
    PLAYLIST,

    /**
     * A station's WEB PAGE, not a stream — the thing you get by copying the address bar.
     *
     * Added in round 8 because it is what an Operator naturally supplies: the Director's second list
     * gave `https://somafm.com/deepspaceone/`, a human page. Resolving it means fetching the HTML and
     * finding the playlist link inside, which is one more hop but removes the requirement that
     * whoever supplies a station already knows how to dig a stream URL out of a page.
     */
    PORTAL,

    /** Not a media URL at all. Reported rather than attempted — see [RadioStation.playable]. */
    NOT_A_STREAM,
}

data class RadioStation(
    val id: String,
    val name: String,
    val band: RadioBand,
    /** Dial position. A frequency-shaped string because the dial reads as one; it tunes nothing. */
    val dial: String,
    val url: String,
    val description: String = "",
    /** True for stations the Operator pinned from the live directory rather than bundled ones. */
    val pinned: Boolean = false,
    /**
     * Set when an entry is known not to be playable, with the reason. Kept in the catalogue and
     * shown as unavailable rather than deleted: an Operator who supplied a URL should be told why it
     * cannot be used, not silently have it disappear.
     */
    val unavailableReason: String? = null,
) {
    val kind: StreamUrlKind get() = StreamUrls.classify(url)
    val playable: Boolean get() = unavailableReason == null && kind != StreamUrlKind.NOT_A_STREAM
    /** Cleartext HTTP is blocked by default on modern Android; the app must opt the host in. */
    val isCleartext: Boolean get() = url.startsWith("http://", ignoreCase = true)
}

object StreamUrls {

    fun classify(url: String): StreamUrlKind {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".m3u8") -> StreamUrlKind.DIRECT      // HLS — the player handles it
            path.endsWith(".m3u") -> StreamUrlKind.PLAYLIST     // plain playlist — must be resolved
            path.endsWith(".pls") -> StreamUrlKind.PLAYLIST
            path.endsWith(".mp3") || path.endsWith(".aac") || path.endsWith(".ogg") -> StreamUrlKind.DIRECT
            !url.startsWith("http", ignoreCase = true) -> StreamUrlKind.NOT_A_STREAM
            // A trailing slash, or a path segment that looks like a page rather than a mount, is a
            // PORTAL. An Icecast mount is `host:8000/stream` -- no trailing slash and usually a
            // port -- so the two are distinguishable without guessing.
            path.endsWith("/") -> StreamUrlKind.PORTAL
            path.endsWith(".html") || path.endsWith(".htm") -> StreamUrlKind.PORTAL
            // Anything else with no extension: treated as DIRECT and allowed to fail at connect
            // time rather than being pre-judged. An Icecast/Shoutcast mount looks like this.
            else -> StreamUrlKind.DIRECT
        }
    }
}

object PlaylistParser {

    /**
     * Pull stream URLs out of an `.m3u` or `.pls` body, in order.
     *
     * Deliberately format-agnostic rather than branching on the file extension: servers mislabel
     * these constantly, and both formats reduce to "lines, some of which are URLs". `.pls` writes
     * `File1=<url>`; `.m3u` puts the URL on its own line with `#`-prefixed metadata around it.
     */
    fun extract(body: String): List<String> =
        body.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { line ->
                when {
                    // .pls
                    line.startsWith("File", ignoreCase = true) && line.contains('=') ->
                        line.substringAfter('=').trim()
                    // .m3u comments and directives
                    line.startsWith("#") -> null
                    else -> line
                }
            }
            .filter { it.startsWith("http", ignoreCase = true) }
            .toList()

    /** First playable entry, or null if the body held none. */
    fun firstStream(body: String): String? = extract(body).firstOrNull()
}

object PortalParser {

    /*
     * Find the playlist links on a station's web page.
     *
     * Deliberately a link scrape and not an HTML parse: all that is wanted is `href` values ending
     * in `.pls` or `.m3u`, and pulling in an HTML parser to find them would be a dependency for a
     * regex's worth of work.
     *
     * ORDERING MATTERS AND IS THE POINT. A page typically offers several qualities and several
     * transports, and the wrong pick is the difference between audio and silence:
     *   1. `.pls` before `.m3u` — both work here, but `.pls` is the more consistently well-formed.
     *   2. Anything containing `nossl` is pushed LAST. Those are the deliberately-insecure variants
     *      some stations publish for old hardware, and on Android they resolve to `http://` streams
     *      that the platform blocks outright as cleartext.
     */
    private val HREF = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    fun playlistLinks(html: String, baseUrl: String): List<String> =
        HREF.findAll(html)
            .map { it.groupValues[1].trim() }
            .filter { it.contains(".pls", true) || it.contains(".m3u", true) }
            .map { absolutise(it, baseUrl) }
            .distinct()
            .sortedWith(
                compareBy(
                    { if (it.contains("nossl", true)) 1 else 0 },
                    { if (it.contains(".pls", true)) 0 else 1 },
                )
            )
            .toList()

    fun firstPlaylist(html: String, baseUrl: String): String? =
        playlistLinks(html, baseUrl).firstOrNull()

    /** Resolve a possibly-relative href against the page it came from. */
    internal fun absolutise(href: String, baseUrl: String): String = when {
        href.startsWith("http", ignoreCase = true) -> href
        href.startsWith("//") -> "https:" + href
        href.startsWith("/") -> originOf(baseUrl) + href
        else -> baseUrl.trimEnd('/') + "/" + href
    }

    private fun originOf(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url.trimEnd('/')
        val hostEnd = url.indexOf('/', schemeEnd + 3)
        return if (hostEnd < 0) url else url.substring(0, hostEnd)
    }
}

object StreamSecurity {

    /*
     * Prefer HTTPS for a resolved stream.
     *
     * This is the most likely reason the Director's first SomaFM attempt produced no audio: the
     * `.m3u` files resolve to `http://ice*.somafm.com/...` mounts, and Android blocks cleartext
     * app-wide unless the host is opted in. The playlist parsed fine and the stream was simply never
     * allowed to open — which looks identical to a dead station from the outside.
     *
     * Upgrading is tried FIRST and the original kept as a fallback, rather than rewriting outright:
     * not every host serves TLS on the same path, and silently turning a working http mount into a
     * broken https one would trade one invisible failure for another.
     */
    fun upgrade(url: String): String =
        if (url.startsWith("http://", ignoreCase = true)) "https://" + url.removePrefix("http://")
        else url

    fun isCleartext(url: String): Boolean = url.startsWith("http://", ignoreCase = true)
}

/*
 * The bundled fallback set — the Director's own list, used when the live directory is unreachable.
 *
 * Round 8 corrections after the first on-device test:
 *  - The SomaFM entries are the station PAGES now, not `.m3u` links. The `.m3u` route produced no
 *    audio on the Fold 6; the likeliest cause is that those playlists point at `http://` mounts,
 *    which Android blocks as cleartext, so the stream was never allowed to open.
 *  - RADIO NISEKO is removed at the Director's request — its URL was a timetable API and no stream
 *    URL was found for it.
 *  - CCTV-1, NHK FM and ifeng are confirmed working on device and are unchanged.
 */
object RadioCatalog {

    val bundled: List<RadioStation> = listOf(
        // ---- FM: the SomaFM set, as PORTAL pages (Director's round-8 list). ----
        // The earlier `.m3u` links produced no audio on device. Most likely cause: those playlists
        // resolve to `http://ice*.somafm.com/...` mounts and Android blocks cleartext, so the stream
        // was never allowed to open -- indistinguishable from a dead station. These are the station
        // pages instead, resolved page -> playlist -> stream, with an HTTPS upgrade at the end.
        RadioStation("soma-seventies", "LEFT COAST 70s", RadioBand.FM, "88.1",
            "https://somafm.com/seventies/", "West-coast AM gold, pre-collapse"),
        RadioStation("soma-u80s", "UNDERGROUND 80s", RadioBand.FM, "90.3",
            "https://somafm.com/u80s/", "Synth and post-punk, transmission archive"),
        RadioStation("soma-secretagent", "SECRET AGENT", RadioBand.FM, "92.7",
            "https://somafm.com/secretagent/", "Covert-operations lounge"),
        RadioStation("soma-illstreet", "ILLINOIS STREET LOUNGE", RadioBand.FM, "94.5",
            "https://somafm.com/illstreet/", "Atomic-era easy listening"),
        RadioStation("soma-spacestation", "SPACE STATION SOMA", RadioBand.FM, "99.1",
            "https://somafm.com/spacestation/", "Orbital ambient relay"),
        RadioStation("soma-deepspaceone", "DEEP SPACE ONE", RadioBand.FM, "101.9",
            "https://somafm.com/deepspaceone/", "Deep-field drift, long range"),
        RadioStation("soma-specials", "SOMA SPECIALS", RadioBand.FM, "103.7",
            "https://somafm.com/specials/", "Irregular transmission"),
        RadioStation("soma-metal", "METAL DETECTOR", RadioBand.FM, "106.5",
            "https://somafm.com/metal/", "Heavy interference"),

        // ---- AM: the broadcast set. HLS, playable directly. All three confirmed on device. ----
        RadioStation("cctv-1", "CCTV-1", RadioBand.AM, "640",
            "https://piccpndali.v.myalicdn.com/audio/cctv1_2.m3u8", "State broadcast relay"),
        RadioStation("nhk-fm", "NHK FM", RadioBand.AM, "820",
            "https://simul2.drdi.st.nhk/live/5/joined/audio/media.m3u8", "Island service, simulcast"),
        RadioStation("ifeng", "IFENG", RadioBand.AM, "1120",
            "http://playtv-live.ifeng.com/live/06OLEEWQKN4_audio.m3u8",
            "Independent bulletin — unencrypted link"),
    )

    fun forBand(band: RadioBand, extra: List<RadioStation> = emptyList()): List<RadioStation> =
        (bundled + extra).filter { it.band == band }.sortedBy { it.dial.toDoubleOrNull() ?: 0.0 }
}
