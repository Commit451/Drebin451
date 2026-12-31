package com.commit451.drebin451.model

import kotlinx.serialization.Serializable

/** Only the owner receives the roster. Membership never transfers project ownership. */
@Serializable
data class Organization(
    val id: String,
    val name: String,
    val isOwner: Boolean,
    val members: List<OrganizationMember> = emptyList(),
)

@Serializable
data class OrganizationMember(val uid: String, val displayName: String)

@Serializable
data class CreateOrganizationRequest(val name: String)

@Serializable
data class AddOrganizationMemberRequest(val emailOrId: String)