package com.commit451.drebin451.firebase

import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.Organization
import com.commit451.drebin451.model.OrganizationMember
import com.commit451.drebin451.model.OrganizationProject
import com.commit451.drebin451.model.OrganizationRole
import com.google.cloud.firestore.DocumentReference
import com.google.cloud.firestore.DocumentSnapshot
import com.google.cloud.firestore.FieldValue
import com.google.cloud.firestore.Filter
import com.google.cloud.firestore.Firestore
import com.google.cloud.firestore.Transaction
import com.google.cloud.firestore.annotation.IgnoreExtraProperties
import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException

internal class OrganizationNotFound : RuntimeException("Organization not found.")
internal class OrganizationForbidden : RuntimeException("Only organization owners can do that.")
internal class InvalidOrganization(message: String) : IllegalArgumentException(message)

/** Every owner is also a member. Write both arrays atomically under the same transaction. */
@IgnoreExtraProperties
internal data class OrganizationRecord(
    val id: String = "",
    val name: String = "",
    val memberIds: List<String> = emptyList(),
    val ownerIds: List<String> = emptyList(),
) {
    fun requireOwner(uid: String) {
        if (uid !in memberIds || uid !in ownerIds) throw OrganizationForbidden()
    }

    fun roleOf(uid: String): OrganizationRole = when (uid) {
        !in memberIds -> throw InvalidOrganization("That person isn't in this organization.")
        in ownerIds -> OrganizationRole.Owner
        else -> OrganizationRole.Member
    }

    fun adding(uid: String, role: OrganizationRole): OrganizationRecord {
        if (uid in memberIds) {
            if (role != roleOf(uid)) throw InvalidOrganization("Already in this organization. Use Edit role instead.")
            return this
        }
        return copy(memberIds = memberIds + uid).withRole(uid, role)
    }

    fun withRole(uid: String, role: OrganizationRole): OrganizationRecord {
        if (roleOf(uid) == role) return this
        return when (role) {
            OrganizationRole.Owner -> copy(ownerIds = ownerIds + uid)
            OrganizationRole.Member -> {
                if (ownerIds.size == 1) throw InvalidOrganization("Make someone else an owner first.")
                copy(ownerIds = ownerIds - uid)
            }
        }
    }

    fun without(uid: String): OrganizationRecord =
        withRole(uid, OrganizationRole.Member).copy(memberIds = memberIds - uid)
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
        .filter { ownerUserId in it.memberIds && uid in it.memberIds }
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

    private fun DocumentSnapshot.record(): OrganizationRecord {
        val org = toObject(OrganizationRecord::class.java) ?: throw OrganizationNotFound()
        // Legacy documents stored the sole owner outside memberIds. The first roster write
        // replaces that field, so a demoted creator cannot regain privileges on the next read.
        if (contains("ownerIds")) return org
        val owner = getString("ownerUserId") ?: throw OrganizationNotFound()
        return org.copy(memberIds = (listOf(owner) + org.memberIds).distinct(), ownerIds = listOf(owner))
    }

    private fun joined(uid: String) = organizations.where(
        Filter.or(Filter.arrayContains("memberIds", uid), Filter.equalTo("ownerUserId", uid)),
    )

    suspend fun memberships(uid: String): Map<String, OrganizationRecord> =
        joined(uid).get().await().documents.map { it.record() }.filter { uid in it.memberIds }.associateBy { it.id }

    suspend fun forProject(app: App): Map<String, OrganizationRecord> =
        db.readDocuments(app.organizationIds.map(::organization)).filter { it.exists() }.associate { it.id to it.record() }

    suspend fun list(uid: String): List<Organization> = describe(memberships(uid).values, uid)

    suspend fun view(id: String, uid: String): Organization {
        val org = organization(id).get().await().record()
        if (uid !in org.memberIds) throw OrganizationNotFound()
        return describe(listOf(org), uid).single()
    }

    /** Project summaries never contain a share token, even when the viewer is an org owner. */
    private suspend fun describe(groups: Collection<OrganizationRecord>, uid: String): List<Organization> {
        val ids = groups.flatMap { it.memberIds }.distinct()
        val names = db.readDocuments(ids.map { users.document(it) }).associate { it.id to it.getString("displayName") }
        val byId = groups.associateBy { it.id }
        val assigned = mutableMapOf<String, MutableList<OrganizationProject>>()
        byId.keys.chunked(10).forEach { chunk ->
            val docs = projects.whereArrayContainsAny("organizationIds", chunk)
                .select("ownerUserId", "ownerName", "label", "projectId", "organizationIds").get().await()
            for (doc in docs.documents) {
                val app = doc.toObject(App::class.java)
                for (id in app.organizationIds) {
                    if (id !in chunk || app.ownerUserId !in byId.getValue(id).memberIds) continue
                    assigned.getOrPut(id) { mutableListOf() }.add(
                        OrganizationProject(doc.id, app.label.ifBlank { app.projectId }, app.ownerName),
                    )
                }
            }
        }
        return groups.map { org ->
            val owner = org.roleOf(uid) == OrganizationRole.Owner
            val people = org.memberIds.map { member ->
                val visibleId = if (owner || member == uid) member else ""
                OrganizationMember(visibleId, names[member].orEmpty(), org.roleOf(member))
            }.sortedWith(compareByDescending<OrganizationMember> { it.role == OrganizationRole.Owner }
                .thenBy { it.displayName.lowercase() })
            Organization(org.id, org.name, owner, people, assigned[org.id].orEmpty().sortedBy { it.name.lowercase() })
        }.sortedBy { it.name.lowercase() }
    }

    suspend fun create(uid: String, input: String): Organization {
        val name = input.trim()
        require(name.isNotBlank() && BuildFiles.isValidLabel(name)) {
            "Use an organization name of up to ${BuildFiles.MAX_LABEL_LENGTH} characters on one line."
        }
        val ref = organizations.document()
        val org = OrganizationRecord(ref.id, name, memberIds = listOf(uid), ownerIds = listOf(uid))
        val creator = OrganizationMember(uid, users.document(uid).get().await().getString("displayName").orEmpty(), OrganizationRole.Owner)
        ref.create(org).await()
        return Organization(ref.id, name, isOwner = true, members = listOf(creator))
    }

    suspend fun addMember(id: String, uid: String, emailOrId: String, role: OrganizationRole) {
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
            tx.set(ref, org.adding(memberId, role))
            Unit
        }.await()
    }

    suspend fun changeRole(id: String, uid: String, memberId: String, role: OrganizationRole) {
        require(memberIdPattern.matches(memberId)) { "Invalid member ID." }
        val ref = organization(id)
        db.runTransaction { tx ->
            val org = tx.get(ref).get().record()
            org.requireOwner(uid)
            tx.set(ref, org.withRole(memberId, role))
            Unit
        }.await()
    }

    suspend fun removeMember(id: String, uid: String, memberId: String) {
        require(memberIdPattern.matches(memberId)) { "Invalid member ID." }
        val ref = organization(id)
        db.runTransaction { tx ->
            val org = tx.get(ref).get().record()
            if (uid != memberId || uid !in org.memberIds) org.requireOwner(uid)
            if (memberId in org.memberIds) {
                val updated = org.without(memberId)
                // Membership removal must not leave a latent grant that reappears on rejoining.
                detach(tx, id, memberId)
                tx.set(ref, updated)
            }
            Unit
        }.await()
    }

    private fun detach(tx: Transaction, id: String, contributor: String? = null) {
        val assigned = tx.get(projects.whereArrayContains("organizationIds", id).select("ownerUserId")).get().documents
        for (doc in assigned) {
            if (contributor == null || doc.getString("ownerUserId") == contributor) {
                tx.update(doc.reference, "organizationIds", FieldValue.arrayRemove(id))
            }
        }
    }

    /** The assignment lives on the project, so deleting and recreating its ID never inherits access. */
    suspend fun assignProject(id: String, uid: String, projectId: String, assigned: Boolean) {
        // Owners can withdraw an existing assignment by full app ID, never add someone else's app.
        val qualified = !assigned && ':' in projectId
        val owner = if (qualified) projectId.substringBefore(':') else uid
        val localId = if (qualified) projectId.substringAfter(':') else projectId
        require(memberIdPattern.matches(owner) && BuildFiles.isValidProjectId(localId)) { "Invalid project ID." }
        val ref = organization(id)
        val project = projects.document(Firebasis.appDocId(owner, localId))
        db.runTransaction { tx ->
            tx.get(ref).get().record().requireOwner(uid)
            val app = tx.get(project).get().toObject(App::class.java) ?: throw ProjectNotFound()
            if (app.ownerUserId != owner || (owner != uid && id !in app.organizationIds)) throw ProjectNotFound()
            tx.update(project, "organizationIds", if (assigned) FieldValue.arrayUnion(id) else FieldValue.arrayRemove(id))
            Unit
        }.await()
    }

    suspend fun delete(id: String, uid: String) {
        val ref = organization(id)
        db.runTransaction { tx ->
            tx.get(ref).get().record().requireOwner(uid)
            detach(tx, id)
            tx.delete(ref)
            Unit
        }.await()
    }

    /** Account deletion removes the account's projects first. Co-owned groups must survive. */
    suspend fun removeAccount(uid: String) {
        for (doc in joined(uid).get().await().documents) {
            db.runTransaction { tx ->
                val snapshot = tx.get(doc.reference).get()
                if (!snapshot.exists()) return@runTransaction
                val org = snapshot.record()
                if (uid !in org.memberIds) return@runTransaction
                if (org.ownerIds == listOf(uid)) {
                    detach(tx, org.id)
                    tx.delete(doc.reference)
                } else {
                    detach(tx, org.id, uid)
                    tx.set(doc.reference, org.without(uid))
                }
                Unit
            }.await()
        }
    }
}
