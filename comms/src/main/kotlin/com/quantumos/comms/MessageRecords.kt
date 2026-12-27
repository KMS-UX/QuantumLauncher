package com.quantumos.comms

import com.quantumos.core.FieldLink
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/*
 * What COMMS knows about one message, and the channels that follow from it. No Android in here, so
 * all of it is tested without a phone.
 */

enum class SendStatus { SENDING, SENT, FAILED }

/**
 * What became of a message this unit sent.
 *
 * [units] answered for it: their Bluetooth stack accepted every piece. [listeners] are units that
 * only subscribe, such as a laptop or a generic tool. Bluetooth gives no receipt for those, so they
 * are counted apart and the line says so.
 */
data class Delivery(
    val status: SendStatus,
    val units: Int = 0,
    val listeners: Int = 0,
    /** Units that were linked and didn't get all of it. */
    val missed: Int = 0,
    val reason: String = "",
) {
    /** The app stopped before the link answered. Never read back as sent, and never as still going. */
    fun interrupted(): Delivery = when {
        status != SendStatus.SENDING -> this
        units + listeners > 0 -> copy(status = SendStatus.SENT, missed = maxOf(1, missed))
        else -> Delivery(SendStatus.FAILED, reason = "COMMS STOPPED BEFORE THE LINK ANSWERED")
    }

    val canSendAgain: Boolean
        get() = status == SendStatus.FAILED || (status == SendStatus.SENT && missed > 0)

    /** The line under the message. [to] is a callsign, or [FieldLink.BROADCAST]. */
    fun line(to: String): String = when (status) {
        SendStatus.SENDING -> "SENDING\u2026"
        SendStatus.FAILED -> "NOT SENT \u2014 $reason"
        SendStatus.SENT -> buildString {
            append("SENT TO ")
            append(
                when {
                    to != FieldLink.BROADCAST -> to
                    units > 0 -> count(units, "UNIT")
                    else -> count(listeners, "UNIT")
                }
            )
            if (units == 0) append(" \u00b7 NO RECEIPT")
            else if (listeners > 0) append(" \u00b7 ${count(listeners, "LISTENER")}, NO RECEIPT")
            if (missed > 0) append(" \u00b7 ${count(missed, "UNIT")} MISSED IT")
        }
    }

    private fun count(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}S"
}

/**
 * One message. It's kept once and shown wherever it belongs: always in the net-wide log, and in the
 * channel of [thread] too if that's a callsign.
 */
data class LogEntry(
    val id: Long,
    val timeMs: Long,
    val from: String,
    val to: String,
    val text: String,
    val outgoing: Boolean,
    val thread: String? = null,
    val delivery: Delivery? = null,
)

data class Channel(
    val name: String,
    val callsign: String,
    val functionLine: String,
)

/** The names of the channels, and who a line typed in each of them goes to. */
object Channels {

    /** The net-wide log. Always present, never closed. */
    const val FIELD_NET = "FIELD-NET"

    /** The browser link's channel. Not a field-net peer, so it does not carry the unit prefix. */
    const val TERMINAL = "TERMINAL"

    /**
     * Prefix for per-callsign channels.
     *
     * Callsigns are constrained to `A-Z 0-9 -` by `FieldCallsign`, so a prefix ending in `/`
     * cannot collide with one however the peer names itself -- including a peer that calls
     * itself FIELD-NET, which is otherwise an obvious way to hijack the log.
     */
    private const val UNIT_PREFIX = "UNIT/"

    fun ofUnit(callsign: String) = "$UNIT_PREFIX$callsign"

    /** The callsign a unit channel belongs to, or null if this is not a unit channel. */
    fun callsignOf(name: String): String? = if (name.startsWith(UNIT_PREFIX)) name.removePrefix(UNIT_PREFIX) else null

    /** Who a line typed in this channel is addressed to. */
    fun recipientOf(name: String): String = callsignOf(name) ?: FieldLink.BROADCAST

    /**
     * The channel list, worked out from the messages rather than kept beside them.
     *
     * [selected] is always in it. A list that could lose the open channel needs a fallback, and a
     * fallback is how a line meant for one unit ends up somewhere the screen isn't showing.
     */
    fun list(entries: List<LogEntry>, selected: String, terminalOpen: Boolean): List<Channel> = buildList {
        add(Channel(FIELD_NET, "FIELD-NET", "UNIT TO UNIT LINK"))
        if (terminalOpen || selected == TERMINAL) add(Channel(TERMINAL, "TERMINAL", "BROWSER LINK"))
        val units = entries.mapNotNull { it.thread } + listOfNotNull(callsignOf(selected))
        units.distinct().forEach { add(Channel(ofUnit(it), it, "DIRECT LINK")) }
    }

    fun messages(name: String, entries: List<LogEntry>, terminal: List<LogEntry>): List<LogEntry> = when (name) {
        FIELD_NET -> entries
        TERMINAL -> terminal
        else -> callsignOf(name).let { unit -> entries.filter { it.thread == unit } }
    }
}

/** Times as the Operator's clock shows them now, in the zone they're in now. */
object LogClock {

    private val time = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val dayAndTime = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

    /** The time alone for today, with the date in front for any other day. */
    fun stamp(
        timeMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val at = Instant.ofEpochMilli(timeMs).atZone(zone)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return (if (at.toLocalDate() == today) time else dayAndTime).format(at)
    }
}
