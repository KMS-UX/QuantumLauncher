package com.quantumos.comms.link

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.NetworkCapabilities
import com.quantumos.core.WebRequest
import com.quantumos.core.WebTerminal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/*
 * FIELD TERMINAL — the socket half. All the routing, auth and parsing is in `:core/WebTerminal.kt`
 * with seventeen tests; this file is the part that cannot be unit-tested and therefore has as little
 * judgement in it as possible.
 *
 * WHY A HAND-ROLLED SERVER RATHER THAN A LIBRARY. NanoHTTPD or Ktor would be the obvious call, and
 * both are the wrong shape here: this serves exactly one page and two endpoints, has no filesystem,
 * no sessions, no routing tree and no content negotiation. The entire surface is a hundred lines,
 * and every one of the dangerous ones is already in `:core` under test. A dependency would add a
 * general-purpose HTTP stack -- with all the features this deliberately does not want -- to avoid
 * writing an accept loop.
 *
 * THE SERVER IS NEVER A BACKGROUND SERVICE. It runs while COMMS holds it open and stops when the
 * panel goes away, for the same reason the BLE net does: a field tool that quietly keeps a port
 * listening on a café network is doing something the Operator did not ask for and cannot see.
 */

enum class WebTerminalStatus { STOPPED, NO_NETWORK, RUNNING, FAILED }

data class WebTerminalState(
    val status: WebTerminalStatus = WebTerminalStatus.STOPPED,
    /** The full URL, pairing code included, ready to be encoded into a QR. Null unless RUNNING. */
    val url: String? = null,
    /** Shown so the Operator can read it out if the QR is refused. */
    val pairingCode: String? = null,
    val detail: String? = null,
    /** Browsers that have polled at least once. A count, not identities. */
    val visitors: Int = 0,
)

/**
 * @param transcript what the served page shows, newest last.
 * @param onSend called with each transmission typed in a browser.
 */
