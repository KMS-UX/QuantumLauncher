package com.quantumos.core

/*
 * FIELD NET — the wire protocol for unit-to-unit transmissions over BLE GATT.
 *
 * WHY BLE GATT, WRITTEN DOWN SO IT IS NOT RE-ARGUED. It is the only link layer a third-party app can
 * open between Android, iOS, Windows, macOS and Linux without any infrastructure in between. Every
 * faster option is single-vendor: Wi-Fi Aware and Nearby Connections are Android-only, AWDL and
 * Multipeer are Apple-only, Wi-Fi Direct excludes iOS outright. The one genuine rival is a
 * local-only hotspot carrying TCP + mDNS, which is universal and far faster — and which requires the
 * Operator to leave their network and join an SSID by hand. That is a file-transfer answer, not a
 * field-radio one, and COMMS carries short transmissions and a presence pulse.
 *
 * THE CONSTRAINT THAT SHAPED THE FORMAT, AND IT IS A TESTING ONE. There is no QuantumOS build for
 * iOS, so "test device-to-device against an iPhone" can only mean a GENERIC BLE utility on the other
 * end (nRF Connect, LightBlue — both free, both on iOS). That is only possible if a human can read
 * and hand-type the payloads, so the wire format is **printable UTF-8 text, not a packed struct**:
 *
 *     QOS1:<msgId>:<index>/<total>|<body>
 *
 * with the reassembled body being `<callsign>|<text>`. A whole one-chunk transmission is therefore
 * `QOS1:7:1/1|RECON-2|North ridge clear.` — legible in any BLE inspector, and typeable back. The
 * cost is a few bytes of header per chunk against a format nobody could debug on the hardware we
 * actually have. That trade is the reason for every odd-looking choice in this file.
 *
 * NO CLOCK IN HERE. Expiry takes `nowMs` as a parameter. Phase 32's satellite panel and every other
 * core type in this module are testable precisely because they do not read the wall clock
 * themselves, and a reassembly buffer that expires on its own would be untestable in the same way.
 */

/**
 * A complete transmission, either about to be sent or just reassembled.
 *
 * [recipient] is a callsign, or [FieldLink.BROADCAST] for everyone on the net. Defaulted, so every
 * existing call site keeps meaning what it meant: unaddressed traffic is broadcast traffic.
 *
 * ADDRESSING IS ROUTING, NOT CONFIDENTIALITY, and that distinction is the whole reason this doc
 * comment exists. BLE GATT notifies every subscriber; a frame addressed to RECON-2 is still
 * physically received by every linked unit, which simply declines to display it. Anyone running a
 * generic BLE tool reads all of it. If the Operator needs traffic that others cannot READ, that is
 * `FieldCipher` — which is already built, already AES-256-GCM, and composes with this: address with
 * the frame, conceal with the cipher.
 */
data class FieldTransmission(
    val callsign: String,
    val text: String,
    val recipient: String = FieldLink.BROADCAST,
) {
    /** True when this went to the whole net rather than to one unit. */
    val isBroadcast: Boolean get() = recipient == FieldLink.BROADCAST
}

object FieldLink {

    /**
     * Wire protocol tag.
     *
     * **QOS2 adds a recipient field.** The body went from `<callsign>|<text>` to
     * `<from>|<to>|<text>`, so a channel for one unit routes real addressed traffic instead of being
     * a view of a broadcast.
     *
     * QOS1 IS STILL ACCEPTED, and reading it as broadcast is the correct interpretation rather than
     * a courtesy: a frame from a protocol with no addressing was, by definition, sent to everyone.
     * That also keeps every hand-typed test frame in this repo's own documentation valid, and keeps
     * an older unit on the net rather than reporting it as incompatible and ignoring it.
     */
    const val PROTOCOL = "QOS2"

