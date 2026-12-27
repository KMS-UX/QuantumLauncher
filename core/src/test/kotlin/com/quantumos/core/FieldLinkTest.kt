package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FieldLinkTest {

    private val peer = "AA:BB:CC:DD:EE:FF"

    /** The worst case that is also the DEFAULT: 23-byte MTU, i.e. 20 usable bytes. */
    private val minimal = FieldLink.payloadForMtu(23)

    private fun roundTrip(
        tx: FieldTransmission,
        chunkBytes: Int,
        order: (List<String>) -> List<String> = { it },
    ): LinkEvent {
        val chunks = order(FieldLink.chunkTransmission(tx, msgId = 7, maxChunkBytes = chunkBytes))
        val r = FieldLinkReassembler()
        var last: LinkEvent = LinkEvent.Partial(0, chunks.size)
        chunks.forEach { last = r.accept(peer, it, nowMs = 1_000L) }
        return last
    }

    // ---------- the format itself ----------

    @Test
    fun `a short transmission is one readable frame`() {
        val chunks = FieldLink.chunkTransmission(
            FieldTransmission("RECON-2", "North ridge clear."), msgId = 7, maxChunkBytes = 512
        )
        assertEquals(1, chunks.size)
        // Hand-typeable into a generic BLE tool -- the whole reason the format is text. If this
        // assertion ever has to change, the iOS testing story changes with it.
        //
        // QOS2: the `*` is the recipient, and it means the whole net. An asterisk rather than an
        // empty field because an empty field between two separators is indistinguishable from a
        // malformed frame -- and because a human has to be able to type this.
        assertEquals("QOS2:7:1/1|RECON-2|*|North ridge clear.", chunks[0])
    }

    @Test
    fun `every chunk fits the byte budget, not the character budget`() {
        val tx = FieldTransmission("HQ-6", "All units hold position and report on the hour, over.")
        for (budget in listOf(20, 23, 40, 100, 512)) {
            val chunks = FieldLink.chunkTransmission(tx, 1, budget)
            chunks.forEach {
                assertTrue(
                    it.toByteArray(Charsets.UTF_8).size <= budget,
                    "chunk '$it' is ${it.toByteArray(Charsets.UTF_8).size}B, budget $budget",
                )
            }
        }
    }

    @Test
    fun `the declared total matches the number of chunks actually produced`() {
        // The header carries the total and the header's length depends on that total's digit count,
        // so the two define each other. A total of 1 that produces 2 chunks is a silent corruption.
        val tx = FieldTransmission("HQ-6", "X".repeat(4000))
        val chunks = FieldLink.chunkTransmission(tx, 42, minimal)
        assertTrue(chunks.size > 99, "expected a 3-digit total, got ${chunks.size}")
        chunks.forEach { assertTrue(it.startsWith("QOS2:42:")) }
        val declared = chunks.first().substringAfter('/').substringBefore('|').toInt()
        assertEquals(chunks.size, declared)
    }

    // ---------- reassembly ----------

    @Test
    fun `a chunked transmission survives the round trip`() {
        val tx = FieldTransmission("RECON-2", "Movement on the north ridge, two vehicles, heading west.")
        assertEquals(LinkEvent.Received(tx), roundTrip(tx, minimal))
    }

    @Test
    fun `chunks arriving out of order still reassemble`() {
        val tx = FieldTransmission("HQ-6", "Hold position and report any movement on the hour.")
        assertEquals(LinkEvent.Received(tx), roundTrip(tx, minimal) { it.reversed() })
    }

    @Test
    fun `a repeated chunk is delivered once and leaves no phantom behind`() {
        // BLE write retries are ordinary, and the retry of the FINAL chunk lands after the message
        // is complete and its buffer is gone. The first cut of this read that retry as chunk 1 of a
        // brand new message and opened a partial that could never finish -- a "1/3 RECEIVING" that
        // sits in the panel until it times out. The property that matters is not "the last event is
        // Received" but "exactly one Received, and nothing left in flight".
        val tx = FieldTransmission("HQ-6", "Signal check, five by five, over and out.")
        val chunks = FieldLink.chunkTransmission(tx, 7, minimal)
        val r = FieldLinkReassembler()

        val events = mutableListOf<LinkEvent>()
        chunks.forEach {
            events += r.accept(peer, it, 1_000L)
            events += r.accept(peer, it, 1_000L)   // every chunk delivered twice
        }

        assertEquals(listOf(LinkEvent.Received(tx)), events.filterIsInstance<LinkEvent.Received>())
        assertEquals(0, r.inFlight, "a retried final chunk must not open a phantom partial")
        assertTrue(events.any { it == LinkEvent.Rejected(RejectReason.DUPLICATE) })
    }

    @Test
    fun `a duplicate is reported, not silently swallowed`() {
        // A flood of these means the link is retrying hard, and that is something the Operator
        // should be able to see rather than something the reassembler hides.
        val r = FieldLinkReassembler()
        val frame = "QOS1:7:1/1|HQ-6|ack"
        assertEquals(LinkEvent.Received(FieldTransmission("HQ-6", "ack")), r.accept(peer, frame, 1_000L))
        assertEquals(LinkEvent.Rejected(RejectReason.DUPLICATE), r.accept(peer, frame, 1_000L))
    }

    @Test
    fun `an id is reusable once its message is old enough`() {
        // Duplicate suppression must not become a permanent block on an id -- they wrap at 1000.
        val r = FieldLinkReassembler(ttlMs = 1_000L)
        val frame = "QOS1:7:1/1|HQ-6|first"
        assertTrue(r.accept(peer, frame, 0L) is LinkEvent.Received)
        assertEquals(LinkEvent.Rejected(RejectReason.DUPLICATE), r.accept(peer, frame, 500L))
        assertTrue(r.accept(peer, "QOS1:7:1/1|HQ-6|second", 5_000L) is LinkEvent.Received)
    }

    @Test
    fun `two peers sending at once do not contaminate each other`() {
        // Message ids are only unique per sender, so both units using id 7 is expected, not exotic.
        val a = FieldTransmission("RECON-2", "North ridge clear, no contact, holding.")
        val b = FieldTransmission("HQ-6", "Copy RECON-2, maintain position until relieved.")
        val ca = FieldLink.chunkTransmission(a, 7, minimal)
        val cb = FieldLink.chunkTransmission(b, 7, minimal)
        val r = FieldLinkReassembler()

        var gotA: LinkEvent? = null
        var gotB: LinkEvent? = null
        // Interleave them.
        for (i in 0 until maxOf(ca.size, cb.size)) {
            ca.getOrNull(i)?.let { val e = r.accept("PEER-A", it, 1_000L); if (e is LinkEvent.Received) gotA = e }
            cb.getOrNull(i)?.let { val e = r.accept("PEER-B", it, 1_000L); if (e is LinkEvent.Received) gotB = e }
        }
        assertEquals(LinkEvent.Received(a), gotA)
        assertEquals(LinkEvent.Received(b), gotB)
    }

    @Test
    fun `CJK text is never split inside a codepoint`() {
        // Not hypothetical: this OS ships weather regions for Hong Kong, Macao, Japan and mainland
        // China. A naive chunked() over the String overruns the MTU and can halve a character.
        val tx = FieldTransmission("HQ-6", "北嶺確認、車両二台、西へ移動中。全機警戒せよ。")
        val chunks = FieldLink.chunkTransmission(tx, 3, minimal)
        assertTrue(chunks.size > 1)
        chunks.forEach {
            assertTrue(it.toByteArray(Charsets.UTF_8).size <= minimal)
            // A mangled codepoint decodes to U+FFFD. If any chunk carries one, the split was wrong.
            assertFalse(it.contains('�'), "replacement char in chunk: $it")
        }
        assertEquals(LinkEvent.Received(tx), roundTrip(tx, minimal))
    }

    @Test
    fun `text containing the separator survives`() {
        // The body splits on the FIRST bar only; the free-form text may hold as many as it likes.
        val tx = FieldTransmission("HQ-6", "GRID 12|34 | CONFIRM")
        assertEquals(LinkEvent.Received(tx), roundTrip(tx, 512))
    }

    @Test
    fun `an empty transmission still round-trips`() {
        val tx = FieldTransmission("HQ-6", "")
        assertEquals(LinkEvent.Received(tx), roundTrip(tx, minimal))
    }

    // ---------- rejection, which must be specific ----------

    @Test
    fun `a foreign write is rejected as not a frame`() {
        val r = FieldLinkReassembler()
        assertEquals(
            LinkEvent.Rejected(RejectReason.NOT_A_FRAME),
            r.accept(peer, "hello from some other app", 1_000L),
        )
    }

    @Test
    fun `a future protocol is distinguished from noise`() {
        // These must not report alike. "Another app wrote to us" is noise; "a QuantumOS unit is on a
        // protocol we cannot read" is worth telling the Operator, and lumping them together makes a
        // real version mismatch invisible.
        val r = FieldLinkReassembler()
        assertEquals(
            LinkEvent.Rejected(RejectReason.WRONG_PROTOCOL),
            r.accept(peer, "QOS3:1:1/1|HQ-6|*|hello", 1_000L),
        )
        assertEquals(
            LinkEvent.Rejected(RejectReason.NOT_A_FRAME),
            r.accept(peer, "XXXX:1:1/1|HQ-6|hello", 1_000L),
        )
    }

    // ---------- addressing ----------

    @Test
    fun `an addressed transmission survives the round trip`() {
        val tx = FieldTransmission("HQ-6", "hold position until relieved", recipient = "RECON-2")
        assertEquals(LinkEvent.Received(tx), roundTrip(tx, minimal))
        assertTrue(!tx.isBroadcast)
    }

    @Test
    fun `an unaddressed transmission is broadcast, not blank`() {
        val tx = FieldTransmission("HQ-6", "all units report")
        assertEquals(FieldLink.BROADCAST, tx.recipient)
        assertTrue(tx.isBroadcast)
        val received = roundTrip(tx, minimal)
        assertEquals(LinkEvent.Received(tx), received)
    }

    @Test
    fun `a QOS1 frame is read as broadcast rather than refused`() {
        // A protocol with no addressing sent everything to everyone, so reading its traffic as
        // broadcast is the CORRECT interpretation, not a courtesy. It also keeps every hand-typed
        // frame in this repo's own documentation valid, and keeps an older unit on the net instead
        // of being reported incompatible and ignored.
        val r = FieldLinkReassembler()
        val event = r.accept(peer, "QOS1:7:1/1|RECON-2|North ridge clear.", 1_000L)
        assertEquals(
            LinkEvent.Received(
                FieldTransmission("RECON-2", "North ridge clear.", FieldLink.BROADCAST)
            ),
            event,
        )
    }

    @Test
    fun `a QOS1 body is never mistaken for an addressed QOS2 one`() {
        // The dangerous case: a QOS1 message whose TEXT begins with something bar-separated. Read
        // with QOS2 rules, the first word of the message would become the recipient and the rest
        // would silently lose it. The protocol tag decides how the body is split, not the shape.
        val r = FieldLinkReassembler()
        val event = r.accept(peer, "QOS1:8:1/1|HQ-6|GRID 12|34 CONFIRM", 1_000L)
        assertEquals(
            LinkEvent.Received(FieldTransmission("HQ-6", "GRID 12|34 CONFIRM", FieldLink.BROADCAST)),
            event,
        )
    }

    @Test
    fun `an addressed message may still contain the separator`() {
        val tx = FieldTransmission("HQ-6", "GRID 12|34 | CONFIRM", recipient = "RECON-2")
        assertEquals(LinkEvent.Received(tx), roundTrip(tx, 512))
    }

    @Test
    fun `a recipient is normalised like any other callsign`() {
        val tx = FieldTransmission("HQ-6", "copy", recipient = "recon 2")
        val received = roundTrip(tx, 512)
        assertEquals(
            LinkEvent.Received(FieldTransmission("HQ-6", "copy", "RECON-2")),
            received,
        )
    }

    @Test
    fun `a QOS2 body with no recipient field is malformed, not guessed at`() {
        // Better to refuse than to treat the message text as an address and deliver it nowhere.
        val r = FieldLinkReassembler()
        assertEquals(
            LinkEvent.Rejected(RejectReason.MALFORMED_BODY),
            r.accept(peer, "QOS2:1:1/1|HQ-6|no recipient here", 1_000L),
        )
    }

    @Test
    fun `an addressed CJK transmission chunks and reassembles`() {
        // The recipient rides in the BODY, so it is chunked along with the message -- which means
        // addressing and the codepoint-safe splitting have to work together, not merely separately.
        val tx = FieldTransmission("HQ-6", "北嶺確認、車両二台、西へ移動中。", recipient = "RECON-2")
        assertEquals(LinkEvent.Received(tx), roundTrip(tx, minimal) { it.reversed() })
    }

    @Test
    fun `impossible headers are rejected rather than trusted`() {
        val r = FieldLinkReassembler()
        val bad = listOf(
            "QOS1:1:0/0|HQ-6|x",     // zero total
            "QOS1:1:3/2|HQ-6|x",     // index past total
            "QOS1:1:a/2|HQ-6|x",     // non-numeric index
            "QOS1:x:1/1|HQ-6|x",     // non-numeric id
        )
        bad.forEach {
            assertEquals(LinkEvent.Rejected(RejectReason.MALFORMED_HEADER), r.accept(peer, it, 1_000L), it)
        }
    }

    @Test
    fun `a body with no callsign is rejected rather than guessed at`() {
        val r = FieldLinkReassembler()
        assertEquals(
            LinkEvent.Rejected(RejectReason.MALFORMED_BODY),
            r.accept(peer, "QOS1:1:1/1|no separator here", 1_000L),
        )
    }

    // ---------- expiry ----------

    @Test
    fun `a half-arrived message from a peer that walked away is dropped`() {
        val tx = FieldTransmission("HQ-6", "This message will never be finished by its sender.")
        val chunks = FieldLink.chunkTransmission(tx, 7, minimal)
        val r = FieldLinkReassembler(ttlMs = 1_000L)

        r.accept(peer, chunks[0], 0L)
        assertEquals(1, r.inFlight)
        r.expire(nowMs = 5_000L)
        assertEquals(0, r.inFlight, "a partial that can never complete must not be held forever")
    }

    @Test
    fun `an id that wraps onto one still in flight starts over rather than splicing`() {
        // Two different messages sharing an id would otherwise merge into a plausible-looking line
        // that nobody actually sent -- the worst kind of failure for a comms log.
        val r = FieldLinkReassembler()
        r.accept(peer, "QOS1:7:1/3|HQ-6|first ", 1_000L)
        val e = r.accept(peer, "QOS1:7:1/2|HQ-6|second ", 1_000L)
        assertEquals(LinkEvent.Partial(1, 2), e)
    }

    @Test
    fun `a message cut off halfway is reported once, with who and how much`() {
        val tx = FieldTransmission("RECON-2", "This message will never be finished by its sender.")
        val chunks = FieldLink.chunkTransmission(tx, 7, 30)
        val r = FieldLinkReassembler(ttlMs = 1_000L)
        r.accept(peer, chunks[0], 0L)
        assertEquals(emptyList(), r.expire(500L))
        // Other traffic sweeps the buffer too, and must not swallow the report.
        r.accept("OTHER", "QOS1:1:1/1|HQ-6|x", 5_000L)
        assertEquals(listOf(LostMessage(peer, "RECON-2", 1, chunks.size)), r.expire(5_000L))
        assertEquals(emptyList(), r.expire(5_000L))
    }

    // ---------- the same number, another message ----------

    @Test
    fun `a sender that restarts its numbers is heard`() {
        val r = FieldLinkReassembler()
        assertTrue(r.accept(peer, "QOS2:1:1/1|HQ-6|*|first", 1_000L) is LinkEvent.Received)
        assertEquals(
            LinkEvent.Received(FieldTransmission("HQ-6", "second")),
            r.accept(peer, "QOS2:1:1/1|HQ-6|*|second", 11_000L),
        )
    }

    @Test
    fun `a new message that begins like the last one is still whole`() {
        // The first chunks are identical, so they look like retries until the words differ.
        val old = FieldLink.chunkTransmission(FieldTransmission("HQ-6", "Hold at the north ridge until 0600."), 1, minimal)
        val fresh = FieldLink.chunkTransmission(FieldTransmission("HQ-6", "Hold at the north ridge until 0900."), 1, minimal)
        assertEquals(old.first(), fresh.first())
        val r = FieldLinkReassembler()
        old.forEach { r.accept(peer, it, 1_000L) }
        val events = fresh.map { r.accept(peer, it, 9_000L) }
        assertEquals(
            listOf(LinkEvent.Received(FieldTransmission("HQ-6", "Hold at the north ridge until 0900."))),
            events.filterIsInstance<LinkEvent.Received>(),
        )
        assertEquals(0, r.inFlight)
    }

    @Test
    fun `one message over two links to the same unit is shown once`() {
        val tx = FieldTransmission("RECON-2", "North ridge clear, no contact, holding.")
        val chunks = FieldLink.chunkTransmission(tx, 7, minimal)
        val r = FieldLinkReassembler()
        assertEquals(LinkEvent.Received(tx), chunks.map { r.accept("ADDRESS-1", it, 1_000L) }.last())
        assertEquals(LinkEvent.Echo(tx), chunks.map { r.accept("ADDRESS-2", it, 1_500L) }.last())
    }

    // ---------- callsign ----------

    @Test
    fun `callsigns are constrained so they can never collide with the separator`() {
        assertEquals("RECON-2", FieldCallsign.normalise("recon-2"))
        assertEquals("HQ-6", FieldCallsign.normalise("  hq-6  "))
        assertEquals("A-B", FieldCallsign.normalise("a|b"))          // the bar cannot survive
        assertEquals("UNIT-0", FieldCallsign.normalise(""))          // reported, never blank
        assertEquals("UNIT-0", FieldCallsign.normalise("---"))
        assertEquals(FieldCallsign.MAX_LENGTH, FieldCallsign.normalise("X".repeat(40)).length)
    }

    @Test
    fun `a normalised callsign is always valid`() {
        // This caught a real bug rather than confirming one: `isLetterOrDigit()` is Unicode-aware,
        // so a CJK callsign passed normalisation untouched and then failed validation, because the
        // two were asking different questions. They share one predicate now.
        val nasty = listOf("recon 2", "北嶺", "a|b|c", "", "----", "x".repeat(99), "HQ-6")
        nasty.forEach { assertTrue(FieldCallsign.isValid(FieldCallsign.normalise(it)), it) }
    }

    @Test
    fun `a callsign is ASCII even where the message body is not`() {
        // The body carries CJK -- see the codepoint test -- and the identifier deliberately does
        // not: it has to survive a fixed-width phosphor log and a hand-typed BLE filter.
        assertEquals(FieldCallsign.UNSET, FieldCallsign.normalise("北嶺"))
        assertEquals("HQ-6", FieldCallsign.normalise("HQ-6北"))
    }

    // ---------- MTU ----------

    @Test
    fun `the default MTU is the floor, and a big MTU is capped`() {
        assertEquals(FieldLink.MIN_CHUNK_BYTES, FieldLink.payloadForMtu(23))
        assertEquals(FieldLink.MAX_CHUNK_BYTES, FieldLink.payloadForMtu(517))
        // A peer reporting nonsense must not starve or overrun the payload.
        assertEquals(FieldLink.MIN_CHUNK_BYTES, FieldLink.payloadForMtu(0))
        assertEquals(FieldLink.MAX_CHUNK_BYTES, FieldLink.payloadForMtu(9999))
    }

    @Test
    fun `a long transmission survives the smallest possible link`() {
        // The end-to-end worst case: default MTU, multi-byte text, out of order, with duplicates.
        val tx = FieldTransmission(
            "RECON-2",
            "北嶺で車両二台を確認。西へ移動中。HQ-6, advise: engage or observe? Holding for orders.",
        )
        val chunks = FieldLink.chunkTransmission(tx, 999, minimal).shuffled(kotlin.random.Random(4))
        val r = FieldLinkReassembler()
        val events = mutableListOf<LinkEvent>()
        chunks.forEach {
            events += r.accept(peer, it, 1_000L)
            events += r.accept(peer, it, 1_000L)
        }
        assertEquals(listOf(LinkEvent.Received(tx)), events.filterIsInstance<LinkEvent.Received>())
        assertEquals(0, r.inFlight)
    }

    @Test
    fun `a message too long to keep is refused and the next one still arrives`() {
        val rx = FieldLinkReassembler()
        val long = FieldLink.chunkTransmission(FieldTransmission("RECON-2", "A".repeat(20_000), FieldLink.BROADCAST), 7, 180)
        val events = long.map { rx.accept("peer", it, 0) }
        assertTrue(events.none { it is LinkEvent.Received })
        assertEquals(RejectReason.TOO_LONG, (events.last() as LinkEvent.Rejected).reason)
        val lost = FieldLinkReassembler().also { r -> long.forEach { r.accept("peer", it, 0) } }.expire(10_000_000).single()
        assertEquals("RECON-2", lost.callsign)
        assertTrue(lost.tooLong)
        val fits = FieldLink.chunkTransmission(FieldTransmission("RECON-2", "B".repeat(FieldLink.MAX_TEXT_CHARS), FieldLink.BROADCAST), 8, 180)
        assertTrue(fits.map { rx.accept("peer", it, 1) }.last() is LinkEvent.Received)
    }
}
