package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * These tests exist because the difference between `.m3u` and `.m3u8` is one character and decides
 * whether six of the ten supplied stations play at all. That is exactly the kind of thing that
 * should be pinned by a test rather than remembered.
 */
class RadioCatalogTest {

    // ---------------------------------------------------------------- classification

    @Test
    fun `m3u8 is direct because the platform player speaks HLS`() {
        assertEquals(
            StreamUrlKind.DIRECT,
            StreamUrls.classify("https://simul2.drdi.st.nhk/live/5/joined/audio/media.m3u8")
        )
    }

    @Test
    fun `m3u is a playlist and must not be handed straight to the player`() {
        assertEquals(
            StreamUrlKind.PLAYLIST,
            StreamUrls.classify("https://somafm.com/m3u/deepspaceone.m3u")
        )
    }

    @Test
    fun `pls is a playlist too`() {
        assertEquals(StreamUrlKind.PLAYLIST, StreamUrls.classify("https://example.org/stream.pls"))
    }

    @Test
    fun `query strings do not defeat classification`() {
        assertEquals(
            StreamUrlKind.PLAYLIST,
            StreamUrls.classify("https://somafm.com/m3u/u80s256.m3u?token=abc")
        )
    }

    @Test
    fun `an extensionless icecast mount is treated as direct`() {
        // No extension is normal for Icecast/Shoutcast. Better to attempt and fail at connect time
        // than to pre-judge a perfectly good mount as unplayable.
        assertEquals(StreamUrlKind.DIRECT, StreamUrls.classify("https://host.example:8000/stream"))
    }

    @Test
    fun `a non-http url is not a stream`() {
        assertEquals(StreamUrlKind.NOT_A_STREAM, StreamUrls.classify("rtsp://host/live"))
    }

    // ---------------------------------------------------------------- playlist parsing

    @Test
    fun `m3u body yields its stream url and drops directives`() {
        val body = """
            #EXTM3U
            #EXTINF:-1,Deep Space One
            https://ice.somafm.com/deepspaceone-128-mp3
        """.trimIndent()
        assertEquals("https://ice.somafm.com/deepspaceone-128-mp3", PlaylistParser.firstStream(body))
    }

    @Test
    fun `pls body yields its File entries in order`() {
        val body = """
            [playlist]
            NumberOfEntries=2
            File1=https://a.example/one
            Title1=One
            File2=https://b.example/two
        """.trimIndent()
        assertEquals(
            listOf("https://a.example/one", "https://b.example/two"),
            PlaylistParser.extract(body)
        )
    }

    @Test
    fun `a playlist with no urls yields nothing rather than junk`() {
        assertNull(PlaylistParser.firstStream("#EXTM3U\n#EXTINF:-1,Nothing here\n"))
    }

    @Test
    fun `blank and whitespace lines are ignored`() {
        val body = "\n   \n#EXTM3U\n\n  https://x.example/s  \n\n"
        assertEquals(listOf("https://x.example/s"), PlaylistParser.extract(body))
    }

    // ---------------------------------------------------------------- the supplied catalogue

    @Test
    fun `every bundled station is either playable or carries a reason`() {
        // The rule that keeps a broken entry honest: it may be unplayable, but never unexplained.
        for (s in RadioCatalog.bundled) {
            assertTrue(
                s.playable || s.unavailableReason != null,
                "${s.name} is unplayable with no reason given"
            )
        }
    }

    @Test
    fun `the somafm entries are portals and are resolved before playback`() {
        val soma = RadioCatalog.bundled.filter { it.id.startsWith("soma-") }
        assertEquals(8, soma.size)
        assertTrue(soma.all { it.kind == StreamUrlKind.PORTAL })
    }

    @Test
    fun `a station page is a portal and an icecast mount is not`() {
        assertEquals(StreamUrlKind.PORTAL, StreamUrls.classify("https://somafm.com/deepspaceone/"))
        assertEquals(StreamUrlKind.DIRECT, StreamUrls.classify("https://ice1.somafm.com/dsone-128-mp3"))
    }

    @Test
    fun `portal parser finds playlist links and makes them absolute`() {
        val html = """
            <a href="/deepspaceone130.pls">128k MP3</a>
            <a href="https://somafm.com/nossl/deepspaceone.pls">no ssl</a>
            <a href="deepspaceone.m3u">m3u</a>
            <a href="/about.html">about</a>
        """.trimIndent()
        val links = PortalParser.playlistLinks(html, "https://somafm.com/deepspaceone/")
        assertTrue(links.isNotEmpty())
        assertTrue(links.all { it.startsWith("https://") })
        assertFalse(links.any { it.endsWith("about.html") })
    }

    @Test
    fun `portal parser puts nossl variants last`() {
        // Those are the deliberately-insecure variants; on Android they resolve to cleartext
        // streams the platform blocks, so preferring them would reintroduce the original failure.
        val html = """
            <a href="https://somafm.com/nossl/dsone.pls">a</a>
            <a href="https://somafm.com/dsone130.pls">b</a>
        """.trimIndent()
        val links = PortalParser.playlistLinks(html, "https://somafm.com/deepspaceone/")
        assertFalse(links.first().contains("nossl"))
    }

    @Test
    fun `pls is preferred over m3u`() {
        val html = """<a href="/x.m3u">m</a><a href="/x.pls">p</a>"""
        assertTrue(PortalParser.firstPlaylist(html, "https://h/")!!.endsWith(".pls"))
    }

    @Test
    fun `https upgrade rewrites cleartext and leaves https alone`() {
        assertEquals("https://ice1.somafm.com/x", StreamSecurity.upgrade("http://ice1.somafm.com/x"))
        assertEquals("https://a/b", StreamSecurity.upgrade("https://a/b"))
    }

    @Test
    fun `ifeng is the only cleartext entry and is identified as such`() {
        val cleartext = RadioCatalog.bundled.filter { it.isCleartext }
        assertEquals(listOf("ifeng"), cleartext.map { it.id })
    }

    @Test
    fun `bands are sorted by dial position`() {
        val fm = RadioCatalog.forBand(RadioBand.FM)
        assertEquals(fm.map { it.dial }, fm.map { it.dial }.sortedBy { it.toDouble() })
    }
}
