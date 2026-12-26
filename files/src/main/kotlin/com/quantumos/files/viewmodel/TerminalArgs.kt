package com.quantumos.files.viewmodel

/**
 * File names typed in the terminal.
 *
 * Splitting at spaces made `rm Camera backup` erase `Camera`. A name is now everything that was
 * typed, or everything in quotes, and it must fit exactly one entry.
 */
object TerminalArgs {

    fun unquote(typed: String): String {
        val t = typed.trim()
        return if (t.length >= 2 && t.first() == t.last() && t.first() in "\"'") t.substring(1, t.length - 1) else t
    }

    /** The entry that [typed] means, or null when there is none or more than one. */
    fun match(names: List<String>, typed: String): String? {
        val name = unquote(typed)
        return names.firstOrNull { it == name } ?: names.filter { it.equals(name, ignoreCase = true) }.singleOrNull()
    }

    /**
     * Splits `name text...`. The name is what stands in quotes, else the longest entry that [rest]
     * begins with, else the first word.
     */
    fun nameAndText(names: List<String>, rest: String): Pair<String, String>? {
        val line = rest.trim()
        val quote = line.firstOrNull()?.takeIf { it in "\"'" }
        val end = if (quote != null) line.indexOf(quote, 1) else -1
        val name: String
        val text: String
        if (end > 0) {
            name = line.substring(1, end)
            text = line.substring(end + 1)
        } else {
            val fits = names.filter { line.startsWith("$it ", ignoreCase = true) }
            // What was typed exactly wins over the same name in other letter case.
            name = fits.filter { line.startsWith(it) }.maxByOrNull { it.length }
                ?: fits.maxByOrNull { it.length }
                ?: line.substringBefore(' ')
            text = line.drop(name.length)
        }
        return if (name.isBlank() || text.isBlank()) null else name to text.trim()
    }

    /** A new entry's name must stay in the folder it's made in. */
    fun isPlainName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it < ' ' }
}
