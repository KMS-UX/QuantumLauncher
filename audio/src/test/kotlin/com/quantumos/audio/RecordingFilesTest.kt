package com.quantumos.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

class RecordingFilesTest {

    private val hongKong = ZoneId.of("Asia/Hong_Kong")
    private val noon = 1_798_257_600_000L // 2026-12-26 04:00 UTC

    @Test
    fun names_carry_the_local_time() {
        assertEquals("field_log_2026-12-26_120000.aac", RecordingFiles.newName(noon, hongKong, emptySet()))
    }

    @Test
    fun a_taken_name_is_never_reused() {
        val first = RecordingFiles.newName(noon, hongKong, emptySet())
        val second = RecordingFiles.newName(noon, hongKong, setOf(first))
        assertEquals("field_log_2026-12-26_120000-2.aac", second)
        assertEquals("field_log_2026-12-26_120000-3.aac", RecordingFiles.newName(noon, hongKong, setOf(first, second)))
        assertEquals("note-2", RecordingFiles.free("note", setOf("note")))
    }

    @Test
    fun an_old_recording_is_exported_as_sound() {
        assertEquals("field_log_001.m4a", RecordingFiles.exportName("field_log_001.mp4"))
        assertEquals("field_log_x.aac", RecordingFiles.exportName("field_log_x.aac"))
    }

    @Test
    fun an_imported_name_cannot_leave_its_folder() {
        assertEquals("song.mp3", RecordingFiles.safeName("../../recordings/song.mp3"))
        assertEquals("song.mp3", RecordingFiles.safeName("..\\song.mp3"))
        assertEquals("import", RecordingFiles.safeName("  .. "))
    }
}
