package com.commit451.drebin451.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class OrganizationRole {
    @SerialName("member") Member,
    @SerialName("owner") Owner,
}

/** Organization roles are independent of who owns each project. */
@Serializable
data class Organization(
    val id: String,
    val name: String,
    val isOwner: Boolean,
    val members: List<OrganizationMember> = emptyList(),
    val projects: List<OrganizationProject> = emptyList(),
) {
    val ownerCount: Int get() = members.count { it.role == OrganizationRole.Owner }
}

/** Non-owners see a blank uid for other roster entries. Project IDs still identify contributors. */
@Serializable
data class OrganizationMember(
    val uid: String,
    val displayName: String,
    val role: OrganizationRole,
)

@Serializable
data class OrganizationProject(val appId: String, val name: String, val ownerName: String)

@Serializable
data class CreateOrganizationRequest(val name: String)

@Serializable
data class AddOrganizationMemberRequest(
    val emailOrId: String,
    val role: OrganizationRole = OrganizationRole.Member,
)

@Serializable
data class ChangeOrganizationRoleRequest(val role: OrganizationRole)