package com.quantumos.core

/*
 * FIELD TERMINAL — the two-way transport that reaches anyone with a browser.
 *
 * WHERE THIS SITS. QR burst answers "talk to someone with nothing installed" in ONE direction: they
 * read a code with the camera they already have, and cannot answer without software. This is the
 * other direction. The unit serves a page; the far end opens a URL and can type back. Between them
 * they cover the Director's actual requirement — universal across PEOPLE, not just across operating
 * systems — and BLE stays the unit-to-unit link it was always right for.
 *
 * SCOPE, STATED PLAINLY BECAUSE IT IS SMALLER THAN THE FULL PROPOSAL. This serves over the network
 * the unit is ALREADY on. It does not raise a local-only hotspot. `startLocalOnlyHotspot` has an
 * awkward lifecycle, varies by OEM, and on many devices drops the unit's own connection while it
 * runs — which is a real feature but a separate one, and bolting it on here would risk the part that
 * works for the part that might. Same Wi-Fi covers a café, an office, a home, and a second unit
 * tethered to the first. The hotspot path is flagged, not faked.
 *
 * THE SECURITY PROBLEM BLE NEVER HAD, and it is the reason half this file is about a token. A GATT
 * service is reachable only within a few metres by something deliberately scanning for it. An HTTP
 * server is reachable by everything on the subnet — every device in the building, and whoever else
 * is on the café's Wi-Fi. So:
 *
 *   * A **pairing code** is required on every request. It is shown on the unit and travels in the
 *     URL the QR encodes, so the Operator never types it and an attacker on the same network cannot
 *     guess it.
 *   * The code is **regenerated every time the terminal starts**, so a URL screenshotted yesterday
 *     is dead today.
 *   * Comparison is **length-constant**, because a fast early-exit compare leaks the code one
 *     character at a time to anyone who can time it, and this is a server on an untrusted network.
 *
 * NO FILESYSTEM, EVER. There is exactly one page and one API, both built from strings in this file.
 * A server that maps a request path onto storage is one traversal bug away from serving the
 * Operator's documents to the café, and the whole class of mistake is avoided by never having the
 * capability rather than by filtering it.
 */

/** A parsed HTTP request. Only the parts this server acts on. */
data class WebRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val body: String,
)

/** A response, ready to be written to a socket. */
data class WebResponse(
    val status: Int,
    val contentType: String,
    val body: String,
) {
    /** The full HTTP/1.1 response, headers and all. */
    fun render(): String {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            else -> "Error"
        }
        val bytes = body.toByteArray(Charsets.UTF_8).size
        return buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType; charset=utf-8\r\n")
            append("Content-Length: $bytes\r\n")
            // The page holds a pairing code and a conversation; caching it anywhere is wrong.
            append("Cache-Control: no-store\r\n")
            /*
             * Locked down because this page is served over a network we do not control:
             *  - a CSP that forbids every external origin, so an injected URL cannot exfiltrate;
             *  - nosniff, so a text response cannot be re-interpreted as script;
             *  - DENY framing, so another page cannot wrap this one and read the code.
             * The page is entirely self-contained, so none of this costs anything.
             */
            append("Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; ")
            append("script-src 'unsafe-inline'; connect-src 'self'\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Connection: close\r\n\r\n")
            append(body)
        }
    }
}

object WebTerminal {

    const val DEFAULT_PORT = 8137

    /** Query parameter carrying the pairing code. */
    const val TOKEN_PARAM = "k"

    /**
     * Length of the pairing code.
     *
     * Eight characters from a 32-symbol alphabet is 40 bits. That is far beyond guessing over a LAN,
     * and short enough to read off a screen and type if the QR ever fails.
     */
    const val CODE_LENGTH = 8

    /**
     * Unambiguous alphabet: no `0`/`O`, no `1`/`I`/`L`.
     *
     * The Operator may have to read this aloud or type it from a screen, and a code that cannot be
     * transcribed reliably is a code that gets turned off.
     */
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

    /**
     * Build a pairing code from [randomBytes].
     *
     * Randomness is INJECTED rather than generated here. `:core` is deliberately clock-free and
     * generator-free so it stays deterministic under test — the same discipline that keeps
     * `FieldLinkReassembler` taking `nowMs`. The caller passes bytes from a real
     * `SecureRandom`; a test passes fixed ones.
     */
    fun pairingCode(randomBytes: ByteArray): String {
        require(randomBytes.isNotEmpty()) { "pairing code needs entropy" }
        return (0 until CODE_LENGTH)
            .map { ALPHABET[(randomBytes[it % randomBytes.size].toInt() and 0xFF) % ALPHABET.length] }
            .joinToString("")
    }

