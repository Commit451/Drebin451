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

    @Test
    fun `organization release details are not broadcast to a device topic`() {
        assertEquals("A new release is available", newVersionPushBody("Secret", "Team only", organizationShared = true))
    }

    @Test
    fun `release push includes the release name and optional note`() {
        assertEquals("1.2.3 is available\nFixed login", newVersionPushBody("1.2.3", "  Fixed login  "))
        assertEquals("A new release is available", newVersionPushBody("", "  "))
    }
}
