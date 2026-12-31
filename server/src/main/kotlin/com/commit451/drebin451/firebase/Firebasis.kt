package com.commit451.drebin451.firebase

import com.commit451.drebin451.apikey.ApiKeys
import com.commit451.drebin451.firebase.Firebasis.CollectionApps
import com.commit451.drebin451.firebase.Firebasis.CollectionVersions
import com.commit451.drebin451.firebase.Firebasis.appDocId
import com.commit451.drebin451.firebase.Firebasis.deleteApp
import com.commit451.drebin451.model.ApiKey
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.Config
import com.commit451.drebin451.model.PaginatedResponse
import com.commit451.drebin451.model.PlanIds
import com.commit451.drebin451.model.PlanLimits
import com.commit451.drebin451.model.StorageBreakdown
import com.commit451.drebin451.model.User
import com.commit451.drebin451.model.storageBreakdownFor
import com.commit451.drebin451.share.ShareLinks
import com.commit451.drebin451.storage.B2ObjectStorage
import com.commit451.drebin451.storage.StoredObject
import com.commit451.drebin451.storage.StoredObjectInfo
import com.commit451.drebin451.stripe.StripeBilling
import com.commit451.drebin451.stripe.StripePlanReconciliationReport
import com.commit451.drebin451.stripe.StripeSubscriptionUpdate
import com.commit451.drebin451.stripe.decodeReconciliationDocuments
import com.commit451.drebin451.stripe.reconcileScannedStripePlanUser
import com.commit451.drebin451.stripe.reconcileStripePlanUsers
import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.firestore.DocumentReference
import com.google.cloud.firestore.Firestore
import com.google.cloud.firestore.Query
import com.google.cloud.firestore.Transaction
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.cloud.FirestoreClient
import org.slf4j.LoggerFactory
import java.io.File
import java.security.SecureRandom
import java.util.Base64

internal fun storageUsedBytesAfterReserve(plan: String, usedBytes: Long, bytes: Long): Long {
    val normalizedUsedBytes = usedBytes.coerceAtLeast(0)
    if (bytes <= 0) return normalizedUsedBytes
    val normalizedPlan = PlanLimits.normalized(plan)
    val limitBytes = PlanLimits.storageQuotaBytes(normalizedPlan)
    if (bytes > limitBytes - normalizedUsedBytes) {
        throw StorageQuotaExceededException(
            plan = normalizedPlan,
            usedBytes = normalizedUsedBytes,
            attemptedBytes = bytes,
            limitBytes = limitBytes,
        )
    }
    return normalizedUsedBytes + bytes
}

internal fun storageUsedBytesAfterRelease(usedBytes: Long, bytes: Long): Long {
    val normalizedUsedBytes = usedBytes.coerceAtLeast(0)
    if (bytes <= 0) return normalizedUsedBytes
    return (normalizedUsedBytes - bytes).coerceAtLeast(0)
}

internal fun App.withRecomputedVersionAggregate(remaining: List<AppVersion>): App {
    val latest = remaining.maxByOrNull { it.createdAt }
    return copy(
        latestVersionName = latest?.versionName ?: "",
        versionCount = remaining.size,
        updatedAt = remaining.maxOfOrNull { it.updatedAt } ?: updatedAt,
    )
}

internal data class BatchVersionDeletionPlan(
    val deletedVersions: List<AppVersion>,
    val missingVersionIds: List<String>,
    val remainingVersions: List<AppVersion>,
    val releasedStorageBytes: Long,
)

internal fun batchVersionDeletionPlan(
    versions: List<AppVersion>,
    requestedVersionIds: Set<String>,
): BatchVersionDeletionPlan {
    val existingIds = versions.mapTo(mutableSetOf()) { it.id }
    val deletedVersions = versions.filter { it.id in requestedVersionIds }
    return BatchVersionDeletionPlan(
        deletedVersions = deletedVersions,
        missingVersionIds = requestedVersionIds.filterNot { it in existingIds },
        remainingVersions = versions.filterNot { it.id in requestedVersionIds },
        releasedStorageBytes = deletedVersions.sumOf { it.totalBytes },
    )
}

private const val FilePrefix = "releases/files/"
private const val IconPrefix = "releases/icons/"

// Immutable, independent of user filenames, and scoped to the new catalog for reconciliation.
internal fun releaseStoragePath(uid: String, fileId: String) = "$FilePrefix$uid/$fileId"
internal fun projectIconPath(uid: String, key: String) = "$IconPrefix$uid/$key"

internal fun managedStorageKind(path: String): String = when {
    path.startsWith(FilePrefix) -> "file"
    path.startsWith(IconPrefix) -> "icon"
    else -> "unknown"
}

/**
 * Single entry point to Firebase on the server. Initializes the Admin SDK and wraps
 * Firestore. Build and icon bytes are stored in Backblaze B2 through [B2ObjectStorage].
 * Data is modelled as apps with nested version rows:
 *  - [CollectionApps] — one [App] per (owner, projectId), keyed by [appDocId].
 *  - [CollectionVersions] — one subcollection under each app, with one [AppVersion] per release.
 *
 * App-scoped version lists read the app's `releases` subcollection directly; cross-app version
 * lookups use a collection-group query on [CollectionVersions]. App and version list endpoints are
 * cursor-paginated by project update time or release publication time, with the ID as tie-breaker.
 *
 * Firebase Admin credentials are supplied by GitHub Actions and bundled in the private server
 * jar. Explicit environment settings override the bundle, and ordinary checkouts can use an
 * ignored local service-account file.
 */
object Firebasis {
    private val log = LoggerFactory.getLogger(Firebasis::class.java)

    private const val CollectionUsers = "users"
    private const val CollectionApps = "projects"
    private const val CollectionVersions = "releases"
    private const val CollectionSharedApps = "sharedProjects"
    private const val CollectionConfig = "config"
    private const val CollectionApiKeys = "apiKeys"
    private const val ConfigDocId = "app"
    private const val DefaultPageSize = 10
    private const val MaxPageSize = 50