    /**
     * Compare two codes without leaking where they diverge.
     *
     * A normal `==` on strings returns as soon as it finds a difference, and over a network that
     * timing difference is measurable — an attacker recovers the code one character at a time.
     * Constant work regardless of input.
     */
    fun tokenMatches(expected: String, supplied: String?): Boolean {
        if (supplied == null) return false
        if (supplied.length != expected.length) return false
        var diff = 0
        for (i in expected.indices) diff = diff or (expected[i].code xor supplied[i].code)
        return diff == 0
    }

    /**
     * Parse a raw HTTP request.
     *
     * Deliberately minimal and deliberately strict: anything that is not a well-formed request line
     * is refused rather than half-understood. Returns null on garbage, which the caller answers with
     * a 400 — a server on an untrusted network will be probed, and probes should get a flat refusal
     * rather than a best effort.
     */
    fun parseRequest(raw: String): WebRequest? {
        val headerEnd = raw.indexOf("\r\n\r\n").takeIf { it >= 0 } ?: raw.length
        val head = raw.substring(0, headerEnd)
        val body = if (headerEnd < raw.length) raw.substring(headerEnd + 4) else ""

        val requestLine = head.lineSequence().firstOrNull()?.trim() ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null

        val method = parts[0].uppercase()
        if (method !in setOf("GET", "POST", "HEAD")) return null

        val target = parts[1]
        if (!target.startsWith("/")) return null

        val qIndex = target.indexOf('?')
        val path = if (qIndex >= 0) target.substring(0, qIndex) else target
        val queryString = if (qIndex >= 0) target.substring(qIndex + 1) else ""

        return WebRequest(
            method = method,
            path = path,
            query = parseQuery(queryString),
            body = body,
        )
    }

    fun parseQuery(queryString: String): Map<String, String> {
        if (queryString.isBlank()) return emptyMap()
        return queryString.split('&').mapNotNull { pair ->
            if (pair.isBlank()) return@mapNotNull null
            val eq = pair.indexOf('=')
            if (eq < 0) urlDecode(pair) to ""
            else urlDecode(pair.substring(0, eq)) to urlDecode(pair.substring(eq + 1))
        }.toMap()
    }

