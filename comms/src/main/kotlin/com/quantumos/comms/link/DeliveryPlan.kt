package com.quantumos.comms.link

import com.quantumos.core.FieldCallsign
import com.quantumos.core.FieldLink

/*
 * Who a message goes to, and who got it. No Android in here either.
 */

/** One way to reach a unit right now. */
data class Route(
    val address: String,
    /** What the unit calls itself, or null if it hasn't said. */
    val callsign: String?,
    /** True for a write, which the far end answers. False for a notification, which nobody does. */
    val receipt: Boolean,
) {
    /**
     * Two links to one unit have two addresses, so the name decides, unless it's the one every unit
     * starts with.
     */
    val unit: String get() = callsign?.takeIf { it != FieldCallsign.UNSET } ?: address
}

data class DeliveryReport(
    val units: Int,
    val listeners: Int,
    val missed: Int,
    /** Addresses that have the whole message. */
    val reached: Set<String>,
)

object DeliveryPlan {

    sealed interface Choice {
        /** [counted] decide whether the message was sent. [others] hear it because everyone on the net does. */
        data class Go(val counted: List<Route>, val others: List<Route>) : Choice
        data class Refused(val reason: String) : Choice
    }

    /** @param skip addresses that already have this message, when it's sent again. */
    fun choose(routes: List<Route>, recipient: String, skip: Set<String> = emptySet()): Choice {
        if (routes.isEmpty()) return Choice.Refused("NO UNIT LINKED")
        val open = routes.filter { it.address !in skip }
        if (recipient == FieldLink.BROADCAST) {
            return if (open.isEmpty()) Choice.Refused("NO OTHER UNIT LINKED") else Choice.Go(open, emptyList())
        }
        val (counted, others) = open.partition { it.callsign == recipient }
        return when {
            counted.isNotEmpty() -> Choice.Go(counted, others)
            routes.any { it.callsign == null } ->
                Choice.Refused("$recipient NOT FOUND. A LINKED UNIT HAS GIVEN NO NAME YET")
            else -> Choice.Refused("$recipient NOT LINKED")
        }
    }
}

/** Collects the outcome of each route and reports once, when the last one is known. */
class DeliveryTally(private val routes: List<Route>, private val onSettled: (DeliveryReport) -> Unit) {

    private val outcomes = mutableMapOf<Route, Boolean>()

    fun settle(route: Route, ok: Boolean) {
        if (route in outcomes || outcomes.size == routes.size) return
        outcomes[route] = ok
        if (outcomes.size < routes.size) return
        val got = routes.filter { outcomes[it] == true }
        val units = got.filter { it.receipt }.map { it.unit }.toSet()
        val listeners = got.map { it.unit }.toSet() - units
        val missed = routes.map { it.unit }.toSet() - units - listeners
        onSettled(DeliveryReport(units.size, listeners.size, missed.size, got.map { it.address }.toSet()))
    }
}