    private val secureRandom = SecureRandom()

    private val objectStorage: B2ObjectStorage by lazy { B2ObjectStorage() }

    private val credentials: GoogleCredentials by lazy {
        GoogleCredentials.fromStream(firebaseServiceAccountJson().inputStream())
    }

    private val firestore: Firestore by lazy { FirestoreClient.getFirestore() }
    internal val organizations by lazy { OrganizationStore(firestore) }

    fun initialize() {
        log.info("🔥 Initializing Firebase")
        val options = FirebaseOptions.builder()
            .setCredentials(credentials)
            .build()
        FirebaseApp.initializeApp(options)
    }

    // --- Auth ---

    data class AuthUser(val uid: String, val email: String, val name: String)

    /** Verifies a Firebase ID token and extracts the caller's identity. Throws on invalid token. */
    fun userIdFromAuth(idToken: String): AuthUser {
        val decoded = FirebaseAuth.getInstance().verifyIdToken(idToken)
        return AuthUser(
            uid = decoded.uid,
            email = decoded.email ?: "",
            name = decoded.name ?: "",
        )
    }

    /** Sends a Firebase Auth password-reset email without revealing whether the account exists. */
    suspend fun sendPasswordResetEmail(email: String) {
        PasswordResetEmailSender.send(email)
    }

    // --- Users ---

    private fun userDocument(uid: String) =
        firestore.collection(CollectionUsers).document(uid)

    /** Returns the existing user doc, or lazily creates it on first sign-in. */
    suspend fun getOrCreateUser(uid: String, email: String, displayName: String): User {
        val docRef = userDocument(uid)
        val snapshot = docRef.get().await()
        if (snapshot.exists()) {
            snapshot.toObject(User::class.java)?.let { return it }
        }
        val now = System.currentTimeMillis()
        val user = User(
            uid = uid,
            email = email,
            displayName = displayName,
            createdAt = now,
            plan = PlanIds.FREE,
            planUpdatedAt = now,
        )
        docRef.set(user).await()
        return user
    }

    /** The existing user doc, or null. Used to resolve an API key's owner (who already has one). */
    suspend fun getUser(uid: String): User? {
        val snapshot = userDocument(uid).get().await()
        return if (snapshot.exists()) snapshot.toObject(User::class.java) else null
    }

    suspend fun updateStripeCustomerId(uid: String, customerId: String): User {
        val ref = userDocument(uid)
        return firestore.runTransaction { txn ->
            val user = txn.get(ref).get().toObject(User::class.java)
                ?: throw IllegalArgumentException("User not found")
            val updated = user.copy(stripeCustomerId = customerId)
            txn.update(ref, "stripeCustomerId", updated.stripeCustomerId)
            updated
        }.await()
    }

    suspend fun refreshStripePlan(uid: String): User {
        val user = getUser(uid) ?: throw IllegalArgumentException("User not found")
        if (!StripeBilling.isConfigured || user.stripeCustomerId.isBlank()) return user
        val now = System.currentTimeMillis()
        val update = StripeBilling.currentSubscriptionFor(user.stripeCustomerId)
            ?: StripeSubscriptionUpdate(
                uid = uid,
                customerId = user.stripeCustomerId,
                status = "none",
                plan = PlanIds.FREE,
            )
        return applyStripeSubscriptionUpdate(update.copy(uid = uid), syncedAt = now) ?: user
    }

    suspend fun refreshPlanIfStale(user: User): User {
        if (!StripeBilling.isConfigured || user.stripeCustomerId.isBlank()) return user
        val now = System.currentTimeMillis()
        if (user.planSyncedAt > 0 && now - user.planSyncedAt < StripeBilling.syncStaleMs) return user
        return try {
            refreshStripePlan(user.uid)
        } catch (t: Throwable) {
            log.warn("Failed to refresh Stripe plan for ${user.uid}", t)
            user
        }
    }

    /**
     * Rebuilds every billing-related entitlement from Stripe's current subscription state. The
     * collection scan is intentionally simple while the user count is small; users with neither a
     * Stripe customer nor a locally stored Pro plan are skipped without making a Stripe request.
     */
    suspend fun reconcileStripePlans(): StripePlanReconciliationReport {
        check(StripeBilling.isConfigured) { "Stripe billing is not configured" }
        val documents = firestore.collection(CollectionUsers)
            .get()
            .await()
            .documents
        val decodedUsers = decodeReconciliationDocuments(
            documents = documents,
            decode = { document -> document.toObject(User::class.java) },
            onFailure = { document, failure ->
                log.warn(
                    "Failed nightly Stripe reconciliation to decode Firestore user document ${document.id}",
                    failure,
                )
            },
        )
        return reconcileStripePlanUsers(
            users = decodedUsers.values,
            decodeFailureCount = decodedUsers.failedCount,
            refresh = { user -> reconcileStripePlan(user) },
            onFailure = { user, failure ->
                log.warn("Failed nightly Stripe reconciliation for user ${user.uid}", failure)
            },
        )
    }

    private suspend fun reconcileStripePlan(user: User): User =
        reconcileScannedStripePlanUser(
            scannedUser = user,
            verifyAndDowngradeOrphan = { scanned ->
                downgradeStripeOrphanIfStillCurrent(scanned.uid)
            },
            refreshCanonicalState = { current -> refreshStripePlan(current.uid) },
        )

