package com.quantumos.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VoicePackTest {

    private val root = File.createTempFile("voice", "").apply { delete(); mkdirs() }
    private val pack = VoicePack(root)

    @AfterTest
    fun clean() { root.deleteRecursively() }

    /** ir_version, then a graph of [size] bytes: the outline of a real .onnx file. */
    private fun onnx(size: Int): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0x08, 0x08, 0x3A))
        var n = size
        while (n >= 0x80) { write((n and 0x7F) or 0x80); n = n ushr 7 }
        write(n)
        write(ByteArray(size))
    }.toByteArray()

    private fun files(mark: Byte = 1) = linkedMapOf(
        "model.onnx" to onnx(5000),
        "tokens.txt" to byteArrayOf(mark),
        "voices.bin" to ByteArray(VoicePack.VOICE_BLOCK_BYTES * 2),
        "espeak-ng-data/phontab" to byteArrayOf(1),
        "espeak-ng-data/phonindex" to byteArrayOf(1),
        "espeak-ng-data/phondata" to byteArrayOf(1),
        "espeak-ng-data/intonations" to byteArrayOf(1),
        "espeak-ng-data/en_dict" to byteArrayOf(1),
        "espeak-ng-data/lang/gmw/en-US" to byteArrayOf(1, 2, 3),
        "README.md" to ByteArray(0),
    )

    private fun import(files: Map<String, ByteArray>) {
        val intake = pack.Intake()
        files.forEach { (path, bytes) -> intake.take(path, bytes.size.toLong(), bytes.inputStream()) }
        intake.install()
    }

    private fun put(dir: File, files: Map<String, ByteArray>) = files.forEach { (path, bytes) ->
        File(dir, path).apply { parentFile.mkdirs() }.writeBytes(bytes)
    }

    private fun mark() = File(pack.live, "tokens.txt").readBytes().single()

    @Test
    fun aWholeImportGoesLive_andReplacesTheOldOne() {
        import(files(1))
        assertEquals(emptyList(), pack.missing())
        assertTrue(pack.hasMarker())
        import(files(2))
        assertEquals(2, mark())
        assertEquals(listOf("kokoro"), root.list()!!.toList())
    }

    @Test
    fun aStoppedImportLeavesTheOldVoiceAlone() {
        import(files(1))
        val intake = pack.Intake()
        files(2).entries.take(4).forEach { (p, b) -> intake.take(p, b.size.toLong(), b.inputStream()) }
        // The app dies here. The next start:
        VoicePack(root).settle()
        assertEquals(1, mark())
        assertEquals(emptyList(), pack.missing())
        assertEquals(listOf("kokoro"), root.list()!!.toList())
    }

    @Test
    fun anArchiveWithAFileMissingOrCutShortIsRefused() {
        val error = assertFailsWith<IOException> { import(files() - "espeak-ng-data/phontab") }
        assertTrue("phontab" in error.message!!)
        assertFailsWith<IOException> {
            pack.Intake().take("tokens.txt", 10, byteArrayOf(1).inputStream())
        }
        assertFailsWith<IOException> { pack.Intake().take("../../out", 1, byteArrayOf(1).inputStream()) }
        assertFalse(pack.live.exists())
    }

    @Test
    fun aCrashBetweenTheTwoRenamesIsFinished() {
        import(files(2))
        pack.live.renameTo(File(root, "kokoro.incoming"))
        put(File(root, "kokoro.previous"), files(1))
        VoicePack(root).settle()
        assertEquals(2, mark())
        assertEquals(listOf("kokoro"), root.list()!!.toList())
    }

    @Test
    fun withNoCompleteNewVoice_theOldOneComesBack() {
        put(File(root, "kokoro.previous"), files(1))
        put(File(root, "kokoro.incoming"), files(2) - "voices.bin")
        VoicePack(root).settle()
        assertEquals(1, mark())
    }

    @Test
    fun anOldInstallWithoutAMarkerKeepsWorking_andGetsOne() {
        put(pack.live, files() + (VoicePack.PATCHED_VOICES to ByteArray(8)))
        pack.settle()
        assertEquals(emptyList(), pack.missing())
        assertFalse(pack.hasMarker())
        pack.adopt()
        assertTrue(pack.hasMarker())
        File(pack.live, VoicePack.PATCHED_VOICES).writeBytes(ByteArray(99))   // rewritten at every start
        assertEquals(emptyList(), pack.missing())
        File(pack.live, "espeak-ng-data/lang/gmw/en-US").writeBytes(ByteArray(1))
        assertEquals(listOf("espeak-ng-data/lang/gmw/en-US"), pack.missing())
    }

    @Test
    fun anOldHalfInstallIsRecognised() {
        put(pack.live, files() - "espeak-ng-data/phontab")
        assertEquals(listOf("espeak-ng-data/phontab"), pack.missing())
        put(pack.live, files() + ("model.onnx" to onnx(5000).copyOf(3000)))
        assertTrue(pack.missing().single().startsWith("model.onnx"))
    }

    @Test
    fun halfAMarkerIsNoMarker() {
        import(files())
        val marker = File(pack.live, "import-complete.txt")
        marker.writeText(marker.readText().dropLast(30))
        assertFalse(pack.hasMarker())
        assertEquals(emptyList(), pack.missing())
    }

    @Test
    fun guard_remembersAStartThatNeverCameBack() {
        val flag = File(root, "starting")
        val first = StartGuard(flag)
        assertTrue(first.arm())
        // Killed here. The next process:
        val second = StartGuard(flag)
        assertTrue(second.held)
        assertFalse(second.arm())
        assertTrue(StartGuard(flag).held, "it stays held until the Operator says otherwise")
        second.release()
        assertTrue(second.arm())
        second.done()
        assertFalse(StartGuard(flag).held)
    }

    @Test
    fun guard_isClearedByTheLastOfTwoStarts() {
        val flag = File(root, "starting")
        val guard = StartGuard(flag)
        guard.arm(); guard.arm()
        guard.done()
        assertTrue(flag.exists())
        guard.done()
        assertFalse(flag.exists())
    }

    @Test
    fun guard_refusesWhenItCannotWrite() {
        val blocked = File(root, "file").apply { writeText("x") }
        assertFalse(StartGuard(File(blocked, "starting")).arm())
    }
}
