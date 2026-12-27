package com.quantumos.core

/** The text isn't the JSON that was expected. */
class UnreadableFeed(message: String) : Exception(message)

/*
 * A small, strict JSON reader.
 *
 * WHY :core HAS ONE. A weather warning feed has to be tested against the real thing, and Android's
 * `org.json` is only a stub outside a phone. Objects become Map, arrays List, numbers Double.
 * Anything malformed, cut short or followed by stray text throws [UnreadableFeed]: half a warning
 * list must never pass for a whole one.
 */
internal object MiniJson {

    private const val MAX_DEPTH = 64

    fun parse(text: String): Any? {
        val reader = Reader(text)
        val value = reader.value(0)
        reader.end()
        return value
    }

    private class Reader(private val s: String) {
        private var i = 0

        private fun fail(what: String): Nothing = throw UnreadableFeed("$what at $i")

        private fun skip() {
            // A byte order mark in front is not JSON, but servers do send one.
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t' ||
                    (i == 0 && s[i] == '\uFEFF'))) i++
        }

        fun end() {
            skip()
            if (i != s.length) fail("text after the end")
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) fail("nested too deep")
            skip()
            if (i >= s.length) fail("ended early")
            return when (s[i]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }

        private fun word(text: String, value: Any?): Any? {
            if (!s.startsWith(text, i)) fail("unknown word")
            i += text.length
            return value
        }

        private fun obj(depth: Int): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++
            skip()
            if (peek() == '}') { i++; return out }
            while (true) {
                skip()
                if (peek() != '"') fail("name expected")
                val key = string()
                skip()
                if (peek() != ':') fail("colon expected")
                i++
                out[key] = value(depth + 1)
                skip()
                when (peek()) {
                    ',' -> i++
                    '}' -> { i++; return out }
                    else -> fail("comma expected")
                }
            }
        }

        private fun arr(depth: Int): List<Any?> {
            val out = ArrayList<Any?>()
            i++
            skip()
            if (peek() == ']') { i++; return out }
            while (true) {
                out += value(depth + 1)
                skip()
                when (peek()) {
                    ',' -> i++
                    ']' -> { i++; return out }
                    else -> fail("comma expected")
                }
            }
        }

        private fun peek(): Char = if (i < s.length) s[i] else fail("ended early")

        private fun string(): String {
            val out = StringBuilder()
            i++
            while (true) {
                val c = peek()
                i++
                when {
                    c == '"' -> return out.toString()
                    c == '\\' -> {
                        val e = peek()
                        i++
                        when (e) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) fail("ended early")
                                val code = s.substring(i, i + 4).toIntOrNull(16) ?: fail("bad escape")
                                out.append(code.toChar())
                                i += 4
                            }
                            else -> fail("bad escape")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun number(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDoubleOrNull() ?: fail("number expected")
        }
    }
}
