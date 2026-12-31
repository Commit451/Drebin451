package com.commit451.drebin451.api

import com.commit451.drebin451.auth.firebaseIdToken
import com.commit451.drebin451.file.PickedFile
import com.commit451.drebin451.file.PlatformUploadResponse
import com.commit451.drebin451.file.ReleaseDownload
import com.commit451.drebin451.file.ReleaseUpload
import com.commit451.drebin451.file.UploadBody
import com.commit451.drebin451.file.uploadFiles
import com.commit451.drebin451.model.AddOrganizationMemberRequest
import com.commit451.drebin451.model.ApiKey
import com.commit451.drebin451.model.ApiKeyCreated
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppSharePreview
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BatchDeleteVersionsRequest
import com.commit451.drebin451.model.BatchDeleteVersionsResponse
import com.commit451.drebin451.model.BillingPrice
import com.commit451.drebin451.model.BillingSession
import com.commit451.drebin451.model.ChangeOrganizationRoleRequest
import com.commit451.drebin451.model.Config
import com.commit451.drebin451.model.CreateApiKeyRequest
import com.commit451.drebin451.model.CreateOrganizationRequest
import com.commit451.drebin451.model.Organization
import com.commit451.drebin451.model.OrganizationRole
import com.commit451.drebin451.model.PaginatedResponse
import com.commit451.drebin451.model.PasswordResetRequest
import com.commit451.drebin451.model.ReleaseFile
import com.commit451.drebin451.model.RenameProjectRequest
import com.commit451.drebin451.model.StorageBreakdown
import com.commit451.drebin451.model.StorageStatus
import com.commit451.drebin451.model.User
import com.commit451.drebin451.model.VersionNote
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json

private val errorJson = Json { ignoreUnknownKeys = true }

internal fun httpErrorMessage(status: HttpStatusCode, body: String): String {
    val fallback = body.trim().ifBlank { "HTTP error ${status.value}" }
    return runCatching { errorJson.decodeFromString<ApiErrorResponse>(body).errorMessage.trim() }
        .getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?: fallback
}

internal fun appVersionFromUploadResponse(response: PlatformUploadResponse): AppVersion =
    response.decodeUploadBody()

private inline fun <reified T> PlatformUploadResponse.decodeUploadBody(): T {
    val status = HttpStatusCode.fromValue(statusCode)
    if (!status.isSuccess()) throw HttpException(status, httpErrorMessage(status, body))
    return errorJson.decodeFromString<T>(body)
}

/** Platform transfers bypass Ktor's auth plugin. Refresh once, and only on a 401. */
internal suspend fun <T> withTransferAuth(
    status: (T) -> Int,
    tokenProvider: suspend (Boolean) -> String? = ::firebaseIdToken,
    send: suspend (String) -> T,
): T {
    suspend fun attempt(forceRefresh: Boolean): T {
        currentCoroutineContext().ensureActive()
        val token = tokenProvider(forceRefresh)?.takeIf { it.isNotBlank() }
            ?: throw HttpException(HttpStatusCode.Unauthorized, "Sign in to transfer files.")
        currentCoroutineContext().ensureActive()
        return send(token)
    }
    val first = attempt(false)
    return if (status(first) == HttpStatusCode.Unauthorized.value) attempt(true) else first
}

/**
 * The single client entry point to the Ktor backend. The Firebase bearer token is
 * attached automatically by the configured [HttpClient] (see createHttpClient()).
 */
object Api {
    const val PAGE_SIZE = 10

    /**
     * File downloads can legitimately run for far longer than API calls on slow links, so they fail
     * only after this much connection silence instead of the global request deadline.
     */
    private const val DOWNLOAD_SOCKET_TIMEOUT_MILLIS = 5L * 60L * 1000L

    var baseUrl: String = "https://api.drebin451.com/v1"

    // Lazy so the configured client is only built on first use.
    private val client by lazy { createHttpClient() }

    suspend fun user(): User =
        client.get("$baseUrl/user").bodyOrThrow()