    /** Protocols this build can read. Ordered newest first; the first entry is what it SPEAKS. */
    val ACCEPTED_PROTOCOLS = listOf("QOS2", "QOS1")

    /**
     * Recipient meaning "everyone on the net".
     *
     * An asterisk rather than an empty field, because an empty field between two separators is
     * indistinguishable from a malformed frame, and this has to be readable by a human typing it
     * into a BLE tool.
     */
    const val BROADCAST = "*"

    /*
     * The service and its three characteristics.
     *
     * These are real random-space 128-bit UUIDs rather than aliases of the Bluetooth SIG base range,
     * which is reserved for adopted services. The leading segments spell QUANTUMOS in ASCII hex
     * (51='Q' 55='U' 41='A' 4e='N' …) — not cleverness for its own sake: these have to be recognised
     * in a scan list and hand-typed into a filter on a phone with no keyboard shortcuts.
     */
    const val SERVICE_UUID = "5155414e-5455-4d4f-5300-0000f1e1d001"

    /** Peer → unit. Written by the far end; this is how a transmission arrives. */
    const val CHAR_INBOUND_UUID = "5155414e-5455-4d4f-5300-0000f1e1d002"

    /** Unit → peer. Notified; this is how a transmission leaves. */
    const val CHAR_OUTBOUND_UUID = "5155414e-5455-4d4f-5300-0000f1e1d003"

    /** Read-only. The unit's callsign, so a peer can label the link before any traffic flows. */
    const val CHAR_CALLSIGN_UUID = "5155414e-5455-4d4f-5300-0000f1e1d004"

    /** Standard Client Characteristic Configuration descriptor — required to enable notifications. */
    const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"

    /**
     * Usable bytes in one GATT write for a negotiated [mtu].
     *
     * Three bytes go to the ATT opcode and handle. The default MTU before negotiation is 23, i.e.
     * **20 usable bytes** — small enough that chunking is the normal case rather than an edge case,
     * which is why it is built in from the start rather than bolted on when a long message fails.
     */
    fun payloadForMtu(mtu: Int): Int = (mtu - 3).coerceIn(MIN_CHUNK_BYTES, MAX_CHUNK_BYTES)

    /**
     * Floor on a chunk. The header alone runs to about 16 bytes, so anything below this leaves too
     * little body to make progress; the BLE layer must not hand us an MTU that starves the payload.
     */
    const val MIN_CHUNK_BYTES = 20

    /** Ceiling, from the largest MTU the spec allows (517). */
    const val MAX_CHUNK_BYTES = 512

    /** The longest message a unit sends or takes, in characters. A field message is a few lines. */
    const val MAX_TEXT_CHARS = 8_000

    /** Message ids wrap here. Only has to be unique among a peer's *in-flight* messages. */
    const val MSG_ID_WRAP = 1000

    /**
     * Split [tx] into wire chunks that each fit [maxChunkBytes] **bytes** of UTF-8.
     *
     * Splitting happens on the encoded bytes, not on characters, and never inside a codepoint. That
     * is not hypothetical here: this OS ships weather regions for Hong Kong, Macao, Japan and
     * mainland China, so a transmission holding CJK text is an ordinary case, and a naive
     * `chunked()` over the String would produce chunks whose byte length overruns the MTU.
     */
    fun chunkTransmission(tx: FieldTransmission, msgId: Int, maxChunkBytes: Int): List<String> {
        val budget = maxChunkBytes.coerceIn(MIN_CHUNK_BYTES, MAX_CHUNK_BYTES)
        val id = ((msgId % MSG_ID_WRAP) + MSG_ID_WRAP) % MSG_ID_WRAP
        val to = if (tx.isBroadcast) BROADCAST else FieldCallsign.normalise(tx.recipient)
        val body = "${FieldCallsign.normalise(tx.callsign)}|$to|${tx.text}".toByteArray(Charsets.UTF_8)

        // The header carries the total, and the header's own length depends on how many digits that
        // total takes -- so the count and the budget define each other. Settle it by iterating: a
        // larger assumed total can only shrink the body budget, so the count is monotone and this
        // converges in two or three passes. Bounded anyway; a protocol must not be able to hang.
        var assumedTotal = 1
        repeat(8) {
            val parts = splitBody(body, headerBytes(id, assumedTotal), budget)
            if (parts.size == assumedTotal) {
                return parts.mapIndexed { i, part ->
                    "$PROTOCOL:$id:${i + 1}/${parts.size}|" + String(part, Charsets.UTF_8)
                }
            }
            assumedTotal = parts.size
        }
        // Unreachable in practice; degrade to the last computed split rather than looping forever.
        val parts = splitBody(body, headerBytes(id, assumedTotal), budget)
        return parts.mapIndexed { i, part ->
            "$PROTOCOL:$id:${i + 1}/${parts.size}|" + String(part, Charsets.UTF_8)
        }
    }

