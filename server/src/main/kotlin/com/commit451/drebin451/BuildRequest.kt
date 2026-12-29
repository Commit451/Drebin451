package com.commit451.drebin451

import com.commit451.drebin451.apk.ApkIcon
import com.commit451.drebin451.apk.parseApk
import com.commit451.drebin451.firebase.Firebasis
import com.commit451.drebin451.firebase.UploadPolicy
import com.commit451.drebin451.firebase.buildStoragePath
import com.commit451.drebin451.firebase.storageUsedBytesAfterReserve
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.User
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveMultipart
import io.ktor.utils.io.discard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder
import java.util.Base64
import java.util.UUID

private const val FILE_NAME = "X-File-Name-Base64"
private const val APK_FILE_NAME = "X-Apk-File-Name-Base64"
private const val UPLOAD_NOTE = "X-Upload-Note-Base64"
private const val PROJECT_ID = "X-Project-Id"
private const val PROJECT_NAME = "X-Project-Name-Base64"
private const val VERSION_NAME = "X-Version-Name-Base64"
private const val EXPECTED_APP_ID = "X-Expected-App-Id"
internal const val UPLOAD_POLICY = "X-Upload-Policy"
internal val buildHeaders = listOf(
    FILE_NAME, APK_FILE_NAME, UPLOAD_NOTE, PROJECT_ID, PROJECT_NAME, VERSION_NAME, EXPECTED_APP_ID,
)

internal data class BuildRequest(
    val version: AppVersion,
    val label: String?,
    val launcherIcon: ApkIcon?,
    val policy: UploadPolicy,
    val requireExisting: Boolean,
)

internal fun uploadPolicy(query: Parameters): UploadPolicy {
    fun param(key: String) = query.getAll(key)?.let {
        require(it.size == 1) { "Provide $key only once." }
        it.single()
    }
    val keepLatest = when (param("keepLatest")) {
        "true" -> true
        "false", null -> false
        else -> throw IllegalArgumentException("keepLatest must be true or false.")
    }
    val replace = param("replaceVersionId")
    if (replace != null) {
        require(!keepLatest) { "Choose either keepLatest or replaceVersionId." }
        require(Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}").matches(replace)) {
            "replaceVersionId must be a version UUID."
        }
        return UploadPolicy.Replace(replace)
    }
    return if (keepLatest) UploadPolicy.KeepLatest else UploadPolicy.Append
}

internal fun decodeUploadHeader(value: String?, maxBytes: Int): String {
    if (value.isNullOrBlank()) return ""
    val bytes = try {
        Base64.getDecoder().decode(value)
    } catch (t: IllegalArgumentException) {
        throw IllegalArgumentException("Invalid base64 upload header", t)
    }
    require(bytes.size <= maxBytes) { "Upload header is too large" }
    return try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (t: CharacterCodingException) {
        throw IllegalArgumentException("Invalid UTF-8 upload header", t)
    }
}