    suspend fun storageStatus(): StorageStatus =
        client.get("$baseUrl/user/storage").bodyOrThrow()

    /** Per-app breakdown of the signed-in user's upload storage, largest apps first. */
    suspend fun storageBreakdown(): StorageBreakdown =
        client.get("$baseUrl/user/storage/breakdown").bodyOrThrow()

    /** Permanently deletes the signed-in account and all owned server-side data. */
    suspend fun deleteAccount() {
        client.delete("$baseUrl/user").throwIfError()
    }

    suspend fun refreshSubscription(): User =
        client.post("$baseUrl/billing/refresh").bodyOrThrow()

    suspend fun createBillingCheckoutSession(): BillingSession =
        client.post("$baseUrl/billing/checkout").bodyOrThrow()

    suspend fun createBillingPortalSession(): BillingSession =
        client.post("$baseUrl/billing/portal").bodyOrThrow()

    /** Public recurring price configured for the Pro plan. */
    suspend fun proPlanPrice(): BillingPrice =
        client.get("$baseUrl/billing/price").bodyOrThrow()

    /** App-wide config (kill-switch + maintenance message), read on splash. Unauthenticated. */
    suspend fun config(): Config =
        client.get("$baseUrl/config").bodyOrThrow()

    /** Requests a Firebase password-reset email through the unauthenticated backend endpoint. */
    suspend fun requestPasswordReset(email: String) {
        client.post("$baseUrl/auth/password-reset") {
            contentType(ContentType.Application.Json)
            setBody(PasswordResetRequest(email))
        }.throwIfError()
    }

    /** The caller's own apps — one per project ID, newest-updated first, 10 per page by default. */
    suspend fun apps(pageToken: String? = null, pageSize: Int = PAGE_SIZE): PaginatedResponse<App> =
        client.get("$baseUrl/apps") {
            parameter("pageSize", pageSize)
            pageToken?.let { parameter("pageToken", it) }
        }.bodyOrThrow()

    suspend fun organizations(): List<Organization> = client.get("$baseUrl/organizations").bodyOrThrow()

    suspend fun createOrganization(name: String): Organization =
        client.post("$baseUrl/organizations") {
            contentType(ContentType.Application.Json)
            setBody(CreateOrganizationRequest(name))
        }.bodyOrThrow()

    suspend fun deleteOrganization(id: String) {
        client.delete("$baseUrl/organizations/$id").throwIfError()
    }

    suspend fun addOrganizationMember(id: String, emailOrId: String, role: OrganizationRole) {
        client.post("$baseUrl/organizations/$id/members") {
            contentType(ContentType.Application.Json)
            setBody(AddOrganizationMemberRequest(emailOrId, role))
        }.throwIfError()
    }

    suspend fun changeOrganizationRole(id: String, uid: String, role: OrganizationRole) {
        client.patch("$baseUrl/organizations/$id/members/$uid") {
            contentType(ContentType.Application.Json)
            setBody(ChangeOrganizationRoleRequest(role))
        }.throwIfError()
    }

    suspend fun removeOrganizationMember(id: String, uid: String) {
        client.delete("$baseUrl/organizations/$id/members/$uid").throwIfError()
    }

    suspend fun assignOrganizationProject(id: String, projectId: String, assigned: Boolean) {
        val url = "$baseUrl/organizations/$id/projects/$projectId"
        (if (assigned) client.post(url) else client.delete(url)).throwIfError()
    }

    /** Direct shares and projects inherited through organization membership. */
    suspend fun sharedApps(
        pageToken: String? = null,
        pageSize: Int = PAGE_SIZE
    ): PaginatedResponse<App> =
        client.get("$baseUrl/shared-apps") {
            parameter("pageSize", pageSize)
            pageToken?.let { parameter("pageToken", it) }
        }.bodyOrThrow()

    suspend fun app(id: String): App =
        client.get("$baseUrl/apps/$id").bodyOrThrow()