    /**
     * Bytes consumed by `QOS2:<id>:<idx>/<total>|` at the widest index this total can reach.
     *
     * The recipient is in the BODY, not the header, so this arithmetic did not change when the
     * protocol did -- the address is chunked along with the message like any other payload.
     */
    private fun headerBytes(id: Int, total: Int): Int =
        PROTOCOL.length + 1 + id.toString().length + 1 +
            total.toString().length + 1 + total.toString().length + 1

    private fun splitBody(body: ByteArray, header: Int, budget: Int): List<ByteArray> {
        val room = (budget - header).coerceAtLeast(1)
        if (body.isEmpty()) return listOf(ByteArray(0))

        val parts = mutableListOf<ByteArray>()
        var i = 0
        while (i < body.size) {
            var end = minOf(i + room, body.size)
            // Never cut inside a multi-byte codepoint: back off while the next byte is a UTF-8
            // continuation byte (10xxxxxx). Bounded by `i + 1` so no-progress is impossible even on
            // input that is not valid UTF-8 to begin with.
            while (end > i + 1 && end < body.size && (body[end].toInt() and 0xC0) == 0x80) end--
            parts += body.copyOfRange(i, end)
            i = end
        }
        return parts
    }
}

/**
 * A unit's identity on the net.
 *
 * Constrained to `A-Z 0-9 -` so it can never collide with the `|` the frame uses as a separator, and
 * so it survives being displayed in a fixed-width phosphor log without wrapping.
 */
object FieldCallsign {

    const val MAX_LENGTH = 12

    /** Used when the Operator has not set one. Reported as-is rather than left blank. */
    const val UNSET = "UNIT-0"

    /*
     * ASCII ONLY, and this is a correction rather than a preference.
     *
     * The first cut used `isLetterOrDigit()`, which is Unicode-aware -- so a CJK callsign passed
     * normalisation unchanged and then failed validation, because the validator was asking a
     * different question. Caught by the round-trip test, not by reading the code. The two now agree
     * because they share one predicate, which is the actual fix; keeping them as two hand-written
     * character tests is how they drifted in the first place.
     *
     * Restricting to ASCII is right independently: a callsign is a radio identifier that has to
     * survive a fixed-width phosphor log and a hand-typed BLE filter, and this OS ships regions
     * where non-ASCII text in the message BODY is ordinary -- so the body carries it and the
     * identifier does not.
     */
    private fun permitted(c: Char): Boolean = c in 'A'..'Z' || c in '0'..'9' || c == '-'

    fun normalise(raw: String): String {
        val cleaned = raw.uppercase()
            .map { if (permitted(it)) it else '-' }
            .joinToString("")
            .trim('-')
            .take(MAX_LENGTH)
        return cleaned.ifEmpty { UNSET }
    }

    fun isValid(raw: String): Boolean =
        raw.isNotEmpty() && raw.length <= MAX_LENGTH && raw.all(::permitted)
}