internal fun safeUploadFileName(value: String): String {
    val name = value.substringAfterLast('/').substringAfterLast('\\')
        .map { if (it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069') '_' else it }
        .joinToString("").trim()
    require(name.isNotBlank() && name != "." && name != "..") { "Supply a file name." }
    require(name.encodeToByteArray().size <= 255) { "File name exceeds 255 UTF-8 bytes." }
    return name
}

/** Always serve an attachment, including active content. Keep Unicode out of the raw header. */
internal fun downloadDisposition(fileName: String): String {
    val fallback = fileName.replace(Regex("[^A-Za-z0-9._ -]"), "_")
    val encoded = URLEncoder.encode(fileName, Charsets.UTF_8).replace("+", "%20").replace("*", "%2A")
    return "attachment; filename=\"$fallback\"; filename*=UTF-8''$encoded"
}

private fun Headers.label(header: String): String? {
    val value = decodeUploadHeader(this[header], 512)
    require(value.codePointCount(0, value.length) <= BuildFiles.MAX_LABEL_LENGTH && value.none { it.isISOControl() }) {
        "Use up to ${BuildFiles.MAX_LABEL_LENGTH} characters on one line."
    }
    return value.trim().ifBlank { null }
}

private data class ReceivedFile(val name: String, val size: Long, val note: String, val apk: Boolean)

internal suspend fun ApplicationCall.receiveBuild(file: File, user: User): BuildRequest {
    val policy = uploadPolicy(request.queryParameters)
    val headers = request.headers
    buildHeaders.forEach { require((headers.getAll(it)?.size ?: 0) <= 1) { "Duplicate $it header." } }
    val type = request.contentType()
    val declared = headers[HttpHeaders.ContentLength]?.toLongOrNull()
    val received = if (type.match(ContentType.MultiPart.FormData)) {
        require(declared != null && declared in 1..LEGACY_MULTIPART_MAX_REQUEST_BYTES) {
            "Multipart uploads require Content-Length and may not exceed 40 MiB; use the raw upload protocol."
        }
        require(headers[FILE_NAME] == null && headers[APK_FILE_NAME] == null && headers[UPLOAD_NOTE] == null) {
            "Supply the filename and note in the multipart body only."
        }
        receiveMultipartFile(file)
    } else {
        val apkType = type.match(ContentType.parse(AppVersion.CONTENT_TYPE_APK))
        require(apkType || type.match(ContentType.Application.OctetStream)) {
            "Send one file as application/octet-stream or ${AppVersion.CONTENT_TYPE_APK}."
        }
        declared?.let {
            requireUploadSize(it)
            if (policy == UploadPolicy.Append) storageUsedBytesAfterReserve(user.plan, user.storageUsedBytes, it)
        }
        val genericHeader = headers[FILE_NAME]
        val apkHeader = headers[APK_FILE_NAME]
        require(genericHeader == null || apkHeader == null) { "Provide only one filename header." }
        // Old clients sent an APK with no filename or with an octet-stream type. Preserve parsing.
        val decoded = decodeUploadHeader(genericHeader ?: apkHeader, 1024)
        val name = safeUploadFileName(if (genericHeader == null) decoded.ifBlank { "app.apk" } else decoded)
        val note = normalizeVersionNote(decodeUploadHeader(headers[UPLOAD_NOTE], 8192))
        val size = copyUploadToFile(receiveChannel(), file)
        require(declared == null || declared == size) { "Incomplete file upload." }
        ReceivedFile(name, size, note, apkType || genericHeader == null || BuildFiles.isApk(name))
    }
    if (policy == UploadPolicy.Append) storageUsedBytesAfterReserve(user.plan, user.storageUsedBytes, received.size)

    val project = headers[PROJECT_ID]
    val label = headers.label(PROJECT_NAME)
    val versionName = headers.label(VERSION_NAME)
    val apk = if (received.apk) {
        require(project == null && label == null && versionName == null) { "APKs use manifest metadata." }
        withContext(Dispatchers.IO) { parseApk(file) }.also {
            require(Regex("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*").matches(it.applicationId) &&
                it.applicationId.length <= 255) { "Invalid Android package name." }
        }
    } else null
    val applicationId = apk?.applicationId ?: run {
        require(project != null || policy == UploadPolicy.Append) {
            "Provide X-Project-Id when replacing or keeping only the latest build."
        }
        val key = project ?: BuildFiles.suggestedProjectId(received.name)
        require(BuildFiles.isValidProjectId(key)) { "Provide a valid X-Project-Id (1–100 letters, digits, . _ -; start with a letter or digit)." }
        BuildFiles.PROJECT_PREFIX + key
    }
    val appId = Firebasis.appDocId(user.uid, applicationId)
    val target = headers[EXPECTED_APP_ID]
    require(target == null || target == appId) { "This file belongs to a different project." }
    val id = UUID.randomUUID().toString()
    val now = System.currentTimeMillis()
    return BuildRequest(
        version = AppVersion(
            id = id,
            appId = appId,
            applicationId = applicationId,
            ownerUserId = user.uid,
            versionName = apk?.versionName ?: versionName ?: received.name,
            versionCode = apk?.versionCode ?: 0,
            fileName = received.name,
            fileSizeBytes = received.size,
            contentType = if (apk != null) AppVersion.CONTENT_TYPE_APK else AppVersion.CONTENT_TYPE_BINARY,
            createdAt = now,
            updatedAt = now,
            note = received.note,
            storagePath = buildStoragePath(user.uid, id),
        ),
        label = apk?.label ?: label,
        launcherIcon = apk?.icon,
        policy = policy,
        requireExisting = target != null,
    )
}

private suspend fun ApplicationCall.receiveMultipartFile(file: File): ReceivedFile {
    var received: ReceivedFile? = null
    var note: String? = null
    var count = 0
    var invalid: IllegalArgumentException? = null
    // Drain the bounded request even on a rejected part so the Ktor multipart producer can exit.
    receiveMultipart().forEachPart { part ->
        val source = (part as? PartData.FileItem)?.provider()
        try {
            if (invalid != null) return@forEachPart
            require(++count <= MAX_MULTIPART_PARTS) { "Too many multipart parts." }
            when (part) {
                is PartData.FileItem -> {
                    require(received == null && part.name in setOf("apk", "file")) { "Supply exactly one file." }
                    val legacy = part.name == "apk"
                    val name = safeUploadFileName(part.originalFileName.orEmpty().ifBlank { if (legacy) "app.apk" else "" })
                    val size = copyUploadToFile(checkNotNull(source), file, LEGACY_MULTIPART_MAX_REQUEST_BYTES)
                    received = ReceivedFile(name, size, "", legacy || BuildFiles.isApk(name))
                }
                is PartData.FormItem -> {
                    require(part.name == "note" && note == null) { "Only a single note is supported." }
                    require(part.value.length <= MAX_NOTE_LENGTH) { "Upload note is too long." }
                    note = normalizeVersionNote(part.value)
                }
                else -> throw IllegalArgumentException("Unsupported multipart part.")
            }
        } catch (e: IllegalArgumentException) {
            invalid = e
        } finally {
            if (invalid != null) source?.discard()
            if (part is PartData.FileItem || part is PartData.FormItem) part.release()
        }
    }
    invalid?.let { throw it }
    return requireNotNull(received) { "Missing file part." }.copy(note = note.orEmpty())
}
