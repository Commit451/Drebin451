package com.commit451.drebin451.model

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppVersionSerializationTest {
    @Test
    fun `release metadata contains all files but no storage locations`() {
        val files = listOf(
            ReleaseFile("a", "Game.dmg", 500, "private/path/a"),
            ReleaseFile("b", "Game.apk", 300, "private/path/b"),
        )
        val release = AppVersion(id = "version-1", appId = "owner:game", projectId = "game", files = files)
        val encoded = Json.encodeToString(release)
        val metadata = Json.parseToJsonElement(encoded).jsonObject
        assertTrue("files" in metadata)
        assertFalse("fileName" in metadata || "contentType" in metadata || "versionCode" in metadata)
        assertFalse("private/path" in encoded || "storagePath" in encoded || "downloadUrl" in encoded)
        val parsed = Json.decodeFromString<AppVersion>(encoded)
        assertEquals(800, parsed.totalBytes)
        assertEquals("game-version-1.zip", parsed.archiveFileName)
        assertEquals(files.map { it.copy(storagePath = "") }, parsed.files)
    }

    @Test
    fun `package and single file responses never decode as projects or releases`() {
        val client = Json { ignoreUnknownKeys = true }
        assertFailsWith<SerializationException> {
            client.decodeFromString<App>("""{"applicationId":"test.game","shareId":"share"}""")
        }
        assertFailsWith<SerializationException> {
            client.decodeFromString<AppVersion>("""{"projectId":"game","fileName":"game.apk","fileSizeBytes":1}""")
        }
        assertFailsWith<SerializationException> {
            client.decodeFromString<AppVersion>("""{"applicationId":"test.game","files":[]}""")
        }
    }

    @Test
    fun `only portable basenames can become ZIP entries`() {
        for (name in listOf("../escape", "folder\\file", "file.", "con.txt", "LPT1", "dir:stream", "bad\rname", "x".repeat(256))) {
            assertFalse(BuildFiles.isValidFileName(name), name)
        }
        for (name in listOf("My Game.dmg", "bin", "Photo 🎮.zip", "game.APK")) {
            assertTrue(BuildFiles.isValidFileName(name), name)
        }
    }
}
