package com.quantumos.files.storage

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** How a text file spells its letters. A save uses the same spelling the file had. */
class TextEncoding(val label: String, val charset: Charset, val mark: ByteArray = ByteArray(0))

/**
 * A file read as text. [exact] is false when writing the same text back would change the file, and
 * such a file can be read but not edited.
 */
class TextDocument(val text: String, val encoding: TextEncoding, val exact: Boolean)

/*
 * Tells text from everything else.
 *
 * Decoding with `toString(UTF_8)` never fails: it puts a replacement character where it doesn't
 * understand the bytes. So a photo opened as text, and SAVE then wrote the replacement characters
 * over the photo. Here a file is text only if every byte makes sense.
 */
object TextCodec {

    /** Bigger files are left to other tools. An editor that holds a film in memory helps nobody. */
    const val MAX_BYTES = 2 * 1024 * 1024

    /** Longer texts can be read here but not edited, because the editor holds them in one piece. */
    const val MAX_EDIT_CHARS = 200_000

    val UTF8 = TextEncoding("UTF-8", Charsets.UTF_8)
    private val marked = listOf(
        TextEncoding("UTF-8", Charsets.UTF_8, byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())),
        TextEncoding("UTF-16", Charsets.UTF_16LE, byteArrayOf(0xFF.toByte(), 0xFE.toByte())),
        TextEncoding("UTF-16", Charsets.UTF_16BE, byteArrayOf(0xFE.toByte(), 0xFF.toByte())),
    )
    private val shiftJis = runCatching { TextEncoding("SHIFT-JIS", Charset.forName("windows-31j")) }.getOrNull()

    /** Lines for the screen. A very long one is cut into pieces, because one piece would freeze it. */
    fun linesToShow(text: String): List<String> =
        text.lines().flatMap { if (it.length > 2_000) it.chunked(2_000) else listOf(it) }

    /** Null when the bytes aren't text. */
    fun decode(bytes: ByteArray): TextDocument? {
        if (bytes.size > MAX_BYTES) return null
        val byMark = marked.firstOrNull { it.mark.size <= bytes.size && it.mark.indices.all { i -> bytes[i] == it.mark[i] } }
        val candidates = if (byMark != null) listOf(byMark) else listOfNotNull(UTF8, shiftJis)
        for (encoding in candidates) {
            val text = strictly(bytes, encoding) ?: continue
            if (text.any { it < ' ' && it !in "\t\n\r\u000C\u001B" }) return null
            return TextDocument(text, encoding, exact = encode(text, encoding)?.contentEquals(bytes) == true)
        }
        return null
    }

    /** Null when [encoding] has no way to write one of the characters. */
    fun encode(text: String, encoding: TextEncoding): ByteArray? = runCatching {
        val body = encoding.charset.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .encode(CharBuffer.wrap(text))
        encoding.mark + ByteArray(body.remaining()).also { body.get(it) }
    }.getOrNull()

    private fun strictly(bytes: ByteArray, encoding: TextEncoding): String? = runCatching {
        encoding.charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, encoding.mark.size, bytes.size - encoding.mark.size))
            .toString()
    }.getOrNull()
}
