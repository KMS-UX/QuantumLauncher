package com.quantumos.files

import com.quantumos.files.viewmodel.TerminalArgs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalArgsTest {

    private val names = listOf("Camera", "Camera backup", "notes.txt", "Notes.TXT", "Plan.md")

    @Test
    fun a_name_with_a_space_is_one_name() {
        assertEquals("Camera backup", TerminalArgs.match(names, "Camera backup"))
        assertEquals("Camera backup", TerminalArgs.match(names, "\"Camera backup\""))
        assertEquals("Camera", TerminalArgs.match(names, "Camera"))
        assertNull(TerminalArgs.match(names, "Camera back"))
    }

    @Test
    fun letter_case_may_differ_only_when_one_entry_fits() {
        assertEquals("Plan.md", TerminalArgs.match(names, "plan.MD"))
        assertEquals("notes.txt", TerminalArgs.match(names, "notes.txt"))
        assertNull(TerminalArgs.match(names, "NOTES.txt"))
        assertNull(TerminalArgs.match(names, ""))
    }

    @Test
    fun the_text_starts_after_the_whole_name() {
        assertEquals("Camera backup" to "new text", TerminalArgs.nameAndText(names, "Camera backup new text"))
        assertEquals("Notes.TXT" to "x", TerminalArgs.nameAndText(names, "Notes.TXT x"))
        assertEquals("notes.txt" to "x", TerminalArgs.nameAndText(names, "notes.txt x"))
        assertEquals("My notes.txt" to "x", TerminalArgs.nameAndText(listOf("my", "My notes.txt"), "my notes.txt x"))
        assertEquals("a b.txt" to "hello there", TerminalArgs.nameAndText(names, "\"a b.txt\" hello there"))
        assertEquals("log.txt" to "one two", TerminalArgs.nameAndText(emptyList(), "log.txt one two"))
        assertNull(TerminalArgs.nameAndText(names, "Camera"))
        assertNull(TerminalArgs.nameAndText(names, ""))
    }

    @Test
    fun a_new_name_stays_in_its_folder() {
        assertTrue(TerminalArgs.isPlainName("log 1.txt"))
        for (bad in listOf("", " ", "..", ".", "a/b", "..\\x", "a\nb")) assertFalse(bad, TerminalArgs.isPlainName(bad))
    }
}