/** What arrived when a chunk was fed to [FieldLinkReassembler]. */
sealed interface LinkEvent {
    /** A whole transmission. */
    data class Received(val tx: FieldTransmission) : LinkEvent

    /** A valid chunk of something not yet complete. */
    data class Partial(val have: Int, val total: Int) : LinkEvent

    /**
     * A message already delivered, arriving again over another link to the same unit.
     *
     * Two units that find each other end up joined twice, and each message travels both ways. It's
     * not shown again, but it still says who is at the far end of that second link.
     */
    data class Echo(val tx: FieldTransmission) : LinkEvent

    /**
     * The chunk could not be used, and why.
     *
     * A reason rather than a silent drop, and a bounded set of them rather than free text: the
     * recurring lesson from Phase 32 is that an absent thing is a state to report. A field net that
     * quietly discards malformed traffic looks exactly like a field net that is out of range.
     */
    data class Rejected(val reason: RejectReason) : LinkEvent
}

enum class RejectReason {
    /** Not a `QOS1:` frame at all — very likely a different app writing to us. */
    NOT_A_FRAME,

    /** A frame, but a protocol version this build does not speak. */
    WRONG_PROTOCOL,

    /** Right shape, unusable numbers (index past total, zero total, non-numeric). */
    MALFORMED_HEADER,

    /** More text than [FieldLink.MAX_TEXT_CHARS]. Kept, it could push every saved message out of the log. */
    TOO_LONG,

    /**
     * A chunk of a message already delivered.
     *
     * BLE write retries are ordinary, and the retry of a FINAL chunk arrives after its message is
     * complete and its buffer gone. Without this the retry looks like the first chunk of a brand new
     * message and opens a partial that can never finish -- a phantom "1/3 RECEIVING" that sits in
     * the panel until it times out. Reported rather than silently swallowed, because a flood of
     * these means the link is retrying hard and the Operator should be able to see that.
     */
    DUPLICATE,

    /** Reassembled, but the body had no callsign separator. */
    MALFORMED_BODY,
}

/** A message that began to arrive and never finished. [callsign] is null if the first chunk is missing. */
data class LostMessage(
    val peerKey: String,
    val callsign: String?,
    val have: Int,
    val total: Int,
    /** It was refused for its length, not lost on the way. */
    val tooLong: Boolean = false,
)

/**
 * Reassembles chunked transmissions, per peer.
 *
 * [peerKey] is whatever the link layer uses to tell one far end from another (a BLE device address).
 * Keeping the buffers per-peer is what lets two units talk to this one at once without their message
 * ids colliding — ids only have to be unique within one sender's in-flight set.
 */
class FieldLinkReassembler(private val ttlMs: Long = DEFAULT_TTL_MS) {

    private data class Pending(
        val total: Int,
        val parts: MutableMap<Int, String> = mutableMapOf(),
        var lastSeenMs: Long = 0L,
        var refused: Boolean = false,
        /** Kept from the first piece when the pieces themselves are let go. */
        var callsign: String? = null,
    )

    /**
     * A message already delivered, with its chunks.
     *
     * The chunks are kept because a sender that restarts begins its numbers again. The same number
     * from the same peer is a retry only if the words are the same too.
     */
    private class Done(val atMs: Long, val total: Int, val parts: Map<Int, String>) {
        /** Chunks that matched since then: retries, or the start of a new message that begins alike. */
        val repeated = mutableSetOf<Int>()
    }

    private val pending = mutableMapOf<Pair<String, Int>, Pending>()

    /** Recently completed (peer, msgId) pairs, so a retried final chunk is not read as a new message. */
    private val completed = mutableMapOf<Pair<String, Int>, Done>()

    /** Recently delivered messages by number and content, whichever link they came over. */
    private val delivered = mutableMapOf<Pair<Int, String>, Long>()

    /** Messages given up on since the last [expire]. */
    private val lost = mutableListOf<LostMessage>()

