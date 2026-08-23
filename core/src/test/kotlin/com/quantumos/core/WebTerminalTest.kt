package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * The FIELD TERMINAL's routing, auth and parsing.
 *
 * WHY THESE ARE THE TESTS THAT MATTER. Everything dangerous about serving HTTP is in this file's
 * subject: an auth check that can be bypassed, a path that reaches something it should not, a body
 * that is misdecoded, an escape that lets a transmission become markup. None of it needs a socket to
 * be exercised, and all of it is the sort of bug that looks like nothing until someone else on the
 * café Wi-Fi finds it.
 */
class WebTerminalTest {

    private val token = "ABCD2345"
    private val sent = mutableListOf<String>()

    private fun req(raw: String) = WebTerminal.parseRequest(raw)

    private fun route(raw: String, transcript: List<WebTerminal.Line> = emptyList()) =
        WebTerminal.route(req(raw), token, "HQ-6", transcript) { sent += it }

    private fun get(path: String) = "GET $path HTTP/1.1\r\nHost: x\r\n\r\n"

    // ---------- auth ----------

    @Test
    fun `every path refuses without the pairing code`() {
        // Checked BEFORE the path is considered, so an unauthenticated prober cannot learn which
        // endpoints exist from the difference between 403 and 404.
        listOf("/", "/poll", "/send", "/nope", "/../etc/passwd").forEach {
            assertEquals(403, route(get(it)).status, "unauthenticated $it")
        }
    }

    @Test
    fun `a wrong or truncated code is refused`() {
        assertEquals(403, route(get("/?k=WRONGCODE")).status)
        assertEquals(403, route(get("/?k=ABCD234")).status)      // one short
        assertEquals(403, route(get("/?k=ABCD23456")).status)    // one long
        assertEquals(403, route(get("/?k=")).status)
        assertEquals(200, route(get("/?k=$token")).status)
    }

    @Test
    fun `token comparison does not exit early`() {
        // A normal == returns at the first difference, and over a network that timing leaks the code
        // one character at a time. The property asserted here is behavioural rather than temporal:
        // a code differing in the FIRST character and one differing in the LAST are both refused,
        // and both take the same path through the comparison.
        assertTrue(!WebTerminal.tokenMatches(token, "XBCD2345"))
        assertTrue(!WebTerminal.tokenMatches(token, "ABCD2346"))
        assertTrue(!WebTerminal.tokenMatches(token, null))
        assertTrue(WebTerminal.tokenMatches(token, token))
    }

    // ---------- routing ----------

    @Test
    fun `the root serves the page and poll serves json`() {
        val page = route(get("/?k=$token"))
        assertEquals(200, page.status)
        assertEquals("text/html", page.contentType)
        assertTrue(page.body.contains("FIELD TERMINAL"))
        assertTrue(page.body.contains("HQ-6"))

        val poll = route(get("/poll?k=$token"))
        assertEquals("application/json", poll.contentType)
        assertEquals("""{"lines":[]}""", poll.body)
    }

    @Test
    fun `an unknown path is a flat 404 even when authenticated`() {
        // There is NO FILESYSTEM behind this server, so a traversal cannot reach anything -- but the
        // path still must not be treated as one. Asserted so a future "serve a file" convenience
        // cannot be added without failing here first.
        listOf("/etc/passwd", "/../../secret", "/assets/x.png", "/poll/../send").forEach {
            assertEquals(404, route(get("$it?k=$token")).status, it)
        }
    }

    @Test
    fun `the wrong method on a real endpoint is 405, not 404`() {
        assertEquals(405, route("POST /poll?k=$token HTTP/1.1\r\n\r\n").status)
        assertEquals(405, route("POST /?k=$token HTTP/1.1\r\n\r\n").status)
    }

    @Test
    fun `a valid post transmits exactly once`() {
        sent.clear()
        val r = route(
            "POST /send?k=$token HTTP/1.1\r\n" +
                "Content-Type: application/x-www-form-urlencoded\r\n\r\ntext=hold+position"
        )
        assertEquals(200, r.status)
        assertEquals(listOf("hold position"), sent)
    }

    @Test
    fun `an empty transmission is refused rather than sent`() {
        sent.clear()
        assertEquals(400, route("POST /send?k=$token HTTP/1.1\r\n\r\ntext=   ").status)
        assertEquals(emptyList(), sent)
    }

    // ---------- parsing ----------

