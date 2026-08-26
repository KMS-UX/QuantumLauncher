package com.quantumos.core

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/*
 * QR BURST — the transport that reaches a device with nothing installed on it.
 *
 * WHY THIS EXISTS ALONGSIDE THE BLE FIELD NET, rather than instead of it. FIELD NET was built to be
 * universal across OPERATING SYSTEMS, and it is. The Director then asked for something universal
 * across PEOPLE — talking to someone who will not install an app — and measured against that, BLE
 * GATT fails: a raw GATT service needs a scanner on the far end. Web Bluetooth, the obvious
 * alternative, does not exist on iOS at all.
 *
 * What does reach anyone is a CAMERA. Both iOS and Android read QR codes from the stock camera app
 * with nothing installed, nothing paired and no network. The unit holds up a code; the other person
 * points their phone at it. That is also the most on-theme thing in this OS — holding an instrument
 * up to be read is what a field tool does.
 *
 * THE PROTOCOL WORK WAS ALREADY DONE, which is why this is small. `FieldLink`'s frames are printable
 * UTF-8, chunked to a byte budget, with reassembly, ordering and duplicate handling written and
 * tested. A burst is the same frames on a screen instead of over a radio. Nothing new is invented.
 *
 * IT IS ONE-WAY, AND THAT IS A PROPERTY, NOT A GAP. The far end can READ a code with the camera they
 * already have; they cannot GENERATE one without software, which is the whole thing being avoided.
 * Callers must say so rather than letting the Operator discover it — see the burst surface's copy.
 *
 * AND IT DOES NOT SOLVE ADDRESSING. A burst is addressed physically — you point the screen at one
 * person — which sidesteps the problem rather than fixing it. The BLE net still broadcasts to every
 * linked unit, and a per-callsign channel there is still a view of a broadcast. Real addressing means
 * a recipient field in the frame and a protocol version bump; the two are independent.
 */

/** One code in a burst: the payload, its position in the sequence, and its module grid. */
data class QrFrame(
    val index: Int,
    val total: Int,
    val payload: String,
    /** Square module grid, row-major. True is a dark module. */
    val modules: BooleanArray,
    val size: Int,
) {
    fun isDark(x: Int, y: Int): Boolean =
        x in 0 until size && y in 0 until size && modules[y * size + x]

    // Generated equals/hashCode would compare the array by identity; a data class holding an array
    // is a known trap and this one is compared in tests.
    override fun equals(other: Any?): Boolean =
        other is QrFrame && index == other.index && total == other.total &&
            payload == other.payload && size == other.size && modules.contentEquals(other.modules)

    override fun hashCode(): Int =
        ((index * 31 + total) * 31 + payload.hashCode()) * 31 + modules.contentHashCode()
}

object QrBurst {

    /**
     * Bytes of payload per code.
     *
     * NOT the format's maximum. A version-40 QR holds about 2,900 bytes, and a code that dense is
     * miserable to scan off a phone screen across a table — the modules end up smaller than the
     * camera can resolve at any comfortable distance. This is sized so a burst frame stays a
     * mid-range version that reads instantly at arm's length, and long messages become several
     * codes rather than one unreadable one. Speed of scanning beats fewer codes.
     *
     * **Lowered from 320 after the Fold 6 beta pass**, where a burst would not scan from a stock
     * iPhone camera. The primary cause was the CRT shader over the panel (see LitPanel.kt) and this
     * is the second, smaller half of the same finding: 320 bytes at correction level M lands on a
     * version-13 symbol, 69 modules across. On the Fold's cover screen that is a module about eleven
     * pixels wide before the quiet zone, and a hand-held camera at conversational distance is
     * resolving three or four of those pixels per module — enough for a dedicated scanner app,
     * marginal for the stock camera this feature exists to reach. 160 bytes lands near version 8, 49
     * modules across: HALF AGAIN the module size for one extra frame on a typical message. The
     * stated principle was already "speed of scanning beats fewer codes"; the number simply had not
     * been chosen against a real camera yet.
     */
    const val BYTES_PER_CODE = 160

    /**
     * Error correction level.
     *
     * M (~15% recovery) rather than L. A code on a screen gets glare, a fingerprint, and a camera
     * held at an angle; the extra redundancy costs a little density and buys a scan that works the
     * first time. Not Q or H — those grow the code enough to hurt more than they help here.
     */
    val CORRECTION: ErrorCorrectionLevel = ErrorCorrectionLevel.M

    /**
     * Split a transmission into the codes that carry it.
     *
     * Uses `FieldLink`'s chunker, so a burst frame is byte-identical to what the radio would send —
     * one wire format, one set of tests, and a frame read off a screen can be typed straight into a
     * BLE tool if anyone ever needs to.
     */
    fun plan(tx: FieldTransmission, msgId: Int = 1): List<QrFrame> {
        val payloads = FieldLink.chunkTransmission(tx, msgId, BYTES_PER_CODE)
        return payloads.mapIndexed { i, payload -> encode(payload, i + 1, payloads.size) }
    }

    /** Encode one payload into a module grid. */
    fun encode(payload: String, index: Int = 1, total: Int = 1): QrFrame {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to CORRECTION,
            // UTF-8 explicitly: the default is ISO-8859-1, which cannot carry the CJK this OS
            // routinely handles. A code that silently mangles Japanese would be the same defect the
            // chunker's codepoint handling exists to prevent, arriving one layer up.
            EncodeHintType.CHARACTER_SET to "UTF-8",
            // Zero quiet zone here; the RENDERER owns the margin. Baking it into the matrix would
            // make the module grid a mix of data and padding, and every caller would have to know
            // which was which to size the code on screen.
            EncodeHintType.MARGIN to 0,
        )
        // 0x0 asks ZXing for the natural size for this payload rather than scaling to a pixel
        // target -- the caller is drawing vector squares, not a bitmap, so the module grid is what
        // it wants and any scaling here would only throw information away.
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints)
        val size = matrix.width
        val modules = BooleanArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                modules[y * size + x] = matrix.get(x, y)
            }
        }
        return QrFrame(index = index, total = total, payload = payload, modules = modules, size = size)
    }
}
