package com.commit451.drebin451.firebase

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.Organization
import com.commit451.drebin451.model.OrganizationMember
import com.google.cloud.firestore.DocumentReference
import com.google.cloud.firestore.DocumentSnapshot
import com.google.cloud.firestore.FieldValue
import com.google.cloud.firestore.Firestore
import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException

internal class OrganizationNotFound : RuntimeException("Organization not found.")
internal class OrganizationForbidden : RuntimeException("Only the organization owner can do that.")
internal class InvalidOrganization(message: String) : IllegalArgumentException(message)

/** The owner is implicit. Only additional members receive projects in Shared. */
internal data class OrganizationRecord(
    val id: String = "",
    val name: String = "",
    val ownerUserId: String = "",
    val memberIds: List<String> = emptyList(),
) {
    fun requireOwner(uid: String) {
        if (ownerUserId != uid) throw OrganizationForbidden()
    }
}

/** Use the same authorization and redaction for Shared, project details and release access. */
internal fun App.forViewer(
    uid: String,
    directInstanceId: String?,
    organizations: Map<String, OrganizationRecord>,
): App? {
    if (uid == ownerUserId) return this
    val direct = instanceId.isNotBlank() && instanceId == directInstanceId
    val sources = organizationIds.mapNotNull(organizations::get)
        .filter { it.ownerUserId == ownerUserId && uid in it.memberIds }
        .map { it.name }.distinct().sorted()
    if (!direct && sources.isEmpty()) return null
    // The share token itself grants permanent, independent access. Membership must not reveal it.
    return copy(organizationIds = emptyList(), sharedVia = sources, shareId = if (direct) shareId else "")
}

internal suspend fun Firestore.readDocuments(refs: Collection<DocumentReference>): List<DocumentSnapshot> =
    refs.distinct().chunked(100).flatMap { getAll(*it.toTypedArray()).await() }

private const val MEMBER_NOT_FOUND = "Use an existing member ID or a verified Drebin451 email address."
private val organizationIdPattern = Regex("[A-Za-z0-9]{20}")
private val memberIdPattern = Regex("[A-Za-z0-9_-]{1,128}")

/** An unverified email on a password account isn't proof of identity. Never use a cached profile email. */
private suspend fun verifiedUid(email: String): String? = try {
    FirebaseAuth.getInstance().getUserByEmailAsync(email).await()
        .takeIf { it.isEmailVerified && !it.isDisabled }?.uid
} catch (e: FirebaseAuthException) {
    if (e.authErrorCode == AuthErrorCode.USER_NOT_FOUND || e.authErrorCode == AuthErrorCode.EMAIL_NOT_FOUND) null
    else throw e
}

internal class OrganizationStore(private val db: Firestore) {
    private val organizations = db.collection("organizations")
    private val users = db.collection("users")
    private val projects = db.collection("projects")

    private fun organization(id: String): DocumentReference {
        require(organizationIdPattern.matches(id)) { "Invalid organization ID." }
        return organizations.document(id)
    }

    private fun DocumentSnapshot.record() = toObject(OrganizationRecord::class.java) ?: throw OrganizationNotFound()

    private fun owned(uid: String) = organizations.whereEqualTo("ownerUserId", uid)
    private fun joined(uid: String) = organizations.whereArrayContains("memberIds", uid)

    suspend fun memberships(uid: String): Map<String, OrganizationRecord> =
        joined(uid).get().await().documents.associate { it.id to it.record() }

    suspend fun forProject(app: App): Map<String, OrganizationRecord> =
        db.readDocuments(app.organizationIds.map(::organization)).filter { it.exists() }.associate { it.id to it.record() }

    suspend fun list(uid: String): List<Organization> {
        val managed = owned(uid).get().await().documents.map { it.record() }
        val ids = managed.flatMap { it.memberIds }.distinct()
        val names = db.readDocuments(ids.map { users.document(it) }).associate { it.id to it.getString("displayName") }
        val mine = managed.map { org ->
            val members = org.memberIds.map { OrganizationMember(it, names[it].orEmpty()) }
            Organization(org.id, org.name, isOwner = true, members = members)
        }
        val others = memberships(uid).values.map { Organization(it.id, it.name, isOwner = false) }
        return (mine + others).sortedBy { it.name.lowercase() }
    }

