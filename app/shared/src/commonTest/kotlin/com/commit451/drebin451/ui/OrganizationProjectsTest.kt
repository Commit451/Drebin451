package com.commit451.drebin451.ui

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.PaginatedResponse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OrganizationProjectsTest {
    private val alpha = App(id = "owner:a", projectId = "a", label = "Alpha", ownerName = "Alex", shareId = "link")
    private val beta = App(id = "owner:b", projectId = "b", label = "Beta", shareId = "second")

    @Test
    fun pickerLoadsAllPagesAndDoesNotDuplicateReorderedProjects() = runTest {
        val calls = mutableListOf<String?>()
        val projects = organizationProjects { token ->
            calls += token
            if (token == null) PaginatedResponse(listOf(beta), "next") else PaginatedResponse(listOf(beta, alpha), null)
        }
        assertEquals(listOf(null, "next"), calls)
        assertEquals(listOf(alpha, beta), projects)
    }

    @Test
    fun pickerRejectsARepeatedCursorRatherThanSilentlyDroppingProjects() = runTest {
        assertFailsWith<IllegalStateException> { organizationProjects { PaginatedResponse(listOf(alpha), "repeated") } }
    }

    @Test
    fun removingALinkPreservesTheOrganizationRowWithoutSharingItAgain() {
        val both = alpha.copy(sharedVia = listOf("Studio", "Team"))
        val inherited = both.copy(shareId = "")
        assertEquals(listOf(inherited, beta), listOf(both, beta).withoutDirectShare(alpha.id))
        assertEquals(listOf(beta), listOf(alpha, beta).withoutDirectShare(alpha.id))
        assertEquals("Via Studio, Team • Alex", inherited.sharingLabel())
        assertEquals("Shared by Alex", alpha.sharingLabel())
        assertTrue(both.sharingLabel().contains("directly"))
        assertTrue(both.removeShareMessage().contains("Studio, Team"))
    }
}