    /** Chunks still waiting on the rest of their message. Exposed so a UI can report the wait. */
    val inFlight: Int get() = pending.size

    fun accept(peerKey: String, chunk: String, nowMs: Long): LinkEvent {
        sweep(nowMs)

        val bar = chunk.indexOf('|')
        if (bar < 0) return LinkEvent.Rejected(RejectReason.NOT_A_FRAME)
        val header = chunk.substring(0, bar)
        val body = chunk.substring(bar + 1)

        val fields = header.split(':')
        if (fields.size != 3) return LinkEvent.Rejected(RejectReason.NOT_A_FRAME)
        val protocol = fields[0]
        if (protocol !in FieldLink.ACCEPTED_PROTOCOLS) {
            // Distinguish "some other app wrote to our characteristic" from "a QuantumOS unit on a
            // protocol we cannot read". The second is worth telling the Operator about; the first is
            // noise, and reporting them alike would make a real version mismatch invisible.
            return if (protocol.startsWith("QOS")) {
                LinkEvent.Rejected(RejectReason.WRONG_PROTOCOL)
            } else {
                LinkEvent.Rejected(RejectReason.NOT_A_FRAME)
            }
        }

        val msgId = fields[1].toIntOrNull()
        val slash = fields[2].indexOf('/')
        if (msgId == null || slash < 0) return LinkEvent.Rejected(RejectReason.MALFORMED_HEADER)
        val index = fields[2].substring(0, slash).toIntOrNull()
        val total = fields[2].substring(slash + 1).toIntOrNull()
        if (index == null || total == null) return LinkEvent.Rejected(RejectReason.MALFORMED_HEADER)
        if (total < 1 || index < 1 || index > total) return LinkEvent.Rejected(RejectReason.MALFORMED_HEADER)

        val key = peerKey to msgId
        completed[key]?.let { done ->
            if (done.total == total && done.parts[index] == body) {
                done.repeated += index
                return LinkEvent.Rejected(RejectReason.DUPLICATE)
            }
            // Same number, other words: a new message from a sender that began counting again. Any
            // chunk that matched the old message belongs to this one after all.
            completed.remove(key)
            if (done.total == total && done.repeated.isNotEmpty()) {
                val slot = Pending(total, lastSeenMs = nowMs)
                done.repeated.forEach { slot.parts[it] = done.parts.getValue(it) }
                pending[key] = slot
            }
        }

        // A single-chunk message never touches the buffer at all -- but it is still recorded as
        // completed, because a retry of it is exactly as likely as a retry of anything else.
        if (total == 1) return finish(key, mapOf(1 to body), protocol, nowMs)

        val slot = pending.getOrPut(key) { Pending(total) }
        if (slot.total != total) {
            // The sender wrapped its id back onto an id still in flight. Start over on the new
            // message rather than merging two transmissions into one -- silently splicing them
            // would produce a plausible-looking line that nobody sent.
            giveUpOn(key, slot)
            pending[key] = Pending(total).also { it.parts[index] = body; it.lastSeenMs = nowMs }
            return LinkEvent.Partial(1, total)
        }
        slot.parts[index] = body      // a repeat of a chunk we already hold is simply idempotent
        if (slot.parts.values.sumOf { it.length } > FieldLink.MAX_TEXT_CHARS + ADDRESS_CHARS) {
            // The pieces are let go, but the number stays refused until the sender falls silent.
            slot.callsign = callsignIn(slot)
            slot.refused = true
        }
        slot.lastSeenMs = nowMs
        if (slot.refused) {
            if (slot.callsign == null) slot.callsign = callsignIn(slot)
            slot.parts.clear()
            return LinkEvent.Rejected(RejectReason.TOO_LONG)
        }

        if (slot.parts.size < total) return LinkEvent.Partial(slot.parts.size, total)

        pending.remove(key)
        return finish(key, slot.parts, protocol, nowMs)
    }

