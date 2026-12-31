package com.commit451.drebin451.firebase

import com.commit451.drebin451.errorResponseForException
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.OrganizationRole.Member
import com.commit451.drebin451.model.OrganizationRole.Owner
import com.commit451.drebin451.statusForException
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class OrganizationsTest {
    private val org = OrganizationRecord("team", "Team", listOf("owner", "member"), listOf("owner"))
    private val project = App(
        id = "owner:app", ownerUserId = "owner", projectId = "app", instanceId = "current",
        shareId = "invitation", organizationIds = listOf(org.id, "other"),
    )
    private val orgs = mapOf(org.id to org, "other" to org.copy(id = "other", name = "Other", memberIds = emptyList()))

    @Test
    fun `only the owner sees all assignments and an organization alone never grants a share token`() {
        assertEquals(project, project.forViewer("owner", null, emptyMap()))
        assertNull(project.forViewer("stranger", null, orgs))
        val visible = project.copy(organizationIds = emptyList(), sharedVia = listOf("Team"), shareId = "")
        assertEquals(visible, project.forViewer("member", null, orgs))
        assertEquals(visible, project.forViewer("member", "previous", orgs))
        assertEquals(visible.copy(shareId = "invitation"), project.forViewer("member", "current", orgs))
    }

    @Test
    fun `membership and assignment must both be current for the contributor and the viewer`() {
        assertNull(project.forViewer("member", null, emptyMap()))
        assertNull(project.forViewer("member", null, mapOf(org.id to org.copy(memberIds = listOf("member")))))
        assertNull(project.copy(organizationIds = emptyList()).forViewer("member", null, orgs))
        assertNull(project.forViewer("member", "previous", emptyMap()))
        assertEquals(project.copy(organizationIds = emptyList()), project.forViewer("member", "current", emptyMap()))
        assertNull(project.copy(instanceId = "").forViewer("member", "", emptyMap()))
    }

    @Test
    fun `an independent membership survives removal from one organization`() {
        val both = orgs + ("other" to org.copy(id = "other", name = "Other"))
        assertEquals(listOf("Other", "Team"), project.forViewer("member", null, both)?.sharedVia)
        assertEquals(listOf("Other"), project.forViewer("member", null, both - "team")?.sharedVia)
    }

    @Test
    fun `role edits change administration not existing project ownership or membership`() {
        val promoted = org.withRole("member", Owner)
        promoted.requireOwner("member")
        assertEquals(promoted, promoted.withRole("member", Owner))
        val transferred = promoted.withRole("owner", Member)
        assertFailsWith<OrganizationForbidden> { transferred.requireOwner("owner") }
        assertEquals(listOf("member"), transferred.ownerIds)
        assertEquals(org.memberIds, transferred.memberIds)
        val visible = project.forViewer("member", null, mapOf(org.id to transferred))!!
        assertEquals("owner", visible.ownerUserId)
        assertEquals("", visible.shareId)
        assertEquals(listOf("member"), transferred.without("owner").memberIds)
    }

    @Test
    fun `the last owner cannot leave or be demoted and a role edit cannot add a user`() {
        assertFailsWith<InvalidOrganization> { org.withRole("owner", Member) }
        assertFailsWith<InvalidOrganization> { org.without("owner") }
        assertFailsWith<InvalidOrganization> { org.withRole("outsider", Owner) }
        assertFailsWith<InvalidOrganization> { org.adding("member", Owner) }
        val both = org.adding("another", Owner)
        assertEquals(both, both.adding("another", Owner))
        assertEquals(org, both.without("another"))
        assertEquals(Member, org.adding("new", Member).roleOf("new"))
    }

    @Test
    fun `wrapped transaction failures retain their status and user message`() {
        val forbidden = assertFailsWith<OrganizationForbidden> { org.requireOwner("member") }
        assertEquals(HttpStatusCode.Forbidden, statusForException(RuntimeException(forbidden)))
        assertEquals(HttpStatusCode.NotFound, statusForException(RuntimeException(OrganizationNotFound())))
        val invalid = RuntimeException(InvalidOrganization("Try again"))
        assertEquals(HttpStatusCode.BadRequest, statusForException(invalid))
        assertEquals("Try again", errorResponseForException(invalid)?.errorMessage)
    }
}