class FieldWebTerminal(
    private val context: Context,
    private val transcript: () -> List<WebTerminal.Line>,
    private val onSend: (String) -> Unit,
    private val onLog: (String) -> Unit,
) {

    private val _state = MutableStateFlow(WebTerminalState())
    val state: StateFlow<WebTerminalState> = _state.asStateFlow()

    private var server: ServerSocket? = null
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seenVisitors = mutableSetOf<String>()

    fun start() {
        if (job != null) return

        val address = localAddress()
        if (address == null) {
            // Reported as its own state, not as a failure. A unit with no Wi-Fi has nothing to serve
            // ON, which is a fact the Operator can act on -- join a network -- rather than a fault.
            _state.value = WebTerminalState(
                status = WebTerminalStatus.NO_NETWORK,
                detail = "NO LOCAL NETWORK — JOIN WI-FI TO SERVE",
            )
            return
        }

        /*
         * A FRESH PAIRING CODE EVERY START. A URL screenshotted or shared yesterday is dead today,
         * which is the whole reason the code is regenerated rather than persisted -- an Operator who
         * showed the QR to someone in a café has not given them permanent access to the unit.
         *
         * `SecureRandom`, not `Random`: this is the only thing standing between the terminal and
         * everyone else on the subnet, and a predictable code is no code.
         */
        val entropy = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val code = WebTerminal.pairingCode(entropy)

        val socket = runCatching { ServerSocket(WebTerminal.DEFAULT_PORT) }.getOrElse { e ->
            _state.value = WebTerminalState(
                status = WebTerminalStatus.FAILED,
                detail = "PORT ${WebTerminal.DEFAULT_PORT} UNAVAILABLE (${e.javaClass.simpleName})",
            )
            onLog("Field terminal: could not open port ${WebTerminal.DEFAULT_PORT}.")
            return
        }
        server = socket
        seenVisitors.clear()

        val url = "http://${address.hostAddress}:${WebTerminal.DEFAULT_PORT}/" +
            "?${WebTerminal.TOKEN_PARAM}=$code"

        _state.value = WebTerminalState(
            status = WebTerminalStatus.RUNNING,
            url = url,
            pairingCode = code,
        )
        onLog("Field terminal serving at $url")

        job = scope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                // Each connection on its own coroutine: a browser that opens a socket and says
                // nothing must not stop the next one being served.
                launch { serve(client, code) }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        runCatching { server?.close() }
        server = null
        seenVisitors.clear()
        if (_state.value.status == WebTerminalStatus.RUNNING) {
            onLog("Field terminal stopped.")
        }
        _state.value = WebTerminalState()
    }

    private fun serve(client: Socket, code: String) {
        runCatching {
            client.use { sock ->
                // A client that connects and stalls holds a coroutine; the timeout bounds it. Short,
                // because everything this serves is one small request from a page on the same LAN.
                sock.soTimeout = SOCKET_TIMEOUT_MS

                val input = sock.getInputStream()
                val buffer = ByteArray(MAX_REQUEST_BYTES)
                var read = 0
                // Read until the headers end, or the cap. A request bigger than this is not from our
                // page, and refusing it flatly is better than growing a buffer for whoever asked.
                while (read < buffer.size) {
                    val n = input.read(buffer, read, buffer.size - read)
                    if (n <= 0) break
                    read += n
                    val text = String(buffer, 0, read, Charsets.UTF_8)
                    if ("\r\n\r\n" in text) {
                        // A POST body may still be arriving. One more short read covers the small
                        // form bodies this page sends; anything larger is refused by the cap anyway.
                        if (text.startsWith("POST") && text.substringAfter("\r\n\r\n").isEmpty()) {
                            val extra = runCatching {
                                input.read(buffer, read, buffer.size - read)
                            }.getOrDefault(-1)
                            if (extra > 0) read += extra
                        }
                        break
                    }
                }

                val raw = String(buffer, 0, read.coerceAtLeast(0), Charsets.UTF_8)
                val request: WebRequest? = WebTerminal.parseRequest(raw)
                val response = WebTerminal.route(
                    request = request,
                    token = code,
                    unitCallsign = _callsign,
                    transcript = transcript(),
                    onSend = onSend,
                )

                if (response.status == 200 && request?.path == "/") {
                    // Counted per address, so a page polling every 1.5s is one visitor rather than
                    // forty. Addresses are counted and not displayed: the Operator wants to know
                    // that someone is reading, not who.
                    val host = sock.inetAddress?.hostAddress
                    if (host != null && seenVisitors.add(host)) {
                        _state.value = _state.value.copy(visitors = seenVisitors.size)
                        onLog("Field terminal: a browser opened the page.")
                    }
                }

                sock.getOutputStream().apply {
                    write(response.render().toByteArray(Charsets.UTF_8))
                    flush()
                }
            }
        }
    }

    /** The unit's callsign, for the page's header. Set by the owner before starting. */
    private var _callsign: String = "UNIT-0"

    fun setCallsign(callsign: String) {
        _callsign = callsign
    }

    /**
     * This unit's address on the network it is already on.
     *
     * Deliberately IPv4 and deliberately non-loopback: the URL has to be typeable and reachable from
     * another device, and a v6 link-local address is neither. Null when there is no such network,
     * which the caller reports rather than papering over with localhost -- a URL that only works on
     * the unit itself would look like a working terminal and reach nobody.
     */
    private fun localAddress(): InetAddress? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        // Wi-Fi or Ethernet only. Serving over a cellular link would publish the unit to the
        // carrier's network, where nobody the Operator is standing next to can reach it anyway.
        val local = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!local) return null
        cm.getLinkProperties(network)
            ?.linkAddresses
            ?.map(LinkAddress::getAddress)
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isAnyLocalAddress }
    }.getOrNull()

    private companion object {
        const val SOCKET_TIMEOUT_MS = 5_000

        /** Everything this page sends is small; a larger request is not from it. */
        const val MAX_REQUEST_BYTES = 16 * 1024
    }
}