    /** Replaces an owned app's public share id and returns the updated app. */
    suspend fun refreshAppShareId(appId: String): App =
        client.post("$baseUrl/apps/$appId/share-id/refresh").bodyOrThrow()

    /** All releases of a project, newest first, 10 per page by default. */
    suspend fun appVersions(
        appId: String,
        pageToken: String? = null,
        pageSize: Int = PAGE_SIZE,
    ): PaginatedResponse<AppVersion> =
        client.get("$baseUrl/apps/$appId/releases") {
            parameter("pageSize", pageSize)
            pageToken?.let { parameter("pageToken", it) }
        }.bodyOrThrow()

    /** One release, including all its files. */
    suspend fun appVersion(appId: String, versionId: String): AppVersion =
        client.get("$baseUrl/apps/$appId/releases/$versionId").bodyOrThrow()

    internal fun releaseUploadUrl(addTo: AppVersion?): String = if (addTo == null) {
        "$baseUrl/releases"
    } else {
        "$baseUrl/releases?addToReleaseId=${addTo.id.encodeURLParameter()}"
    }

    /** Keep every handle live until validation, upload and any one-time 401 retry have finished. */
    internal suspend fun uploadRelease(
        upload: ReleaseUpload,
        target: App? = null,
        addTo: AppVersion? = null,
        tokenProvider: suspend (Boolean) -> String? = ::firebaseIdToken,
        send: suspend (UploadBody, String, String) -> PlatformUploadResponse = ::uploadFiles,
    ): AppVersion = upload.use {
        val body = UploadBody.Release(upload.fields(target, addTo), upload.files)
        val url = releaseUploadUrl(addTo)
        val response = withTransferAuth(status = { it.statusCode }, tokenProvider = tokenProvider) { token ->
            send(body, url, token)
        }
        val release = appVersionFromUploadResponse(response)
        check(release.projectId == body.fields["projectId"] && (target == null || release.appId == target.id)) {
            "The release belongs to a different project."
        }
        check(release.appId.isNotBlank() && release.id.isNotBlank() && release.files.isNotEmpty()) {
            "Incomplete release returned. Refresh the project before uploading again."
        }
        check(addTo == null || release.id == addTo.id) { "A different release was returned." }
        release
    }

    internal suspend fun renameProject(appId: String, name: String): App =
        client.patch("$baseUrl/apps/$appId") {
            contentType(ContentType.Application.Json)
            setBody(RenameProjectRequest(name))
        }.bodyOrThrow()

    internal suspend fun updateIcon(appId: String, file: PickedFile): App = file.use {
        val body = UploadBody.Icon(file)
        val response = withTransferAuth(status = { it.statusCode }) { token ->
            uploadFiles(body, "$baseUrl/apps/$appId/icon", token)
        }
        response.decodeUploadBody()
    }

    internal suspend fun deleteIcon(appId: String): App =
        client.delete("$baseUrl/apps/$appId/icon").bodyOrThrow()

    /** Deletes an app and every version under it. */
    suspend fun deleteApp(id: String) {
        client.delete("$baseUrl/apps/$id").throwIfError()
    }

    /** Deletes a single uploaded version. */
    suspend fun deleteVersion(appId: String, versionId: String) {
        client.delete("$baseUrl/apps/$appId/releases/$versionId").throwIfError()
    }

    /** Deletes one bounded batch of uploaded versions in a single backend request. */
    suspend fun deleteVersions(
        appId: String,
        versionIds: Collection<String>,
    ): BatchDeleteVersionsResponse {
        val ids = versionIds.distinct()
        require(ids.isNotEmpty()) { "Select at least one release to delete." }
        require(ids.size <= BatchDeleteVersionsRequest.MAX_VERSION_IDS) {
            "A batch may delete at most ${BatchDeleteVersionsRequest.MAX_VERSION_IDS} releases."
        }
        return client.post("$baseUrl/apps/$appId/releases/batch-delete") {
            contentType(ContentType.Application.Json)
            setBody(BatchDeleteVersionsRequest(ids))
        }.bodyOrThrow()
    }

