package com.quantumos.comms

import com.quantumos.core.FieldLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class MessageRecordsTest {

    private fun entry(id: Long, thread: String?) =
        LogEntry(id, id, "HQ-6", FieldLink.BROADCAST, "text $id", outgoing = false, thread = thread)

    @Test
    fun a_line_goes_to_the_channel_it_was_typed_in() {
        assertEquals(FieldLink.BROADCAST, Channels.recipientOf(Channels.FIELD_NET))
        assertEquals("RECON-2", Channels.recipientOf(Channels.ofUnit("RECON-2")))
        // A unit that calls itself FIELD-NET still gets a channel of its own.
        assertEquals("FIELD-NET", Channels.recipientOf(Channels.ofUnit("FIELD-NET")))
        assertFalse(Channels.ofUnit("FIELD-NET") == Channels.FIELD_NET)
    }

    @Test
    fun the_open_channel_is_always_in_the_list() {
        val names = Channels.list(emptyList(), Channels.ofUnit("RECON-2"), terminalOpen = false).map { it.name }
        assertEquals(listOf(Channels.FIELD_NET, Channels.ofUnit("RECON-2")), names)
    }

    @Test
    fun units_get_one_channel_each_in_the_order_they_spoke() {
        val entries = listOf(entry(1, "B"), entry(2, null), entry(3, "A"), entry(4, "B"))
        val names = Channels.list(entries, Channels.FIELD_NET, terminalOpen = false).map { it.callsign }
        assertEquals(listOf("FIELD-NET", "B", "A"), names)
        assertEquals(listOf(1L, 4L), Channels.messages(Channels.ofUnit("B"), entries, emptyList()).map { it.id })
        assertEquals(entries, Channels.messages(Channels.FIELD_NET, entries, emptyList()))
    }

    @Test
    fun the_delivery_line_claims_no_more_than_is_known() {
        val all = FieldLink.BROADCAST
        assertEquals("SENDING…", Delivery(SendStatus.SENDING).line(all))
        assertEquals("NOT SENT — NO UNIT CONFIRMED IT", Delivery(SendStatus.FAILED, reason = "NO UNIT CONFIRMED IT").line(all))
        assertEquals("SENT TO 1 UNIT", Delivery(SendStatus.SENT, units = 1).line(all))
        assertEquals("SENT TO 2 UNITS", Delivery(SendStatus.SENT, units = 2).line(all))
        assertEquals("SENT TO 1 UNIT · NO RECEIPT", Delivery(SendStatus.SENT, listeners = 1).line(all))
        assertEquals(
            "SENT TO 2 UNITS · 1 LISTENER, NO RECEIPT · 1 UNIT MISSED IT",
            Delivery(SendStatus.SENT, units = 2, listeners = 1, missed = 1).line(all),
        )
        assertEquals("SENT TO RECON-2", Delivery(SendStatus.SENT, units = 1).line("RECON-2"))
    }

    @Test
    fun a_message_cut_off_by_the_app_stopping_is_not_sent() {
        assertEquals(SendStatus.FAILED, Delivery(SendStatus.SENDING).interrupted().status)
        val partly = Delivery(SendStatus.SENDING, units = 1).interrupted()
        assertEquals(SendStatus.SENT, partly.status)
        assertTrue(partly.canSendAgain)
        val sent = Delivery(SendStatus.SENT, units = 1)
        assertEquals(sent, sent.interrupted())
        assertFalse(sent.canSendAgain)
    }

    @Test
    fun times_follow_the_zone_the_operator_is_in() {
        val noon = 1_798_257_600_000L // 2026-12-26 04:00 UTC
        val hongKong = ZoneId.of("Asia/Hong_Kong")
        assertEquals("12:00:00", LogClock.stamp(noon, noon, hongKong))
        assertEquals("13:00:00", LogClock.stamp(noon, noon, ZoneId.of("Asia/Tokyo")))
        assertEquals("12-26 12:00:00", LogClock.stamp(noon, noon + 86_400_000L, hongKong))
    }
}