    /** Percent-decoding, plus `+` for space. Hand-rolled so `:core` keeps no Android dependency. */
    fun urlDecode(s: String): String {
        if ('%' !in s && '+' !in s) return s
        val out = StringBuilder()
        val bytes = mutableListOf<Byte>()
        var i = 0
        fun flush() {
            if (bytes.isNotEmpty()) {
                out.append(String(bytes.toByteArray(), Charsets.UTF_8))
                bytes.clear()
            }
        }
        while (i < s.length) {
            val c = s[i]
            when {
                c == '%' && i + 2 < s.length -> {
                    val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) {
                        // Collected as BYTES and decoded together: a percent-escaped multi-byte
                        // character is several escapes in a row, and decoding each one alone
                        // produces mojibake for exactly the CJK this OS routinely carries.
                        bytes.add(hex.toByte()); i += 3
                    } else { flush(); out.append(c); i++ }
                }
                c == '+' -> { flush(); out.append(' '); i++ }
                else -> { flush(); out.append(c); i++ }
            }
        }
        flush()
        return out.toString()
    }

    /** Escape text for safe interpolation into HTML or a JSON string. */
    fun escapeHtml(s: String): String = buildString {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(c)
        }
    }

    fun escapeJson(s: String): String = buildString {
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c.code < 0x20 -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
    }

    /** One line of the transcript the page shows. */
    data class Line(val from: String, val text: String, val outgoing: Boolean)

    /**
     * Route a request.
     *
     * Pure: everything it needs is a parameter and everything it does is the returned response,
     * except [onSend], which is the one side effect and is called exactly once for a valid POST.
     * That is what makes the whole surface — auth, paths, methods, encoding — testable with no
     * socket, which matters because those are precisely the parts that are dangerous to get wrong.
     */
    fun route(
        request: WebRequest?,
        token: String,
        unitCallsign: String,
        transcript: List<Line>,
        onSend: (String) -> Unit,
    ): WebResponse {
        if (request == null) return WebResponse(400, "text/plain", "MALFORMED REQUEST")

        // Auth first, before the path is even considered. A 404 that is reachable without the code
        // tells a prober which paths exist; this way every unauthenticated request looks identical.
        if (!tokenMatches(token, request.query[TOKEN_PARAM])) {
            return WebResponse(403, "text/plain", "FIELD TERMINAL — PAIRING CODE REQUIRED")
        }

        return when {
            request.path == "/" && request.method in setOf("GET", "HEAD") ->
                WebResponse(200, "text/html", page(unitCallsign, token))

            request.path == "/poll" && request.method == "GET" ->
                WebResponse(200, "application/json", transcriptJson(transcript))

            request.path == "/send" && request.method == "POST" -> {
                val text = parseQuery(request.body)["text"].orEmpty().trim()
                if (text.isEmpty()) {
                    WebResponse(400, "text/plain", "EMPTY TRANSMISSION")
                } else {
                    onSend(text)
                    WebResponse(200, "application/json", """{"ok":true}""")
                }
            }

            request.path in setOf("/", "/poll", "/send") ->
                WebResponse(405, "text/plain", "METHOD NOT ALLOWED")

            // Everything else, including anything that looks like a file path. There is no
            // filesystem behind this server at all.
            else -> WebResponse(404, "text/plain", "NO SUCH ENDPOINT")
        }
    }

    fun transcriptJson(transcript: List<Line>): String =
        transcript.joinToString(",", prefix = """{"lines":[""", postfix = "]}") {
            """{"from":"${escapeJson(it.from)}","text":"${escapeJson(it.text)}","out":${it.outgoing}}"""
        }

    /**
     * The served page.
     *
     * Self-contained by necessity, not preference: the CSP above forbids every external origin, and
     * a field tool that needs a CDN to render its own terminal is not a field tool. No frameworks,
     * no fonts fetched, no images.
     *
     * House-styled as far as a browser allows — phosphor green on CRT black, monospace, terse
     * status copy. It will not match the unit exactly (no Chakra Petch, no CRT shader) and trying to
     * fake those with web fonts and filters would cost load time on an unknown device for a
     * resemblance nobody asked for. It reads as the same family, which is the point.
     */
    fun page(unitCallsign: String, token: String): String {
        val cs = escapeHtml(unitCallsign)
        val k = escapeHtml(token)
        return """<!DOCTYPE html><html lang="en"><head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>FIELD TERMINAL / $cs</title><style>
*{box-sizing:border-box}
body{background:#020402;color:#00FF00;font-family:ui-monospace,Menlo,Consolas,monospace;
margin:0;padding:14px;font-size:15px;line-height:1.45}
h1{font-size:14px;letter-spacing:.18em;margin:0 0 2px;font-weight:700}
.sub{color:#00AA00;font-size:11px;letter-spacing:.1em;margin-bottom:12px}
#log{border:1px solid #00AA00;padding:10px;height:58vh;overflow-y:auto;margin-bottom:10px}
.l{padding:4px 0;border-left:2px solid #00AA00;padding-left:8px;margin-bottom:6px}
.who{color:#00AA00;font-size:11px;letter-spacing:.08em}
.tx{color:#00FF00}.tx.out{color:#00CC00}
form{display:flex;gap:8px}
input{flex:1;background:#020402;border:1px solid #00AA00;color:#00FF00;padding:9px;
font-family:inherit;font-size:15px}
input:focus{outline:none;border-color:#00FF00}
button{background:#020402;border:1px solid #00FF00;color:#00FF00;padding:9px 16px;
font-family:inherit;font-size:13px;font-weight:700;letter-spacing:.1em;cursor:pointer}
.warn{color:#FF3B1F;font-size:10px;letter-spacing:.06em;margin-top:10px}
</style></head><body>
<h1>FIELD TERMINAL</h1>
<div class="sub">LINKED TO $cs</div>
<div id="log"></div>
<form id="f"><input id="t" autocomplete="off" placeholder="TRANSMIT&hellip;"><button>SEND</button></form>
<div class="warn">NOT ENCRYPTED. ANYONE ON THIS NETWORK MAY BE ABLE TO READ THIS.</div>
<script>
var K="$k",log=document.getElementById("log"),seen=-1;
function esc(s){var d=document.createElement("div");d.textContent=s;return d.innerHTML}
function draw(ls){
  if(ls.length===seen)return; seen=ls.length;
  log.innerHTML=ls.map(function(l){
    return '<div class="l"><div class="who">'+esc(l.from)+(l.out?" &rsaquo;":"")+
      '</div><div class="tx'+(l.out?" out":"")+'">'+esc(l.text)+'</div></div>'}).join("");
  log.scrollTop=log.scrollHeight;
}
function poll(){
  fetch("/poll?k="+encodeURIComponent(K)).then(function(r){return r.json()})
   .then(function(d){draw(d.lines)}).catch(function(){});
}
document.getElementById("f").addEventListener("submit",function(e){
  e.preventDefault();
  var i=document.getElementById("t"),v=i.value.trim(); if(!v)return; i.value="";
  fetch("/send?k="+encodeURIComponent(K),{method:"POST",
    headers:{"Content-Type":"application/x-www-form-urlencoded"},
    body:"text="+encodeURIComponent(v)}).then(poll).catch(function(){});
});
poll(); setInterval(poll,1500);
</script></body></html>"""
    }
}