    /** Edits the note attached to a single uploaded version, returning the updated version. */
    suspend fun updateVersionNote(appId: String, versionId: String, note: String): AppVersion =
        client.patch("$baseUrl/apps/$appId/releases/$versionId/note") {
            contentType(ContentType.Application.Json)
            setBody(VersionNote(note))
        }.bodyOrThrow()

    /** Clears the note attached to a single uploaded version without deleting the file. */
    suspend fun deleteVersionNote(appId: String, versionId: String) {
        client.delete("$baseUrl/apps/$appId/releases/$versionId/note").throwIfError()
    }

    internal suspend fun deleteReleaseFile(release: AppVersion, file: ReleaseFile): AppVersion {
        require(release.files.size > 1 && file in release.files) { "A release must keep at least one file." }
        val updated: AppVersion = client.delete(
            "$baseUrl/apps/${release.appId}/releases/${release.id}/files/${file.id}",
        ).bodyOrThrow()
        check(updated.appId == release.appId && updated.id == release.id) { "A different release was returned." }
        return updated
    }

    internal fun downloadUrl(download: ReleaseDownload): String {
        val path = "$baseUrl/apps/${download.appId}/releases/${download.releaseId}"
        return if (download.fileId == null) "$path/download" else "$path/files/${download.fileId}/download"
    }

    /** Keep the response streaming for the whole copy. A regular get() buffers the entire file. */
    internal suspend fun <T> download(
        download: ReleaseDownload,
        consume: suspend (ByteReadChannel) -> T,
    ): T = client.prepareGet(downloadUrl(download)) {
        timeout {
            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            socketTimeoutMillis = DOWNLOAD_SOCKET_TIMEOUT_MILLIS
        }
    }.execute { response ->
        response.throwIfError()
        consume(response.bodyAsChannel())
    }

    /** Safe before sign-in; never creates a Shared row. */
    suspend fun sharePreview(shareId: String): AppSharePreview =
        client.get("$baseUrl/app-shares/$shareId").bodyOrThrow()

    fun shareIconUrl(shareId: String): String = "$baseUrl/app-shares/$shareId/icon"

    /**
     * Opens a public app share URL: adds the app to the caller's Shared collection (unless the
     * caller owns it already) and returns the app to display.
     */
    suspend fun addSharedApp(shareId: String): App =
        client.post("$baseUrl/app-shares/$shareId").bodyOrThrow()

    /** Removes an app from the caller's Shared collection without affecting the owner's app. */
    suspend fun deleteSharedApp(appId: String) {
        client.delete("$baseUrl/shared-apps/$appId").throwIfError()
    }

    /** The caller's API keys (metadata only — tokens are never returned by this call). */
    suspend fun apiKeys(): List<ApiKey> =
        client.get("$baseUrl/api-keys").bodyOrThrow()

    /**
     * Mints an API key. [ApiKeyCreated.token] is the plaintext token — shown to the user once and
     * unrecoverable afterwards; only its masked hint is available later.
     */
    suspend fun createApiKey(label: String): ApiKeyCreated =
        client.post("$baseUrl/api-keys") {
            contentType(ContentType.Application.Json)
            setBody(CreateApiKeyRequest(label))
        }.bodyOrThrow()

    /** Revokes an API key. */
    suspend fun deleteApiKey(id: String) {
        client.delete("$baseUrl/api-keys/$id").throwIfError()
    }

    private suspend inline fun <reified T> HttpResponse.bodyOrThrow(): T =
        if (status.isSuccess()) body() else throw HttpException(
            statusCode = status,
            message = httpErrorMessage(status, bodyAsText()),
        )

    /** For requests with no response body to decode — throws [HttpException] on a non-2xx status. */
    private suspend fun HttpResponse.throwIfError() {
        if (!status.isSuccess()) {
            throw HttpException(
                statusCode = status,
                message = httpErrorMessage(status, bodyAsText()),
            )
        }
    }
}
