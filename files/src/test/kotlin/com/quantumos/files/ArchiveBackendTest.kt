package com.quantumos.files

import com.quantumos.files.storage.ArchiveBackend
import com.quantumos.files.storage.SafeWrite
import com.quantumos.files.storage.WriteResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArchiveBackendTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun a_photo_does_not_open_and_a_note_does() {
        val archive = ArchiveBackend(folder.root)
        File(folder.root, "photo.jpg").writeBytes(byteArrayOf(-1, -40, -1, -32, 0, 16))
        assertNull(archive.readDocument("photo.jpg"))
        assertTrue(archive.createFile("", "note.txt", "first"))
        assertEquals("first", archive.readDocument("note.txt")!!.text)
    }

    @Test
    fun a_new_file_never_replaces_an_old_one() {
        val archive = ArchiveBackend(folder.root)
        assertTrue(archive.createFile("", "note.txt", "first"))
        assertFalse(archive.createFile("", "note.txt", "second"))
        assertEquals("first", archive.readDocument("note.txt")!!.text)
    }

    @Test
    fun a_failed_save_leaves_the_old_version() {
        val archive = ArchiveBackend(folder.root)
        assertTrue(archive.createFile("", "note.txt", "first"))
        // Something in the way of the new version stands in for a full disk.
        val inTheWay = SafeWrite.unfinished(File(folder.root, "note.txt")).apply { mkdir() }
        File(inTheWay, "x").writeText("x")
        assertEquals(WriteResult.UNCHANGED, archive.writeBytes("note.txt", "second".toByteArray()))
        assertEquals("first", archive.readDocument("note.txt")!!.text)
        inTheWay.deleteRecursively()
        assertEquals(WriteResult.SAVED, archive.writeBytes("note.txt", "second".toByteArray()))
        assertArrayEquals("second".toByteArray(), File(folder.root, "note.txt").readBytes())
    }

    @Test
    fun a_very_long_name_can_be_saved() {
        val name = "x".repeat(251) + ".txt"
        val archive = ArchiveBackend(folder.root)
        assertTrue(archive.createFile("", name, "first"))
        assertEquals(WriteResult.SAVED, archive.writeBytes(name, "second".toByteArray()))
    }

    @Test
    fun an_unfinished_save_is_not_listed() {
        SafeWrite.unfinished(File(folder.root, "note.txt")).writeText("half")
        assertTrue(ArchiveBackend(folder.root).list("").isEmpty())
    }

    @Test
    fun the_root_cannot_be_deleted() {
        val archive = ArchiveBackend(folder.root)
        assertTrue(archive.createFile("", "note.txt", "first"))
        assertFalse(archive.delete(""))
        assertFalse(archive.delete("."))
        assertTrue(archive.delete("note.txt"))
        assertTrue(folder.root.exists())
    }
}
