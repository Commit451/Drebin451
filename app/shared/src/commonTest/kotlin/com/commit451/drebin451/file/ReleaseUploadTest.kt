package com.commit451.drebin451.file

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.ReleaseFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ReleaseUploadTest {
    private val project = App(id = "me:Runner.v2", projectId = "Runner.v2")
    private val existing = AppVersion(
        id = "r1", appId = project.id, projectId = project.projectId,
        files = listOf(ReleaseFile("f1", "Runner.ipa", 45)),
    )

    private fun pick(name: String, size: Long = 123) = PickedFile(name, size, "handle")
    private val upload = ReleaseUpload(
        files = listOf(pick("Ångström 🎮.dmg"), pick("Runner.APK"), pick("README")),
        projectId = "arcade", projectName = " 我的游戏 ", versionName = " α 1.0 ", note = " First line\nSecond line ",
    )

    @Test
    fun createUsesPlainIdAndUtf8FieldsRegardlessOfExtensions() {
        assertEquals(
            mapOf(
                "projectId" to "arcade", "projectName" to "我的游戏",
                "versionName" to "α 1.0", "note" to "First line\nSecond line",
            ),
            upload.fields(),
        )
        val single = ReleaseUpload(listOf(pick("runner.apk")), projectId = "arcade")
        assertEquals(mapOf("projectId" to "arcade"), single.fields())
    }

    @Test
    fun projectDetailCannotRenameOrRetargetAndAddCannotChangeReleaseMetadata() {
        val target = mapOf("projectId" to project.projectId, "expectedAppId" to project.id)
        assertEquals(target + upload.fields().filterKeys { it in setOf("versionName", "note") }, upload.fields(project))
        assertEquals(target, upload.fields(project, existing))
        assertFailsWith<IllegalArgumentException> { upload.fields(addTo = existing) }
        assertFailsWith<IllegalArgumentException> { upload.fields(project, existing.copy(appId = "other")) }
        assertFailsWith<IllegalArgumentException> { upload.fields(project, existing.copy(projectId = "other")) }
        assertFailsWith<IllegalArgumentException> { upload.fields(project.copy(id = "")) }
    }

    @Test
    fun validatesDistinctSafeBasenamesIncludingExistingEntries() {
        for (name in listOf("", ".", "..", "../Game", "win\\name", "a\"b", "bad\rname", "bad\nname", "\u202E.txt", "é".repeat(128))) {
            assertNotNull(listOf(pick(name)).selectionProblem(), name)
        }
        assertNotNull(listOf(pick("README"), pick("ReadMe")).selectionProblem())
        assertNotNull(listOf(pick("runner.IPA")).selectionProblem(existing))
        assertNull(listOf(pick("runner.apk"), pick("runner.dmg"), pick("runner.zip")).selectionProblem(existing))
        assertNull(listOf(pick("é".repeat(127) + "x")).selectionProblem())
    }

    @Test
    fun validatesTotalFileCountAndPerFileLimitsButAllowsUnknownProviderSize() {
        val maximum = List(BuildFiles.MAX_FILES) { pick("file-$it", BuildFiles.MAX_FILE_SIZE_BYTES) }
        assertNull(maximum.selectionProblem())
        assertNull(maximum.dropLast(1).selectionProblem(existing))
        assertNotNull(maximum.selectionProblem(existing))
        assertNotNull((maximum + pick("extra")).selectionProblem())
        assertNotNull(emptyList<PickedFile>().selectionProblem())
        assertNotNull(listOf(pick("zero", 0)).selectionProblem())
        assertNotNull(listOf(pick("too-big", BuildFiles.MAX_FILE_SIZE_BYTES + 1)).selectionProblem())
        assertNull(listOf(pick("unknown", -1)).selectionProblem())
    }

    @Test
    fun validatesIdsLabelsAndNotesBeforeOpeningTheNetwork() {
        for (id in listOf("", "project:game", "-bad", "my game", "a".repeat(101))) {
            assertFailsWith<IllegalArgumentException> { upload.copy(projectId = id).fields() }
        }
        val label = "z".repeat(BuildFiles.MAX_LABEL_LENGTH)
        upload.copy(projectName = label, versionName = label, note = "a".repeat(MAX_NOTE_LENGTH)).fields()
        assertFailsWith<IllegalArgumentException> { upload.copy(projectName = label + "z").fields() }
        assertFailsWith<IllegalArgumentException> { upload.copy(versionName = "first\nsecond").fields(project) }
        assertFailsWith<IllegalArgumentException> { upload.copy(note = "a".repeat(MAX_NOTE_LENGTH + 1)).fields() }
    }

    @Test
    fun iconsHaveTheirOwnSizeLimit() {
        UploadBody.Icon(pick("icon.png", BuildFiles.MAX_ICON_BYTES))
        UploadBody.Icon(pick("icon.jpeg", -1))
        assertFailsWith<IllegalArgumentException> { UploadBody.Icon(pick("icon.png", 0)) }
        assertFailsWith<IllegalArgumentException> { UploadBody.Icon(pick("icon.jpg", BuildFiles.MAX_ICON_BYTES + 1)) }
    }

    @Test
    fun downloadNamesPreserveUnicodeAndExtensionsWithoutTrustingPaths() {
        fun name(input: String) = existing.download(ReleaseFile(fileName = input)).fileName
        for (name in listOf("Ångström 🎮.dmg", "Game.ipa", "data.zip", "readme", "app.apk")) {
            assertEquals(name, name(name))
        }
        assertEquals("safe.exe", name("../a\\safe.exe"))
        assertEquals("download", name(".."))
        assertEquals("download", name("evil\nname"))
    }
}