    private suspend fun downgradeStripeOrphanIfStillCurrent(uid: String): User {
        val ref = userDocument(uid)
        val syncedAt = System.currentTimeMillis()
        return firestore.runTransaction { txn ->
            val current = txn.get(ref).get().toObject(User::class.java)
                ?: throw IllegalArgumentException("User not found")
            if (current.stripeCustomerId.isNotBlank()) return@runTransaction current

            val currentPlan = PlanLimits.normalized(current.plan)
            val updated = current.copy(
                stripeSubscriptionStatus = "none",
                plan = PlanIds.FREE,
                planUpdatedAt = if (currentPlan != PlanIds.FREE || current.planUpdatedAt == 0L) {
                    syncedAt
                } else {
                    current.planUpdatedAt
                },
                planSyncedAt = syncedAt,
            )
            txn.update(
                ref,
                mapOf(
                    "stripeSubscriptionStatus" to updated.stripeSubscriptionStatus,
                    "plan" to updated.plan,
                    "planUpdatedAt" to updated.planUpdatedAt,
                    "planSyncedAt" to updated.planSyncedAt,
                ),
            )
            updated
        }.await()
    }

    suspend fun applyStripeSubscriptionUpdate(
        update: StripeSubscriptionUpdate,
        syncedAt: Long = System.currentTimeMillis(),
    ): User? {
        val user = update.uid?.takeIf { it.isNotBlank() }?.let { getUser(it) }
            ?: userForStripeCustomerId(update.customerId)
            ?: update.subscriptionId.takeIf { it.isNotBlank() }
                ?.let { userForStripeSubscriptionId(it) }
            ?: return null
        return updateUserStripeSubscription(user, update, syncedAt)
    }

    private suspend fun updateUserStripeSubscription(
        user: User,
        update: StripeSubscriptionUpdate,
        syncedAt: Long,
    ): User {
        val ref = userDocument(user.uid)
        return firestore.runTransaction { txn ->
            val current = txn.get(ref).get().toObject(User::class.java)
                ?: throw IllegalArgumentException("User not found")
            val normalizedPlan = PlanLimits.normalized(update.plan)
            val currentPlan = PlanLimits.normalized(current.plan)
            val updated = current.copy(
                stripeCustomerId = update.customerId.ifBlank { current.stripeCustomerId },
                stripeSubscriptionId = update.subscriptionId.ifBlank { current.stripeSubscriptionId },
                stripeSubscriptionStatus = update.status.ifBlank { current.stripeSubscriptionStatus },
                stripePriceId = update.priceId.ifBlank { current.stripePriceId },
                stripeCurrentPeriodEnd = if (update.currentPeriodEnd > 0) {
                    update.currentPeriodEnd
                } else {
                    current.stripeCurrentPeriodEnd
                },
                plan = normalizedPlan,
                planUpdatedAt = if (normalizedPlan != currentPlan || current.planUpdatedAt == 0L) {
                    syncedAt
                } else {
                    current.planUpdatedAt
                },
                planSyncedAt = syncedAt,
            )
            txn.update(
                ref,
                mapOf(
                    "stripeCustomerId" to updated.stripeCustomerId,
                    "stripeSubscriptionId" to updated.stripeSubscriptionId,
                    "stripeSubscriptionStatus" to updated.stripeSubscriptionStatus,
                    "stripePriceId" to updated.stripePriceId,
                    "stripeCurrentPeriodEnd" to updated.stripeCurrentPeriodEnd,
                    "plan" to updated.plan,
                    "planUpdatedAt" to updated.planUpdatedAt,
                    "planSyncedAt" to updated.planSyncedAt,
                ),
            )
            updated
        }.await()
    }

    private suspend fun userForStripeCustomerId(customerId: String): User? {
        if (customerId.isBlank()) return null
        val snapshot = firestore.collection(CollectionUsers)
            .whereEqualTo("stripeCustomerId", customerId)
            .limit(1)
            .get()
            .await()
        return snapshot.documents.firstOrNull()?.toObject(User::class.java)
    }

    private suspend fun userForStripeSubscriptionId(subscriptionId: String): User? {
        if (subscriptionId.isBlank()) return null
        val snapshot = firestore.collection(CollectionUsers)
            .whereEqualTo("stripeSubscriptionId", subscriptionId)
            .limit(1)
            .get()
            .await()
        return snapshot.documents.firstOrNull()?.toObject(User::class.java)
    }

    private fun releaseStorageInTransaction(txn: Transaction, ref: DocumentReference, bytes: Long) {
        if (bytes <= 0) return
        val user = txn.get(ref).get().toObject(User::class.java) ?: return
        val nextUsedBytes = storageUsedBytesAfterRelease(user.releaseStorageBytes, bytes)
        txn.update(ref, "releaseStorageBytes", nextUsedBytes)
    }

    /** Per-app breakdown of [user]'s upload storage, computed from their owned apps and versions. */
    suspend fun storageBreakdown(user: User): StorageBreakdown {
        val apps = firestore.collection(CollectionApps)
            .whereEqualTo("ownerUserId", user.uid)
            .get()
            .await()
            .documents
            .mapNotNull { it.toObject(App::class.java) }
        val versions = firestore.collectionGroup(CollectionVersions)
            .whereEqualTo("ownerUserId", user.uid)
            .get()
            .await()
            .documents
            .mapNotNull { it.toObject(AppVersion::class.java) }
        return storageBreakdownFor(
            ownerUserId = user.uid,
            plan = user.plan,
            usedBytes = user.releaseStorageBytes,
            apps = apps,
            versions = versions,
        )
    }

    // --- API keys ---

    /** The caller's API keys, newest first (sorted in memory — no composite index). */
    suspend fun listApiKeys(uid: String): List<ApiKey> =
        firestore.collection(CollectionApiKeys)
            .whereEqualTo("ownerUserId", uid)
            .get()
            .await()
            .documents
            .mapNotNull { it.toObject(ApiKey::class.java) }
            .sortedByDescending { it.createdAt }

    suspend fun createApiKey(key: ApiKey) {
        firestore.collection(CollectionApiKeys).document(key.id).set(key).await()
    }

    suspend fun getApiKey(id: String): ApiKey? {
        val snapshot = firestore.collection(CollectionApiKeys).document(id).get().await()
        return if (snapshot.exists()) snapshot.toObject(ApiKey::class.java) else null
    }

