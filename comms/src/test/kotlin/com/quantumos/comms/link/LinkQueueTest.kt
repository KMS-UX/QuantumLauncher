package com.quantumos.comms.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkQueueTest {

    private val issued = mutableListOf<String>()
    private val done = mutableListOf<Pair<String, Boolean>>()
    private var timer = 0
    private val queue = LinkQueue { timer = it }

    private fun send(name: String, to: String, pieces: Int = 1, refuse: Int = -1, op: LinkOp = LinkOp.WRITE) =
        queue.add(to, op, List(pieces) { i -> { issued += "$name$i"; i != refuse } }) { done += name to it }

    @Test
    fun one_piece_at_a_time_and_done_only_after_the_last_answer() {
        send("a", "A", pieces = 2)
        send("b", "B")
        assertEquals(listOf("a0"), issued)
        queue.complete("A", LinkOp.WRITE, true)
        assertEquals(listOf("a0", "a1"), issued)
        assertTrue(done.isEmpty())
        queue.complete("A", LinkOp.WRITE, true)
        assertEquals(listOf("a" to true), done)
        assertEquals(listOf("a0", "a1", "b0"), issued)
    }

    @Test
    fun a_failed_piece_fails_the_message_and_the_rest_is_not_sent() {
        send("a", "A", pieces = 3)
        queue.complete("A", LinkOp.WRITE, true)
        queue.complete("A", LinkOp.WRITE, false)
        assertEquals(listOf("a0", "a1"), issued)
        assertEquals(listOf("a" to false), done)
        assertFalse(queue.inFlight)
    }

    @Test
    fun a_piece_the_phone_refuses_fails_the_message_and_the_next_one_goes() {
        send("a", "A", pieces = 3, refuse = 1)
        send("b", "B")
        queue.complete("A", LinkOp.WRITE, true)
        assertEquals(listOf("a" to false), done)
        assertEquals(listOf("a0", "a1", "b0"), issued)
    }

    @Test
    fun an_answer_from_elsewhere_counts_for_nothing() {
        send("a", "A")
        queue.complete("B", LinkOp.WRITE, true)
        queue.complete("A", LinkOp.NOTIFY, true)
        assertTrue(done.isEmpty())
        queue.complete("A", LinkOp.WRITE, true)
        queue.complete("A", LinkOp.WRITE, true)
        assertEquals(listOf("a" to true), done)
    }

    @Test
    fun no_answer_at_all_fails_it_and_an_old_timer_does_nothing() {
        send("a", "A", pieces = 2)
        val first = timer
        queue.complete("A", LinkOp.WRITE, true)
        assertFalse(queue.timeout(first))
        assertTrue(queue.timeout(timer))
        assertEquals(listOf("a" to false), done)
        assertFalse(queue.timeout(timer))
    }

    @Test
    fun a_lost_link_fails_its_own_work_only() {
        send("a", "A")
        send("b", "B")
        send("a2", "A")
        send("n", "A", op = LinkOp.NOTIFY)
        queue.drop("A", setOf(LinkOp.WRITE))
        assertEquals(listOf("a" to false, "a2" to false), done)
        assertEquals(listOf("a0", "b0"), issued)
        // Losing one unit must not end what is going to another.
        queue.drop("A", setOf(LinkOp.WRITE))
        assertTrue(queue.inFlight)
        queue.complete("B", LinkOp.WRITE, true)
        assertEquals("n0", issued.last())
    }

    @Test
    fun closing_the_net_answers_for_everything() {
        send("a", "A")
        send("b", "B")
        queue.clear()
        assertEquals(listOf("a" to false, "b" to false), done)
        assertFalse(queue.timeout(timer))
        send("c", "C")
        assertEquals("c0", issued.last())
    }

    @Test
    fun work_added_by_an_answer_runs_in_its_turn() {
        queue.add("A", LinkOp.MTU, listOf({ issued += "mtu"; false })) { ok ->
            done += "mtu" to ok
            send("discover", "A", op = LinkOp.DISCOVER)
        }
        assertEquals(listOf("mtu", "discover0"), issued)
        queue.complete("A", LinkOp.DISCOVER, true)
        assertEquals(listOf("mtu" to false, "discover" to true), done)
    }

    @Test
    fun a_hopeless_backlog_refuses_the_new_message_and_keeps_the_old() {
        repeat(100) { send("m$it-", "A") }
        assertTrue(done.isNotEmpty() && done.none { it.second } && done.none { it.first == "m0-" })
        val refused = done.size
        repeat(100 - refused) { queue.complete("A", LinkOp.WRITE, true) }
        assertEquals(100 - refused, done.count { it.second })
        assertFalse(queue.inFlight)
    }
}
