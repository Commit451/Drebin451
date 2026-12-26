package com.commit451.drebin451.ui

import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.PaginatedResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BuildDeletionOptionsTest {
    @Test
    fun allIncludesUnloadedPagesAndKeepsOnlyOneCopyOfEachId() = runTest {
        val versions = List(125) { build("id-$it", code = it.toLong()) }
        val pages = mapOf(
            null to PaginatedResponse(versions.take(50), "second"),
            "second" to PaginatedResponse(versions.subList(49, 99), "third"),
            "third" to PaginatedResponse(versions.drop(99)),
        )
        val options = fetchBuildDeletionOptions("app") { pages.getValue(it) }

        assertEquals(versions, options.all)
        assertEquals(listOf(100, 25), versionDeletionBatches(options.all).map { it.size })
        assertEquals(versions.last(), options.latest)
        assertEquals(versions.dropLast(1), options.allButLatest)
    }

    @Test
    fun latestMatchesHighestVersionCodeThenNewestUploadEvenForRepeatedVersions() {
        val rollback = build("rollback", code = 8, createdAt = 30)
        val original = build("original", code = 10, createdAt = 10)
        val reupload = build("reupload", code = 10, createdAt = 20)
        val options = BuildDeletionOptions(listOf(rollback, original, reupload))

        assertEquals(reupload, options.latest)
        assertEquals(listOf(rollback, original), options.allButLatest)
    }

    @Test
    fun exactTiesRetainOneBuildInServerOrder() {
        val first = build("a")
        val second = build("b")
        val options = BuildDeletionOptions(listOf(first, second))

        assertEquals(first, options.latest)
        assertEquals(listOf(second), options.allButLatest)
    }

    @Test
    fun noBuildsOrOneBuildNeverOffersAnEmptyCleanup() {
        val empty = BuildDeletionOptions(emptyList())
        assertNull(empty.latest)
        assertTrue(empty.all.isEmpty())
        assertTrue(empty.allButLatest.isEmpty())

        val only = build("only")
        val single = BuildDeletionOptions(listOf(only))
        assertEquals(listOf(only), single.all)
        assertEquals(only, single.latest)
        assertTrue(single.allButLatest.isEmpty())
    }

    @Test
    fun incompleteOrCyclicResultsCannotBeConfirmed() = runTest {
        assertFailsWith<IllegalStateException> {
            fetchBuildDeletionOptions("app") { token ->
                if (token != null) error("Page unavailable")
                PaginatedResponse(listOf(build("a")), "more")
            }
        }
        assertFailsWith<IllegalStateException> {
            fetchBuildDeletionOptions("app") { PaginatedResponse(listOf(build("a")), "repeated") }
        }
    }

    @Test
    fun unexpectedAppAbortsInsteadOfTargetingAnotherBuild() = runTest {
        assertFailsWith<IllegalStateException> {
            fetchBuildDeletionOptions("app") {
                PaginatedResponse(listOf(build("a"), build("b").copy(appId = "another-app")))
            }
        }
    }

    private fun build(id: String, code: Long = 1, createdAt: Long = 1) =
        AppVersion(id = id, appId = "app", versionCode = code, createdAt = createdAt)
}
