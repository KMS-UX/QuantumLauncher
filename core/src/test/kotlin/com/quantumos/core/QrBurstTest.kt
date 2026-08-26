package com.quantumos.core

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.BarcodeFormat
import com.google.zxing.LuminanceSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * QR BURST, verified by DECODING rather than by inspecting.
 *
 * This is the whole point of the test file. An encoder bug produces a code that looks completely
 * correct -- a tidy square of modules with finder patterns in the corners -- and does not scan. There
 * is no way to eyeball that, and "the QR looked fine" is exactly the report that would come back from
 * hardware if this shipped wrong.
 *
 * So every test here runs the module grid back through ZXing's READER and asserts the payload comes
 * out the other side. That also exercises the thing most likely to be wrong in a way inspection never
 * would: the character set. ZXing's default is ISO-8859-1, and a CJK transmission encoded with the
 * default produces a scannable code containing mangled text.
 */
class QrBurstTest {

    /** Feed a module grid back to ZXing as if a camera had seen it. */
    private fun decode(frame: QrFrame): String {
        // A quiet zone is REQUIRED by the format and is not in the matrix -- the renderer owns the
        // margin. Without it here the reader cannot lock onto the finder patterns, so adding it is
        // part of simulating what a camera actually sees rather than a workaround.
        val quiet = 4
        val side = frame.size + quiet * 2
        val matrix = BitMatrix(side, side)
        for (y in 0 until frame.size) {
            for (x in 0 until frame.size) {
                if (frame.isDark(x, y)) matrix.set(x + quiet, y + quiet)
            }
        }
        val source: LuminanceSource = BitMatrixLuminanceSource(matrix)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.PURE_BARCODE to true,
        )
        return QRCodeReader().decode(bitmap, hints).text
    }

    @Test
    fun `a short transmission is one scannable code`() {
        val frames = QrBurst.plan(FieldTransmission("RECON-2", "North ridge clear."), msgId = 7)
        assertEquals(1, frames.size)
        assertEquals("QOS2:7:1/1|RECON-2|*|North ridge clear.", decode(frames[0]))
    }

    @Test
    fun `the payload is a real field-net frame, not a second format`() {
        // One wire format. A frame read off a screen can be typed straight into a BLE tool, and the
        // radio and the burst share one set of protocol tests rather than drifting apart.
        val frames = QrBurst.plan(FieldTransmission("HQ-6", "hold position"), msgId = 3)
        val r = FieldLinkReassembler()
        val event = r.accept("QR", frames.single().payload, nowMs = 1_000L)
        assertEquals(LinkEvent.Received(FieldTransmission("HQ-6", "hold position")), event)
    }

    @Test
    fun `CJK survives the encoder, which the default character set would not`() {
        // ZXing defaults to ISO-8859-1. Encoding this without the UTF-8 hint yields a code that
        // scans perfectly and contains rubbish -- the failure this whole file exists to catch.
        val text = "北嶺確認、車両二台、西へ移動中。全機警戒せよ。"
        val frames = QrBurst.plan(FieldTransmission("HQ-6", text), msgId = 1)
        val rebuilt = StringBuilder()
        frames.forEach { rebuilt.append(decode(it)) }
        // Decoded frames reassemble through the real reassembler, not by string concatenation.
        val r = FieldLinkReassembler()
        var received: LinkEvent? = null
        frames.forEach {
            val e = r.accept("QR", decode(it), 1_000L)
            if (e is LinkEvent.Received) received = e
        }
        assertEquals(LinkEvent.Received(FieldTransmission("HQ-6", text)), received)
    }

    @Test
    fun `a long transmission becomes several codes and every one of them scans`() {
        val long = "All units: " + "hold position and report on the hour. ".repeat(30)
        val frames = QrBurst.plan(FieldTransmission("HQ-6", long), msgId = 42)
        assertTrue(frames.size > 1, "expected a multi-code burst, got ${frames.size}")

        frames.forEachIndexed { i, f ->
            assertEquals(i + 1, f.index)
            assertEquals(frames.size, f.total)
            assertEquals(f.payload, decode(f), "frame ${f.index} did not decode to its payload")
        }

        val r = FieldLinkReassembler()
        var received: LinkEvent? = null
        frames.forEach {
            val e = r.accept("QR", it.payload, 1_000L)
            if (e is LinkEvent.Received) received = e
        }
        assertEquals(LinkEvent.Received(FieldTransmission("HQ-6", long)), received)
    }

    @Test
    fun `codes stay small enough to scan off a screen`() {
        /*
         * Not the format's maximum, deliberately. A version-40 code is ~177 modules across, and on a
         * phone screen at arm's length those modules fall below what a camera can resolve. This
         * asserts the sizing choice rather than leaving it as a comment nobody checks.
         *
         * TIGHTENED FROM 101 AFTER THE FOLD 6 BETA PASS. A burst would not scan from a stock iPhone
         * camera, and while the main cause was the CRT shader over the panel, the byte budget was
         * the second half of it: 320 bytes per code landed on a 69-module symbol, and 101 was a
         * ceiling loose enough to have let that through without comment. 57 is version 10 -- above
         * where the current 160-byte budget lands, with room for the header to grow, and below the
         * density that failed on hardware. A bound only does its job if the real value is near it.
         */
        val long = "x".repeat(3000)
        QrBurst.plan(FieldTransmission("HQ-6", long)).forEach {
            assertTrue(it.size <= 57, "code is ${it.size} modules across, too dense to scan easily")
        }
    }

    @Test
    fun `every frame of a long CJK burst still decodes at the tightened budget`() {
        /*
         * The budget change is a change to the CHUNKER's input, and the chunker splits on UTF-8
         * bytes. A smaller budget means more chunks and more chances to split near a multi-byte
         * boundary, so the burst is re-proven by DECODING every frame and reassembling -- the
         * standing rule for anything machine-read -- rather than by counting frames.
         */
        val long = "北嶺確認、車両二台、西へ移動中。".repeat(12)
        val frames = QrBurst.plan(FieldTransmission("HQ-6", long))
        assertTrue(frames.size > 1, "the fixture is too short to exercise multi-frame reassembly")

        val r = FieldLinkReassembler()
        var received: LinkEvent? = null
        frames.forEach {
            val e = r.accept("QR", decode(it), 1_000L)
            if (e is LinkEvent.Received) received = e
        }
        assertEquals(LinkEvent.Received(FieldTransmission("HQ-6", long)), received)
    }

    @Test
    fun `the grid is square and the finder patterns are where a camera expects them`() {
        val f = QrBurst.encode("QOS1:1:1/1|HQ-6|x")
        assertEquals(f.size * f.size, f.modules.size)
        // Three finder patterns: top-left, top-right, bottom-left. Their absence is the single most
        // likely reason a code that looks right does not scan.
        listOf(0 to 0, f.size - 7 to 0, 0 to f.size - 7).forEach { (ox, oy) ->
            assertTrue(f.isDark(ox + 0, oy + 0), "finder corner missing at $ox,$oy")
            assertTrue(f.isDark(ox + 6, oy + 6), "finder corner missing at $ox,$oy")
            assertTrue(!f.isDark(ox + 1, oy + 1), "finder ring not hollow at $ox,$oy")
            assertTrue(f.isDark(ox + 3, oy + 3), "finder centre missing at $ox,$oy")
        }
    }

    @Test
    fun `out-of-bounds reads are dark-free rather than crashes`() {
        // The renderer walks the grid and a rounding error at the edge must not take the screen down.
        val f = QrBurst.encode("x")
        assertTrue(!f.isDark(-1, 0))
        assertTrue(!f.isDark(0, -1))
        assertTrue(!f.isDark(f.size, 0))
        assertTrue(!f.isDark(0, f.size))
    }
}

/** Minimal LuminanceSource over a BitMatrix, so the encoder's output can be fed back to the reader. */
private class BitMatrixLuminanceSource(private val matrix: BitMatrix) :
    LuminanceSource(matrix.width, matrix.height) {

    override fun getRow(y: Int, row: ByteArray?): ByteArray {
        val out = if (row != null && row.size >= width) row else ByteArray(width)
        for (x in 0 until width) out[x] = if (matrix.get(x, y)) 0 else 0xFF.toByte()
        return out
    }

    override fun getMatrix(): ByteArray {
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                out[y * width + x] = if (matrix.get(x, y)) 0 else 0xFF.toByte()
            }
        }
        return out
    }
}