    suspend fun create(uid: String, input: String): Organization {
        val name = input.trim()
        require(name.isNotBlank() && BuildFiles.isValidLabel(name)) {
            "Use an organization name of up to ${BuildFiles.MAX_LABEL_LENGTH} characters on one line."
        }
        val ref = organizations.document()
        ref.create(OrganizationRecord(ref.id, name, uid)).await()
        return Organization(ref.id, name, isOwner = true)
    }

    suspend fun addMember(id: String, uid: String, emailOrId: String) {
        val ref = organization(id)
        val input = emailOrId.trim()
        val memberId = if ('@' in input) {
            require(input.length <= 320 && input.count { it == '@' } == 1 &&
                !input.startsWith('@') && !input.endsWith('@') && input.none { it.isWhitespace() || it.isISOControl() }
            ) { MEMBER_NOT_FOUND }
            // Authorize before the external lookup, then re-check inside the write transaction.
            ref.get().await().record().requireOwner(uid)
            verifiedUid(input) ?: throw InvalidOrganization(MEMBER_NOT_FOUND)
        } else input
        require(memberIdPattern.matches(memberId)) { MEMBER_NOT_FOUND }
        db.runTransaction { tx ->
            val org = tx.get(ref).get().record()
            org.requireOwner(uid)
            if (memberId == uid) throw InvalidOrganization("You already own this organization.")
            if (!tx.get(users.document(memberId)).get().exists()) throw InvalidOrganization(MEMBER_NOT_FOUND)
            tx.update(ref, "memberIds", FieldValue.arrayUnion(memberId))
            Unit
        }.await()
    }

    suspend fun removeMember(id: String, uid: String, memberId: String) {
        require(memberIdPattern.matches(memberId)) { "Invalid member ID." }
        val ref = organization(id)
        db.runTransaction { tx ->
            val org = tx.get(ref).get().record()
            if (uid != memberId || uid !in org.memberIds) org.requireOwner(uid)
            if (memberId == org.ownerUserId) throw InvalidOrganization("The owner cannot leave the organization.")
            tx.update(ref, "memberIds", FieldValue.arrayRemove(memberId))
            Unit
        }.await()
    }

    /** The assignment lives on the project, so deleting and recreating its ID never inherits access. */
    suspend fun assignProject(id: String, uid: String, projectId: String, assigned: Boolean) {
        require(BuildFiles.isValidProjectId(projectId)) { "Invalid project ID." }
        val ref = organization(id)
        val project = projects.document(Firebasis.appDocId(uid, projectId))
        db.runTransaction { tx ->
            tx.get(ref).get().record().requireOwner(uid)
            val app = tx.get(project).get().toObject(App::class.java) ?: throw ProjectNotFound()
            if (app.ownerUserId != uid) throw ProjectForbidden()
            tx.update(project, "organizationIds", if (assigned) FieldValue.arrayUnion(id) else FieldValue.arrayRemove(id))
            Unit
        }.await()
    }

    suspend fun delete(id: String, uid: String) {
        val ref = organization(id)
        db.runTransaction { tx ->
            tx.get(ref).get().record().requireOwner(uid)
            val assigned = tx.get(projects.whereArrayContains("organizationIds", id)).get().documents
            assigned.forEach { tx.update(it.reference, "organizationIds", FieldValue.arrayRemove(id)) }
            tx.delete(ref)
            Unit
        }.await()
    }

    /** Called after the account's projects have been removed. Never delete another owner's projects. */
    suspend fun removeAccount(uid: String) {
        owned(uid).get().await().documents.forEach { it.reference.delete().await() }
        joined(uid).get().await().documents.forEach {
            it.reference.update("memberIds", FieldValue.arrayRemove(uid)).await()
        }
    }
}