    /** Deletes (revokes) a key. Callers perform any required existence/ownership checks first. */
    suspend fun deleteApiKey(id: String) {
        firestore.collection(CollectionApiKeys).document(id).delete().await()
    }

    /**
     * Resolves the owner of a presented API key by hashing the token and matching the stored
     * [ApiKey.tokenHash] (single equality query — no composite index). Returns null when no key
     * matches (caller maps that to 401). On a hit, [ApiKey.lastUsedAt] is bumped best-effort: a
     * failed write is logged but never blocks the API request the key was presented for.
     */
    suspend fun userForApiKey(token: String): User? {
        val snapshot = firestore.collection(CollectionApiKeys)
            .whereEqualTo("tokenHash", ApiKeys.hash(token))
            .limit(1)
            .get()
            .await()
        val doc = snapshot.documents.firstOrNull() ?: return null
        val key = doc.toObject(ApiKey::class.java)
        try {
            doc.reference.update("lastUsedAt", System.currentTimeMillis()).await()
        } catch (t: Throwable) {
            log.warn("Failed to bump lastUsedAt for api key ${key.id}", t)
        }
        return getUser(key.ownerUserId)
    }

    // --- Config ---

    /** App-wide client config from `config/app`, or defaults when the doc is absent. */
    suspend fun getConfig(): Config {
        val snapshot = firestore.collection(CollectionConfig).document(ConfigDocId).get().await()
        return if (snapshot.exists()) snapshot.toObject(Config::class.java)
            ?: Config() else Config()
    }

    // --- Apps ---

    /** Deterministic `projects` doc id so each projectId maps to exactly one app per owner. */
    fun appDocId(ownerUserId: String, projectId: String): String = "$ownerUserId:$projectId"

    private fun appDocument(appId: String) =
        firestore.collection(CollectionApps).document(appId)

    private fun sharedAppDocument(uid: String, appId: String) =
        userDocument(uid).collection(CollectionSharedApps).document(appId)

    private fun sharedAppsCollection(uid: String) =
        userDocument(uid).collection(CollectionSharedApps)

    private fun versionsCollection(appId: String) =
        appDocument(appId).collection(CollectionVersions)

    private fun versionDocument(appId: String, versionId: String) =
        versionsCollection(appId).document(versionId)

    /** Rename without touching releases, icon, share token, or the release-based sort order. */
    internal suspend fun renameProject(appId: String, uid: String, name: String): App {
        val ref = appDocument(appId)
        return firestore.runTransaction { txn ->
            val app = txn.get(ref).get().toObject(App::class.java) ?: throw ProjectNotFound()
            if (app.ownerUserId != uid) throw ProjectForbidden()
            txn.update(ref, "label", name)
            app.copy(label = name)
        }.await()
    }

    internal suspend fun changeIcon(appId: String, uid: String, icon: ProjectIcon?): App {
        val ref = appDocument(appId)
        val (updated, retired) = firestore.runTransaction { txn ->
            val app = txn.get(ref).get().toObject(App::class.java) ?: throw ProjectNotFound()
            if (app.ownerUserId != uid) throw ProjectForbidden()
            val next = app.withIcon(icon)
            txn.set(ref, next)
            next to app.iconStoragePath
        }.await()
        if (retired.isNotBlank() && retired != icon?.path) deleteBlob(retired)
        return updated
    }

    /**
     * The caller's own apps — most-recently-updated first. Neither direct nor organization
     * shares transfer ownership or count towards this account's storage.
     */
    suspend fun listApps(
        uid: String,
        pageSize: Int? = null,
        pageToken: String? = null
    ): PaginatedResponse<App> {
        val limit = sanitizePageSize(pageSize)
        val query = firestore.collection(CollectionApps)
            .whereEqualTo("ownerUserId", uid)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .orderBy("id", Query.Direction.ASCENDING)
            .withCursor(pageToken?.let(::decodePageToken))
            .limit(limit + 1)

        val apps = query.get()
            .await()
            .documents
            .mapNotNull { it.toObject(App::class.java) }
        return paginated(apps, limit) { app -> app.updatedAt to app.id }
    }

    /** Merge direct and organization grants before pagination. Never create a direct grant here. */
    suspend fun listSharedApps(
        uid: String,
        pageSize: Int? = null,
        pageToken: String? = null
    ): PaginatedResponse<App> {
        val limit = sanitizePageSize(pageSize)
        val cursor = pageToken?.let(::decodePageToken)
        return firestore.readSnapshot { tx -> tx.sharedPage(uid, limit, cursor) }
    }

    private fun Transaction.sharedPage(uid: String, limit: Int, cursor: PageCursor?): PaginatedResponse<App> {
        val direct = get(sharedAppsCollection(uid)).get().documents.associate { it.id to it.getString("instanceId") }
        val memberships = organizations.memberships(this, uid)
        val linked = readDocuments(direct.keys.map(::appDocument)).mapNotNull { it.toObject(App::class.java) }
        // Another owner can contribute projects to the same organization. Our own projects
        // sort alongside theirs but belong in Yours, so do not let them exhaust a Shared page.
        val sharedGroups = memberships.values.filter { it.memberIds.size > 1 }.map { it.id }
        val inherited = sharedGroups.chunked(10).flatMap { ids ->
            val query = firestore.collection(CollectionApps).whereArrayContainsAny("organizationIds", ids)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .orderBy("id", Query.Direction.ASCENDING)
                .limit(limit + 1)
            val visible = mutableListOf<App>()
            var page = query.withCursor(cursor)
            while (visible.size <= limit) {
                val docs = get(page).get().documents
                for (doc in docs) {
                    val app = doc.toObject(App::class.java)
                    if (app.ownerUserId == uid) continue
                    app.forViewer(uid, direct[app.id], memberships)?.let(visible::add)
                }
                if (docs.size <= limit) break
                page = query.startAfter(docs.last())
            }
            visible
        }
        val directApps = linked
            .filterNot { it.ownerUserId == uid }
            .mapNotNull { it.forViewer(uid, direct[it.id], memberships) }
        val apps = (inherited + directApps).distinctBy { it.id }
            .sortedWith(
                compareByDescending<App> { it.updatedAt }
                    .thenBy { it.id },
            )
        return paginated(apps.afterCursor(cursor), limit) { app -> app.updatedAt to app.id }
    }

