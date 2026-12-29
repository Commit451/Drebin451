package com.commit451.drebin451

import com.commit451.drebin451.push.PushData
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
    fun `release push includes the release name and optional note`() {
        assertEquals("1.2.3 is available\nFixed login", newVersionPushBody("1.2.3", "  Fixed login  "))
        assertEquals("A new release is available", newVersionPushBody("", "  "))
    }

    @Test
    fun `new version push deep link points at private app version route`() {
        assertEquals(
            "drebin451://app/owner:com.example.app/version-1",
            PushData.appVersionDeepLink("owner:com.example.app", "version-1"),
        )
    }

    @Test
    fun `new version notification deep link uses public release share route`() {
        assertEquals(
            "https://drebin451.com/app/share-token-123/releases/version-1",
            newVersionPushDeepLink("share-token-123", "version-1"),
        )
    }
}