    /**
     * Drop anything that can no longer complete, and say what was dropped since the last call.
     *
     * [accept] drops them too, but only while traffic arrives. Call this on a timer while
     * [inFlight] isn't zero, so a message cut off by distance is reported and not just forgotten.
     */
    fun expire(nowMs: Long): List<LostMessage> {
        sweep(nowMs)
        val report = lost.toList()
        lost.clear()
        return report
    }

    private fun sweep(nowMs: Long) {
        pending.filterValues { nowMs - it.lastSeenMs > ttlMs }.forEach { (key, slot) ->
            pending.remove(key)
            giveUpOn(key, slot)
        }
        // Held for the same window a partial is. Beyond it the sender has long since moved on,
        // and the id is free to be reused by a genuinely new message.
        completed.filterValues { nowMs - it.atMs > ttlMs }.keys.forEach { completed.remove(it) }
        delivered.filterValues { nowMs - it > ttlMs }.keys.forEach { delivered.remove(it) }
    }

    private fun giveUpOn(key: Pair<String, Int>, slot: Pending) {
        if (lost.size >= MAX_LOST) return
        lost += LostMessage(key.first, slot.callsign ?: callsignIn(slot), slot.parts.size, slot.total, slot.refused)
    }

    private fun callsignIn(slot: Pending): String? =
        slot.parts[1]?.takeIf { '|' in it }?.let { FieldCallsign.normalise(it.substringBefore('|')) }

    fun reset() {
        pending.clear()
        completed.clear()
        delivered.clear()
        lost.clear()
    }

    private fun finish(key: Pair<String, Int>, parts: Map<Int, String>, protocol: String, nowMs: Long): LinkEvent {
        completed[key] = Done(nowMs, parts.size, parts)
        val body = (1..parts.size).joinToString("") { parts[it].orEmpty() }
        val event = complete(body, protocol)
        if (event !is LinkEvent.Received) return event
        val seen = delivered.put(key.second to body, nowMs) != null
        return if (seen) LinkEvent.Echo(event.tx) else event
    }

    private fun complete(body: String, protocol: String): LinkEvent {
        val bar = body.indexOf('|')
        if (bar < 0) return LinkEvent.Rejected(RejectReason.MALFORMED_BODY)
        val callsign = FieldCallsign.normalise(body.substring(0, bar))
        val rest = body.substring(bar + 1)

        // QOS1 had no recipient field, so everything after the callsign is the message and the
        // transmission was, by definition, broadcast.
        if (protocol == "QOS1") {
            return LinkEvent.Received(FieldTransmission(callsign, rest, FieldLink.BROADCAST))
        }

        val second = rest.indexOf('|')
        if (second < 0) return LinkEvent.Rejected(RejectReason.MALFORMED_BODY)
        val to = rest.substring(0, second)
        // Split on the FIRST two separators only: the text is free-form and may contain bars of its
        // own, which the `GRID 12|34` test pins.
        val text = rest.substring(second + 1)
        val recipient =
            if (to == FieldLink.BROADCAST) FieldLink.BROADCAST else FieldCallsign.normalise(to)
        return LinkEvent.Received(FieldTransmission(callsign, text, recipient))
    }

    companion object {
        /**
         * How long a half-arrived message is worth holding.
         *
         * A peer that walks out of range mid-message never comes back to finish it, and the buffer
         * must not grow forever. Long enough that a slow 20-byte-MTU link carrying a long CJK
         * message still completes.
         */
        const val DEFAULT_TTL_MS = 30_000L

        /** Only a peer flooding us gets near this, and its fragments aren't worth more memory. */
        private const val MAX_LOST = 32

        /** Room for the two callsigns and their separators in front of the text. */
        private const val ADDRESS_CHARS = 2 * (FieldCallsign.MAX_LENGTH + 1)
    }
}