    suspend fun getApp(appId: String): App? {
        val snapshot = appDocument(appId).get().await()
        return if (snapshot.exists()) snapshot.toObject(App::class.java) else null
    }

    private fun byShareId(shareId: String) =
        firestore.collection(CollectionApps).whereEqualTo("shareId", shareId).limit(1)

    suspend fun getAppByShareId(shareId: String): App? {
        if (shareId.isBlank()) return null
        return byShareId(shareId).get().await().documents.firstOrNull()?.toObject(App::class.java)
    }

    /**
     * Revokes the current public share URL by replacing the app's random share id. The old URL stops
     * resolving immediately because share-link resolution reads the current `projects/{id}.shareId`
     * field directly. Existing Shared rows are intentionally left alone; this only invalidates the
     * previous URL for future opens.
     */
    suspend fun refreshAppShareId(appId: String): App? {
        val appRef = appDocument(appId)
        return firestore.runTransaction { txn ->
            val existing =
                txn.get(appRef).get().toObject(App::class.java) ?: return@runTransaction null
            val updated = existing.copy(shareId = newShareId())
            txn.set(appRef, updated)
            updated
        }.await()
    }

    private fun Transaction.visibleApp(uid: String, app: App): App? {
        if (app.ownerUserId == uid) return app
        val instance = get(sharedAppDocument(uid, app.id)).get().getString("instanceId")
        return app.forViewer(uid, instance, organizations.forProject(this, app))
    }

    // Accept only an ID: an App loaded before the transaction could have an assignment that
    // ended before this viewer joined. Read the release in the same snapshot as the grants.
    private suspend fun <T> readProject(uid: String, appId: String, read: (Transaction, App) -> T): T {
        val ref = appDocument(appId)
        return firestore.readSnapshot { tx ->
            val app = tx.get(ref).get().toObject(App::class.java) ?: throw ProjectNotFound()
            val visible = tx.visibleApp(uid, app) ?: throw ProjectForbidden("You don't have access to this project.")
            read(tx, visible)
        }
    }

    internal suspend fun appForViewer(uid: String, appId: String): App = readProject(uid, appId) { _, app -> app }

    // Android routes notification taps through the same endpoint as shares. This longer
    // namespace cannot collide with a 24-character share token and grants no access.
    internal fun followTarget(app: App): String = "follow_${app.instanceId}"

    /**
     * Adds the app behind [shareId] to [uid]'s Shared collection. Owners do not get a redundant
     * shared row; re-opening a link is idempotent and bumps the row timestamp.
     */
    suspend fun addSharedApp(shareId: String, uid: String): App? {
        if (shareId.isBlank()) return null
        if (ShareLinks.isFollowTarget(shareId)) {
            val query = firestore.collection(CollectionApps)
                .whereEqualTo("instanceId", shareId.removePrefix("follow_")).limit(1)
            return firestore.readSnapshot { tx ->
                val app = tx.get(query).get().documents.firstOrNull()?.toObject(App::class.java)
                    ?: return@readSnapshot null
                tx.visibleApp(uid, app)
            }
        }
        // Token resolution and the grant must agree even if the owner rotates the link.
        return firestore.runTransaction { tx ->
            val app = tx.get(byShareId(shareId)).get().documents.firstOrNull()?.toObject(App::class.java)
                ?: return@runTransaction null
            if (app.ownerUserId == uid) return@runTransaction app
            val visible = app.forViewer(uid, app.instanceId, organizations.forProject(tx, app))
                ?: return@runTransaction null
            val now = System.currentTimeMillis()
            tx.set(
                sharedAppDocument(uid, app.id),
                mapOf(
                    "id" to app.id,
                    "appId" to app.id,
                    "instanceId" to app.instanceId,
                    "ownerUserId" to app.ownerUserId,
                    "addedAt" to now,
                    "updatedAt" to now,
                ),
            )
            visible
        }.await()
    }

    /** Removes [appId] from [uid]'s Shared collection. The owner's app and uploads are untouched. */
    suspend fun removeSharedApp(uid: String, appId: String) {
        sharedAppDocument(uid, appId).delete().await()
    }

    sealed class DeleteAppResult {
        object NotFound : DeleteAppResult()
        object Forbidden : DeleteAppResult()
        data class Deleted(val app: App, val versions: List<AppVersion>) : DeleteAppResult()
    }

    sealed class DeleteVersionResult {
        object NotFound : DeleteVersionResult()
        object Forbidden : DeleteVersionResult()
        data class Deleted(val version: AppVersion) : DeleteVersionResult()
    }

    sealed class DeleteVersionsResult {
        object NotFound : DeleteVersionsResult()
        object Forbidden : DeleteVersionsResult()
        data class Deleted(
            val versions: List<AppVersion>,
            val missingVersionIds: List<String>,
        ) : DeleteVersionsResult()
    }

    data class DeleteAccountResult(
        val deletedAppCount: Int,
        val deletedApiKeyCount: Int,
        val deletedOwnSharedAppCount: Int,
        val deletedSharedReferenceCount: Int,
    )

