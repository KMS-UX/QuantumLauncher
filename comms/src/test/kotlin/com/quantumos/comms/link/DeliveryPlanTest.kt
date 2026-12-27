package com.quantumos.comms.link

import com.quantumos.core.FieldCallsign
import com.quantumos.core.FieldLink
import org.junit.Assert.assertEquals
import org.junit.Test

class DeliveryPlanTest {

    private val recon = Route("A", "RECON-2", receipt = true)
    private val base = Route("B", "BASE", receipt = true)
    private val laptop = Route("C", null, receipt = false)

    private fun report(routes: List<Route>, vararg ok: Boolean): DeliveryReport {
        val reports = mutableListOf<DeliveryReport>()
        val tally = DeliveryTally(routes) { reports += it }
        routes.zip(ok.toList()).forEach { (route, sent) ->
            tally.settle(route, sent)
            tally.settle(route, !sent) // A second answer for one route changes nothing.
        }
        return reports.single()
    }

    @Test
    fun nobody_linked_is_a_refusal() {
        assertEquals(DeliveryPlan.Choice.Refused("NO UNIT LINKED"), DeliveryPlan.choose(emptyList(), FieldLink.BROADCAST))
    }

    @Test
    fun a_broadcast_counts_everyone() {
        val all = listOf(recon, base, laptop)
        assertEquals(DeliveryPlan.Choice.Go(all, emptyList()), DeliveryPlan.choose(all, FieldLink.BROADCAST))
    }

    @Test
    fun an_addressed_message_is_judged_by_its_own_unit() {
        assertEquals(
            DeliveryPlan.Choice.Go(listOf(recon), listOf(base, laptop)),
            DeliveryPlan.choose(listOf(base, recon, laptop), "RECON-2"),
        )
        assertEquals(
            DeliveryPlan.Choice.Refused("RECON-2 NOT LINKED"),
            DeliveryPlan.choose(listOf(base), "RECON-2"),
        )
        assertEquals(
            DeliveryPlan.Choice.Refused("RECON-2 NOT FOUND. A LINKED UNIT HAS GIVEN NO NAME YET"),
            DeliveryPlan.choose(listOf(base, laptop), "RECON-2"),
        )
    }

    @Test
    fun sending_again_leaves_out_those_who_have_it() {
        assertEquals(
            DeliveryPlan.Choice.Go(listOf(base), emptyList()),
            DeliveryPlan.choose(listOf(recon, base), FieldLink.BROADCAST, skip = setOf("A")),
        )
        assertEquals(
            DeliveryPlan.Choice.Refused("NO OTHER UNIT LINKED"),
            DeliveryPlan.choose(listOf(recon), FieldLink.BROADCAST, skip = setOf("A")),
        )
    }

    @Test
    fun the_report_keeps_receipts_apart() {
        assertEquals(
            DeliveryReport(units = 1, listeners = 1, missed = 1, reached = setOf("A", "C")),
            report(listOf(recon, base, laptop), true, false, true),
        )
        assertEquals(DeliveryReport(0, 0, 1, emptySet()), report(listOf(recon), false))
    }

    @Test
    fun one_unit_over_two_links_is_one_unit() {
        val second = Route("A2", "RECON-2", receipt = false)
        assertEquals(DeliveryReport(1, 0, 0, setOf("A", "A2")), report(listOf(recon, second), true, true))
        assertEquals(DeliveryReport(1, 0, 0, setOf("A")), report(listOf(recon, second), true, false))
        assertEquals(DeliveryReport(0, 1, 0, setOf("A2")), report(listOf(recon, second), false, true))
    }

    @Test
    fun two_units_that_never_chose_a_name_are_two_units() {
        val routes = listOf("X", "Y").map { Route(it, FieldCallsign.UNSET, receipt = true) }
        assertEquals(2, report(routes, true, true).units)
    }
}