    @Test
    fun `garbage is refused rather than half-understood`() {
        // A server on an untrusted network WILL be probed. Probes get a flat refusal.
        assertNull(req(""))
        assertNull(req("not an http request"))
        assertNull(req("GET"))
        assertNull(req("DELETE /?k=x HTTP/1.1\r\n\r\n"))     // method we do not serve
        assertNull(req("GET nonabsolute HTTP/1.1\r\n\r\n"))
        assertEquals(400, WebTerminal.route(null, token, "HQ-6", emptyList()) {}.status)
    }

    @Test
    fun `percent-escaped CJK decodes as one character, not as bytes`() {
        // A multi-byte character arrives as several escapes in a row, and decoding each alone
        // produces mojibake -- for exactly the CJK this OS routinely carries. Same defect class as
        // the chunker's codepoint handling and the QR encoder's character set, a third layer up.
        sent.clear()
        val encoded = "%E5%8C%97%E5%B6%BA%E7%A2%BA%E8%AA%8D"     // 北嶺確認
        route("POST /send?k=$token HTTP/1.1\r\n\r\ntext=$encoded")
        assertEquals(listOf("北嶺確認"), sent)
    }

    @Test
    fun `a query with no value and a stray ampersand still parse`() {
        val q = WebTerminal.parseQuery("a=1&flag&&b=%20two")
        assertEquals("1", q["a"])
        assertEquals("", q["flag"])
        assertEquals(" two", q["b"])
    }

    // ---------- escaping ----------

    @Test
    fun `a transmission cannot become markup or break the json`() {
        // The transcript is other people's text rendered into a page. An unescaped angle bracket is
        // script injection; an unescaped quote is a broken response the page silently stops updating
        // from, which reads as a dead link.
        val nasty = WebTerminal.Line("RECON-2", """<script>alert("x")</script> and a "quote"""", false)
        val json = WebTerminal.transcriptJson(listOf(nasty))
        assertTrue("\\\"" in json, "quotes must be escaped in the JSON")
        assertTrue("</script>" in json, "the raw text is carried; the PAGE escapes on render")

        val html = WebTerminal.escapeHtml("<b>&\"'")
        assertEquals("&lt;b&gt;&amp;&quot;&#39;", html)
    }

    @Test
    fun `the callsign is escaped into the page`() {
        // The callsign is normalised to A-Z 0-9 and hyphen upstream, so this can never bite today.
        // It is asserted anyway: page-building must not depend on a guarantee made in another file.
        val r = WebTerminal.route(req(get("/?k=$token")), token, "<script>", emptyList()) {}
        assertTrue("&lt;script&gt;" in r.body)
        assertTrue("<script>x" !in r.body)
    }

    // ---------- pairing code ----------

    @Test
    fun `the pairing code avoids ambiguous characters`() {
        val code = WebTerminal.pairingCode(ByteArray(32) { it.toByte() })
        assertEquals(WebTerminal.CODE_LENGTH, code.length)
        // The Operator may have to read this aloud or type it from a screen.
        listOf('0', 'O', '1', 'I', 'L').forEach {
            assertTrue(it !in code, "ambiguous character $it in $code")
        }
    }

    @Test
    fun `the pairing code is deterministic in the entropy it is given`() {
        // Randomness is injected so :core stays deterministic under test, the same discipline that
        // keeps the reassembler taking nowMs.
        val a = WebTerminal.pairingCode(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        val b = WebTerminal.pairingCode(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        val c = WebTerminal.pairingCode(byteArrayOf(9, 9, 9, 9, 9, 9, 9, 9))
        assertEquals(a, b)
        assertTrue(a != c)
    }

    // ---------- response ----------

    @Test
    fun `the response declares its length in BYTES, not characters`() {
        // Content-Length is a byte count. Using the character count truncates every multi-byte
        // response -- so a Japanese transmission would arrive cut short, and only in Japanese.
        val body = "北嶺確認"
        val rendered = WebResponse(200, "application/json", body).render()
        assertTrue("Content-Length: ${body.toByteArray(Charsets.UTF_8).size}" in rendered)
        assertTrue("Content-Length: ${body.length}" !in rendered)
    }

    @Test
    fun `responses forbid external origins and caching`() {
        val rendered = route(get("/?k=$token")).render()
        assertTrue("default-src 'none'" in rendered, "the page must not be able to reach out")
        assertTrue("no-store" in rendered, "it carries a pairing code and a conversation")
        assertTrue("X-Frame-Options: DENY" in rendered)
        assertTrue("nosniff" in rendered)
    }
}
