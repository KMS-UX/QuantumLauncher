package com.quantumos.comms

import com.quantumos.core.FieldLink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executor

class MessageLogTest {

    private val dir: File = Files.createTempDirectory("comms-log").toFile()
    private val file = File(dir, "messages.log")

    @After
    fun cleanUp() {
        dir.listFiles()?.forEach { it.delete() }
        dir.delete()
    }

    private val now = Executor { it.run() }

    private fun open(io: Executor = now) = MessageLog(MessageStore(dir), io)

    private fun MessageLog.receive(text: String, from: String = "RECON-2") =
        add(from, FieldLink.BROADCAST, text, outgoing = false, thread = from)

    private val MessageLog.texts get() = state.value.entries.map { it.text }

    @Test
    fun messages_are_there_after_leaving_and_coming_back() {
        val first = open()
        first.receive("北嶺確認\nline two\tand a \\n that isn't a break")
        val sent = first.add("HQ-6", "RECON-2", "copy", outgoing = true, thread = "RECON-2",
            delivery = Delivery(SendStatus.SENDING))
        first.setDelivery(sent.id, Delivery(SendStatus.SENT, units = 1, listeners = 2, missed = 3))
        assertEquals(first.state.value.entries, open().state.value.entries)
        assertFalse(open().state.value.damaged)
    }

    @Test
    fun a_message_that_was_still_sending_comes_back_as_not_sent() {
        open().add("HQ-6", "*", "anyone?", outgoing = true, delivery = Delivery(SendStatus.SENDING))
        assertEquals(SendStatus.FAILED, open().state.value.entries.single().delivery?.status)
    }

    @Test
    fun one_damaged_line_costs_one_message_and_the_original_is_kept() {
        open().apply { receive("one"); receive("two"); receive("three") }
        file.writeText(file.readText().replace("two", "tvo"))
        val damaged = file.readText()

        val again = open()
        assertEquals(listOf("one", "three"), again.texts)
        assertTrue(again.state.value.damaged)
        assertEquals("nothing is written over it yet", damaged, file.readText())

        again.receive("four")
        assertEquals(damaged, File(dir, "messages.damaged-1.log").readText())
        assertEquals(listOf("one", "three", "four"), open().texts)
        assertFalse(open().state.value.damaged)
    }

    @Test
    fun a_file_cut_short_or_full_of_noise_never_stops_the_log() {
        open().apply { receive("one"); receive("two") }
        val whole = file.readBytes()
        for (length in whole.indices) {
            file.writeBytes(whole.copyOf(length))
            assertTrue(open().texts.size <= 2)
        }
        file.writeBytes(ByteArray(5_000) { (it * 31).toByte() })
        val log = open()
        assertTrue(log.state.value.loaded && log.state.value.damaged && log.texts.isEmpty())
    }

    @Test
    fun a_first_save_that_was_interrupted_is_still_found() {
        open().receive("one")
        assertTrue(file.renameTo(File(dir, "messages.log.saving")))
        assertEquals(listOf("one"), open().texts)
    }

    @Test
    fun what_arrives_before_the_log_is_read_is_added_to_it() {
        open().receive("old")
        val waiting = ArrayDeque<Runnable>()
        val log = open { waiting.addLast(it) }
        log.receive("new")
        assertFalse(log.state.value.loaded)
        assertEquals(1, waiting.size) // Nothing may be written over the old log before it's read.
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
        assertEquals(listOf("old", "new"), log.texts)
        assertEquals(listOf("old", "new"), open().texts)
    }

    @Test
    fun ids_stay_different_even_when_the_clock_goes_back() {
        MessageLog(MessageStore(dir), now, clock = { 5_000L }).apply { receive("a"); receive("b") }
        val waiting = ArrayDeque<Runnable>()
        val log = MessageLog(MessageStore(dir), { waiting.addLast(it) }, clock = { 5_000L })
        log.receive("c")
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
        log.receive("d")
        assertEquals(listOf("a", "b", "c", "d"), log.texts)
        assertEquals(4, log.state.value.entries.map { it.id }.toSet().size)
    }

    @Test
    fun the_log_is_bounded_and_drops_the_oldest() {
        val log = open(Executor { })
        repeat(MessageLog.MAX_MESSAGES + 5) { log.receive("m$it") }
        assertEquals(MessageLog.MAX_MESSAGES, log.state.value.entries.size)
        assertEquals("m5", log.texts.first())
        assertTrue(log.state.value.full)

        log.receive("x".repeat(MessageLog.MAX_CHARACTERS + 1))
        assertEquals("the newest is kept whatever its size", 1, log.state.value.entries.size)
    }

    @Test
    fun closing_a_channel_keeps_its_messages_in_the_net_wide_log() {
        val log = open()
        log.receive("one")
        log.closeThread("RECON-2")
        assertEquals(listOf("one"), open().texts)
        assertNull(open().state.value.entries.single().thread)
    }

    @Test
    fun clearing_erases_the_file_and_every_copy() {
        open().apply { receive("one") }
        file.appendText("noise\n")
        val log = open()
        log.receive("two")
        assertTrue(File(dir, "messages.damaged-1.log").exists())
        log.clear()
        assertTrue(log.texts.isEmpty())
        assertEquals(0, dir.listFiles()?.size)
        assertTrue(open().texts.isEmpty())
    }

    @Test
    fun a_refused_save_is_reported_and_the_next_one_can_still_work() {
        val blocked = File(dir, "sub").apply { writeText("a file where the folder should be") }
        val log = MessageLog(MessageStore(blocked), now)
        log.receive("one")
        assertTrue(log.state.value.saveFailed)
        assertEquals(listOf("one"), log.texts)
        assertTrue(blocked.delete())
        log.receive("two")
        assertFalse(log.state.value.saveFailed)
        File(blocked, "messages.log").delete()
    }
}
