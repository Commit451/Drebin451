package com.commit451.drebin451

import kotlin.test.Test
import kotlin.test.assertEquals

class VersionNoteTest {

    @Test
    fun `version notes are trimmed`() {
        assertEquals("Release notes", normalizeVersionNote("  Release notes  "))
    }

    @Test
    fun `version notes are capped at max length`() {
        val note = "x".repeat(MAX_NOTE_LENGTH + 5)

        assertEquals(MAX_NOTE_LENGTH, normalizeVersionNote(note).length)
    }

    @Test
    fun `deleting a version note stores the blank note`() {
        assertEquals("", normalizeVersionNote("   "))
    }
}
