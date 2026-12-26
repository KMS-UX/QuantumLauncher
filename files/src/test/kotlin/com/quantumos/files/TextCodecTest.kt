package com.quantumos.files

import com.quantumos.files.storage.TextCodec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import kotlin.random.Random

class TextCodecTest {

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test
    fun a_photo_is_not_text() {
        assertNull(TextCodec.decode(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00)))
        assertNull(TextCodec.decode(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
    }

    @Test
    fun japanese_text_keeps_its_spelling() {
        val text = "天気は晴れ。\r\nﾃｽﾄ ABC"
        for (name in listOf("UTF-8", "windows-31j")) {
            val file = text.toByteArray(Charset.forName(name))
            val document = TextCodec.decode(file)!!
            assertEquals(text, document.text)
            assertTrue(document.exact)
            assertArrayEquals(file, TextCodec.encode(document.text, document.encoding))
        }
    }

    @Test
    fun marks_at_the_start_are_kept_and_not_shown() {
        val file = bytes(0xEF, 0xBB, 0xBF) + "memo".toByteArray()
        val document = TextCodec.decode(file)!!
        assertEquals("memo", document.text)
        assertArrayEquals(file, TextCodec.encode("memo", document.encoding))
        val wide = bytes(0xFF, 0xFE) + "電波".toByteArray(Charsets.UTF_16LE)
        assertEquals("電波", TextCodec.decode(wide)!!.text)
        assertArrayEquals(wide, TextCodec.encode("電波", TextCodec.decode(wide)!!.encoding))
    }

    @Test
    fun a_letter_the_spelling_lacks_is_refused_and_never_replaced() {
        val document = TextCodec.decode("天気".toByteArray(Charset.forName("windows-31j")))!!
        assertNull(TextCodec.encode("天気 😀", document.encoding))
    }

    @Test
    fun an_empty_file_can_be_edited() {
        assertTrue(TextCodec.decode(ByteArray(0))!!.exact)
    }

    @Test
    fun a_huge_file_is_left_alone() {
        assertNotNull(TextCodec.decode(ByteArray(TextCodec.MAX_BYTES) { 'a'.code.toByte() }))
        assertNull(TextCodec.decode(ByteArray(TextCodec.MAX_BYTES + 1) { 'a'.code.toByte() }))
    }

    /** Whatever the bytes are, a file that says it's exact comes back the same. */
    @Test
    fun saving_without_an_edit_never_changes_a_file() {
        val random = Random(26)
        repeat(20_000) {
            val file = if (it % 2 == 0) random.nextBytes(random.nextInt(12))
            else ByteArray(random.nextInt(12)) { (0x20 + random.nextInt(0xE0)).toByte() }
            val document = TextCodec.decode(file) ?: return@repeat
            val back = TextCodec.encode(document.text, document.encoding)
            assertEquals(document.exact, back != null && back.contentEquals(file))
            if (document.encoding.label == "UTF-8") assertTrue(document.exact)
        }
        assertFalse(TextCodec.decode(bytes(0x41))!!.text.isEmpty())
    }
}