    /**
     * Permanently removes the server-side footprint for [uid], then deletes the Firebase Auth user.
     *
     * Firestore does not cascade subcollection deletes, so this explicitly cancels any active Stripe
     * subscription, removes owned app/version rows (and their B2 blobs), API keys, the user's own
     * Shared rows, other users' Shared rows that point at this user's apps, and finally the user
     * document. The Auth user is deleted last so a transient cleanup failure leaves the caller able
     * to retry with the same account.
     */
    suspend fun deleteAccount(uid: String): DeleteAccountResult {
        getUser(uid)?.let { StripeBilling.cancelSubscriptionForAccountDeletion(it) }

        val ownedApps = ownedAppsForAccountDeletion(uid)
        var deletedAppCount = 0
        for (app in ownedApps) {
            if (deleteApp(app.id, uid) is DeleteAppResult.Deleted) {
                deletedAppCount++
            }
        }

        organizations.removeAccount(uid)
        val deletedSharedReferences = deleteSharedAppReferencesForOwner(uid)
        val deletedOwnSharedApps = deleteOwnSharedApps(uid)
        val deletedApiKeys = deleteApiKeysForOwner(uid)
        userDocument(uid).delete().await()

        FirebaseAuth.getInstance().deleteUser(uid)

        return DeleteAccountResult(
            deletedAppCount = deletedAppCount,
            deletedApiKeyCount = deletedApiKeys,
            deletedOwnSharedAppCount = deletedOwnSharedApps,
            deletedSharedReferenceCount = deletedSharedReferences,
        )
    }

    private suspend fun ownedAppsForAccountDeletion(uid: String): List<App> =
        firestore.collection(CollectionApps)
            .whereEqualTo("ownerUserId", uid)
            .get()
            .await()
            .documents
            .mapNotNull { it.toObject(App::class.java) }

    private suspend fun deleteApiKeysForOwner(uid: String): Int {
        val refs = firestore.collection(CollectionApiKeys)
            .whereEqualTo("ownerUserId", uid)
            .get()
            .await()
            .documents
            .map { it.reference }
        return deleteDocuments(refs)
    }

    private suspend fun deleteOwnSharedApps(uid: String): Int {
        val refs = sharedAppsCollection(uid)
            .get()
            .await()
            .documents
            .map { it.reference }
        return deleteDocuments(refs)
    }

    private suspend fun deleteSharedAppReferencesForOwner(uid: String): Int {
        val refs = firestore.collectionGroup(CollectionSharedApps)
            .whereEqualTo("ownerUserId", uid)
            .get()
            .await()
            .documents
            .map { it.reference }
        return deleteDocuments(refs)
    }

    private suspend fun deleteDocuments(refs: List<DocumentReference>): Int {
        for (chunk in refs.chunked(450)) {
            val batch = firestore.batch()
            for (ref in chunk) {
                batch.delete(ref)
            }
            batch.commit().await()
        }
        return refs.size
    }

    /**
     * Deletes [appId] and its versions exactly once. Firestore app/version deletes and the
     * storage counter decrement happen in one transaction; Backblaze B2 object cleanup runs
     * afterwards and remains best-effort.
     */
    suspend fun deleteApp(appId: String, requesterUid: String): DeleteAppResult {
        val appRef = appDocument(appId)
        val result = firestore.runTransaction { txn ->
            val app = txn.get(appRef).get().toObject(App::class.java)
                ?: return@runTransaction DeleteAppResult.NotFound
            if (app.ownerUserId != requesterUid) return@runTransaction DeleteAppResult.Forbidden

            val versions = txn.get(versionsCollection(appId))
                .get()
                .documents
                .mapNotNull { it.toObject(AppVersion::class.java) }
            val releasedBytes = versions.sumOf { it.totalBytes }

            releaseStorageInTransaction(txn, userDocument(app.ownerUserId), releasedBytes)
            txn.delete(appRef)
            for (version in versions) {
                txn.delete(versionDocument(app.id, version.id))
            }
            DeleteAppResult.Deleted(app, versions)
        }.await()

        if (result is DeleteAppResult.Deleted) {
            for (version in result.versions) {
                version.files.forEach { deleteBlob(it.storagePath) }
            }
            deleteBlob(result.app.iconStoragePath)
        }
        return result
    }

    // --- Versions ---

    /** Newest publication first. Editing an older release must not change its sort order. */
    suspend fun listVersions(
        uid: String,
        appId: String,
        pageSize: Int? = null,
        pageToken: String? = null,
    ): PaginatedResponse<AppVersion> {
        val limit = sanitizePageSize(pageSize)
        val query = versionsCollection(appId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .orderBy("id", Query.Direction.ASCENDING)
            .withCursor(pageToken?.let(::decodePageToken))
            .limit(limit + 1)

        val versions = readProject(uid, appId) { tx, _ ->
            tx.get(query).get().documents.map { it.toObject(AppVersion::class.java) }
        }
        return paginated(versions, limit) { version -> version.versionCursor() }
    }

    internal suspend fun versionForViewer(uid: String, appId: String, versionId: String): AppVersion {
        val ref = versionDocument(appId, versionId)
        return readProject(uid, appId) { tx, _ ->
            tx.get(ref).get().toObject(AppVersion::class.java) ?: throw BuildNotFound()
        }
    }

    suspend fun getVersion(appId: String, versionId: String): AppVersion? {
        val snapshot = versionDocument(appId, versionId).get().await()
        return if (snapshot.exists()) snapshot.toObject(AppVersion::class.java) else null
    }

    /** Updates only the free-text note on a version. Callers check existence/ownership first. */
    suspend fun updateVersionNote(version: AppVersion) {
        versionDocument(version.appId, version.id)
            .update("note", version.note)
            .await()
    }

    /**
     * Deletes a single version exactly once. The Firestore version delete, storage counter
     * decrement, and parent aggregate recompute happen in one transaction. The parent app is
     * kept even when its last version is removed; use [deleteApp] to remove the app itself.
     * Backblaze B2 object cleanup runs afterwards and remains best-effort.
     */
    suspend fun deleteVersion(
        appId: String,
        versionId: String,
        requesterUid: String
    ): DeleteVersionResult {
        val appRef = appDocument(appId)
        val versionRef = versionDocument(appId, versionId)
        val result = firestore.runTransaction { txn ->
            val version = txn.get(versionRef).get().toObject(AppVersion::class.java)
                ?: return@runTransaction DeleteVersionResult.NotFound
            if (version.ownerUserId != requesterUid) return@runTransaction DeleteVersionResult.Forbidden

            val app = txn.get(appRef).get().toObject(App::class.java)
            val versions = txn.get(versionsCollection(appId))
                .get()
                .documents
                .mapNotNull { it.toObject(AppVersion::class.java) }
            val remaining = versions.filterNot { it.id == version.id }

            releaseStorageInTransaction(
                txn,
                userDocument(version.ownerUserId),
                version.totalBytes
            )
            txn.delete(versionRef)
            if (app != null) {
                txn.set(appRef, app.withRecomputedVersionAggregate(remaining))
            }
            DeleteVersionResult.Deleted(version)
        }.await()

        if (result is DeleteVersionResult.Deleted) {
            result.version.files.forEach { deleteBlob(it.storagePath) }
        }
        return result
    }

    /**
     * Deletes up to one API batch of versions in a single Firestore transaction. Storage usage and
     * the parent aggregate are updated once, then B2 objects are cleaned up sequentially so a large
     * selection cannot fan out dozens of concurrent storage requests.
     */
    suspend fun deleteVersions(
        appId: String,
        versionIds: Set<String>,
        requesterUid: String,
    ): DeleteVersionsResult {
        val appRef = appDocument(appId)
        val result = firestore.runTransaction { txn ->
            val app = txn.get(appRef).get().toObject(App::class.java)
                ?: return@runTransaction DeleteVersionsResult.NotFound
            if (app.ownerUserId != requesterUid) {
                return@runTransaction DeleteVersionsResult.Forbidden
            }

            val versions = txn.get(versionsCollection(appId))
                .get()
                .documents
                .mapNotNull { it.toObject(AppVersion::class.java) }
            val plan = batchVersionDeletionPlan(versions, versionIds)
            if (plan.deletedVersions.any { it.ownerUserId != requesterUid }) {
                return@runTransaction DeleteVersionsResult.Forbidden
            }

            if (plan.deletedVersions.isNotEmpty()) {
                releaseStorageInTransaction(
                    txn = txn,
                    ref = userDocument(app.ownerUserId),
                    bytes = plan.releasedStorageBytes,
                )
                plan.deletedVersions.forEach { version ->
                    txn.delete(versionDocument(appId, version.id))
                }
                txn.set(appRef, app.withRecomputedVersionAggregate(plan.remainingVersions))
            }
            DeleteVersionsResult.Deleted(
                versions = plan.deletedVersions,
                missingVersionIds = plan.missingVersionIds,
            )
        }.await()

        if (result is DeleteVersionsResult.Deleted) {
            result.versions.forEach { version -> version.files.forEach { deleteBlob(it.storagePath) } }
        }
        return result
    }

    internal fun AppVersion.versionCursor(): Pair<Long, String> = createdAt to id

    /** File membership, release metadata and quota move together; B2 work is outside the retry. */
    internal suspend fun publishVersion(
        upload: AppVersion,
        label: String?,
        launcherIcon: ProjectIcon?,
        policy: UploadPolicy,
        requireExisting: Boolean,
    ): Publication {
        val appRef = appDocument(upload.appId)
        val userRef = userDocument(upload.ownerUserId)
        return firestore.runTransaction { txn ->
            val existing = txn.get(appRef).get().toObject(App::class.java)
            if (requireExisting && existing == null) throw ProjectNotFound()
            val user = txn.get(userRef).get().toObject(User::class.java) ?: throw ProjectForbidden()
            fun target(id: String): List<AppVersion> {
                val doc = txn.get(versionDocument(upload.appId, id)).get()
                val release = doc.toObject(AppVersion::class.java) ?: throw BuildNotFound()
                check(release.id == id)
                return listOf(release)
            }
            val history = when (policy) {
                UploadPolicy.Append -> emptyList()
                is UploadPolicy.Edit -> target(policy.releaseId)
                is UploadPolicy.Replace -> target(policy.releaseId)
                UploadPolicy.KeepLatest -> txn.get(versionsCollection(upload.appId)).get().documents.map { doc ->
                    doc.toObject(AppVersion::class.java).also { check(it.id == doc.id) }
                }
            }
            val result = planPublication(user, existing, history, upload, label, launcherIcon, policy, ::newShareId)
            txn.update(userRef, "releaseStorageBytes", result.usedBytes)
            result.retiredReleases.forEach { txn.delete(versionDocument(upload.appId, it.id)) }
            val ref = versionDocument(upload.appId, result.version.id)
            if (policy is UploadPolicy.Edit) txn.set(ref, result.version) else txn.create(ref, result.version)
            txn.set(appRef, result.app)
            result
        }.await()
    }

    /** Require the explicit release-delete operation for the last remaining file. */
    internal suspend fun deleteFile(appId: String, releaseId: String, fileId: String, uid: String): AppVersion {
        val appRef = appDocument(appId)
        val ref = versionDocument(appId, releaseId)
        val (updated, removed) = firestore.runTransaction { txn ->
            val app = txn.get(appRef).get().toObject(App::class.java) ?: throw ProjectNotFound()
            if (app.ownerUserId != uid) throw ProjectForbidden()
            val release = txn.get(ref).get().toObject(AppVersion::class.java) ?: throw BuildNotFound()
            if (release.ownerUserId != uid || release.appId != appId) throw ProjectForbidden()
            val file = release.files.singleOrNull { it.id == fileId } ?: throw BuildNotFound()
            if (release.files.size == 1) throw InvalidRelease("Delete the release to remove its last file.")
            val now = maxOf(System.currentTimeMillis(), app.updatedAt + 1)
            val next = release.copy(files = release.files - file, updatedAt = now)
            releaseStorageInTransaction(txn, userDocument(uid), file.fileSizeBytes)
            txn.set(ref, next)
            txn.update(appRef, "updatedAt", now)
            next to file
        }.await()
        deleteBlob(removed.storagePath)
        return updated
    }

    private fun newShareId(): String {
        val bytes = ByteArray(18)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private data class PageCursor(val updatedAt: Long, val id: String)

    private fun sanitizePageSize(pageSize: Int?): Int =
        pageSize?.coerceIn(1, MaxPageSize) ?: DefaultPageSize

    private fun Query.withCursor(cursor: PageCursor?): Query =
        if (cursor == null) this else startAfter(cursor.updatedAt, cursor.id)

    private fun List<App>.afterCursor(cursor: PageCursor?): List<App> {
        if (cursor == null) return this
        return dropWhile { app ->
            app.updatedAt > cursor.updatedAt || (app.updatedAt == cursor.updatedAt && app.id <= cursor.id)
        }
    }

    private fun <T> paginated(
        rows: List<T>,
        pageSize: Int,
        cursorValue: (T) -> Pair<Long, String>,
    ): PaginatedResponse<T> {
        val items = rows.take(pageSize)
        val nextPageToken = if (rows.size > pageSize) {
            items.lastOrNull()?.let { item ->
                val (updatedAt, id) = cursorValue(item)
                encodePageToken(updatedAt, id)
            }
        } else {
            null
        }
        return PaginatedResponse(items = items, nextPageToken = nextPageToken)
    }

    private fun encodePageToken(updatedAt: Long, id: String): String {
        val raw = "$updatedAt\n$id"
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(raw.toByteArray(Charsets.UTF_8))
    }

    private fun decodePageToken(token: String): PageCursor {
        val raw = try {
            String(Base64.getUrlDecoder().decode(token), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid pageToken")
        }
        val separator = raw.indexOf('\n')
        if (separator <= 0 || separator == raw.lastIndex) throw IllegalArgumentException("Invalid pageToken")
        val updatedAt = raw.substring(0, separator).toLongOrNull()
            ?: throw IllegalArgumentException("Invalid pageToken")
        val id = raw.substring(separator + 1)
        return PageCursor(updatedAt = updatedAt, id = id)
    }

    // --- Storage ---

    suspend fun reconcileObjectStorage(
        deleteOrphans: Boolean,
        sampleLimit: Int = 100
    ): StorageReconciliationReport {
        val boundedSampleLimit = sampleLimit.coerceIn(0, 500)
        // A staged build/icon is deliberately unreferenced until its publication commits.
        val deleteBefore = System.currentTimeMillis() / 1000 - 3_600
        val expectedPaths = expectedManagedStoragePaths()
        val objects = listManagedStorageObjects()
        val objectPaths = objects.map { it.path }.toSet()
        val orphanObjects = objects.filter { it.path !in expectedPaths }
        val missingPaths = (expectedPaths - objectPaths).sorted()

        val deletedPaths = mutableListOf<String>()
        val failedDeletePaths = mutableListOf<String>()
        if (deleteOrphans) {
            for (orphan in orphanObjects) {
                if (orphan.modifiedSeconds == null || orphan.modifiedSeconds >= deleteBefore) continue
                if (deleteBlob(orphan.path)) {
                    deletedPaths += orphan.path
                } else {
                    failedDeletePaths += orphan.path
                }
            }
        }

        val orphanSummaries = orphanObjects
            .sortedBy { it.path }
            .take(boundedSampleLimit)
            .map { it.toStorageObjectSummary() }
        val missingSample = missingPaths.take(boundedSampleLimit)
        return StorageReconciliationReport(
            dryRun = !deleteOrphans,
            scannedObjectCount = objects.size,
            scannedBytes = objects.sumOf { it.sizeBytes },
            expectedObjectCount = expectedPaths.size,
            orphanCount = orphanObjects.size,
            orphanBytes = orphanObjects.sumOf { it.sizeBytes },
            missingCount = missingPaths.size,
            deletedOrphanCount = deletedPaths.size,
            failedDeleteCount = failedDeletePaths.size,
            orphans = orphanSummaries,
            missing = missingSample,
            truncated = orphanObjects.size > boundedSampleLimit || missingPaths.size > boundedSampleLimit,
        )
    }

    private suspend fun expectedManagedStoragePaths(): Set<String> {
        val paths = mutableSetOf<String>()
        firestore.collection(CollectionApps)
            .get()
            .await()
            .documents
            .mapNotNull { it.toObject(App::class.java) }
            .filter { it.imageUrl.isNotBlank() }
            .forEach { app -> paths += app.iconStoragePath }

        firestore.collectionGroup(CollectionVersions)
            .get()
            .await()
            .documents
            .mapNotNull { it.toObject(AppVersion::class.java) }
            .forEach { release -> release.files.forEach { paths += it.storagePath } }
        return paths
    }

    private suspend fun listManagedStorageObjects(): List<StoredObjectInfo> =
        objectStorage.list(FilePrefix) + objectStorage.list(IconPrefix)

    private fun StoredObjectInfo.toStorageObjectSummary(): StorageObjectSummary =
        StorageObjectSummary(path = path, sizeBytes = sizeBytes, kind = managedStorageKind(path))

    suspend fun uploadBytes(path: String, bytes: ByteArray, contentType: String) {
        objectStorage.put(path, bytes, contentType)
    }

    suspend fun uploadFile(path: String, file: File, contentType: String) {
        objectStorage.put(path, file, contentType)
    }

    suspend fun blobSize(path: String): Long? = objectStorage.size(path)

    suspend fun streamBlob(path: String, write: suspend (ByteArray) -> Unit) =
        objectStorage.stream(path, write)

    suspend fun getBlob(path: String): StoredObject? =
        objectStorage.get(path)

    suspend fun deleteBlob(path: String): Boolean =
        objectStorage.delete(path)
}
