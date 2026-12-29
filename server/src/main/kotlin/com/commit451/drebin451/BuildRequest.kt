package com.commit451.drebin451

import com.commit451.drebin451.apk.ApkIcon
import com.commit451.drebin451.apk.extractApkIcon
import com.commit451.drebin451.firebase.Firebasis
import com.commit451.drebin451.firebase.UploadPolicy
import com.commit451.drebin451.firebase.releaseStoragePath
import com.commit451.drebin451.firebase.storageUsedBytesAfterReserve
import com.commit451.drebin451.firebase.validateFiles
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.ReleaseFile
import com.commit451.drebin451.model.User
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.receiveChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.ClosedByteChannelException
import io.ktor.utils.io.readBuffer
import io.ktor.utils.io.readLineStrict
import io.ktor.utils.io.readUntil
import io.ktor.utils.io.skipIfFound
import io.ktor.utils.io.writer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.io.bytestring.ByteString
import kotlinx.io.readByteArray
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

internal const val UPLOAD_POLICY = "X-Upload-Policy"
private val uuid = Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")
private val policyKeys = setOf("keepLatest", "replaceReleaseId", "addToReleaseId", "replaceFileId")
private val fieldNames = setOf("projectId", "expectedAppId", "projectName", "versionName", "note")

internal data class BuildRequest(
    val version: AppVersion,
    val label: String?,
    val launcherIcon: ApkIcon?,
    val policy: UploadPolicy,
    val requireExisting: Boolean,
)

internal fun uploadPolicy(query: Parameters): UploadPolicy {
    require(query.names().all { it in policyKeys }) { "Unknown release option." }
    fun param(key: String) = query.getAll(key)?.let {
        require(it.size == 1) { "Provide $key only once." }
        it.single()
    }
    fun id(key: String) = param(key)?.let {
        require(uuid.matches(it)) { "$key must be a UUID." }
        it.lowercase()
    }
    val latest = when (param("keepLatest")) {
        "true" -> true
        "false", null -> false
        else -> throw IllegalArgumentException("keepLatest must be true or false.")
    }
    val replace = id("replaceReleaseId")
    val add = id("addToReleaseId")
    val file = id("replaceFileId")
    require(file == null || add != null) { "replaceFileId requires addToReleaseId." }
    require(listOf(latest, replace != null, add != null).count { it } <= 1) {
        "Choose one of keepLatest, replaceReleaseId or addToReleaseId."
    }
    return when {
        add != null -> UploadPolicy.Edit(add, file)
        replace != null -> UploadPolicy.Replace(replace)
        latest -> UploadPolicy.KeepLatest
        else -> UploadPolicy.Append
    }
}

private fun String.label(): String? {
    require(codePointCount(0, length) <= BuildFiles.MAX_LABEL_LENGTH && none { it.isISOControl() }) {
        "Use up to ${BuildFiles.MAX_LABEL_LENGTH} characters on one line."
    }
    return trim().ifBlank { null }
}

/**
 * Stream each file to a separate immutable object before advancing to the next one. At most one
 * temporary file exists at a time. The caller owns cleanup of staged objects on any failure.
 */
internal suspend fun ApplicationCall.receiveRelease(
    user: User,
    stage: suspend (ReleaseFile, File) -> Unit,
): BuildRequest {
    val policy = uploadPolicy(request.queryParameters)
    val type = request.contentType()
    require(type.match(ContentType.MultiPart.FormData)) { "Send multipart/form-data with one or more files." }
    val boundary = requireNotNull(type.parameter("boundary")) { "Missing multipart boundary." }
    val fields = mutableMapOf<String, String>()
    val files = mutableListOf<ReleaseFile>()
    var launcherIcon: ApkIcon? = null
    receiveChannel().releaseParts(boundary) { name, filename, body ->
        if (filename == null) {
            require(name in fieldNames && name !in fields && files.isEmpty()) {
                "Send each release field once, before the files."
            }
            val bytes = body.readBuffer(8193L).readByteArray()
            require(bytes.size <= 8192) { "Release field is too long." }
            fields[name] = try {
                bytes.decodeToString(throwOnInvalidSequence = true)
            } catch (e: CharacterCodingException) {
                throw IllegalArgumentException("Release fields must use UTF-8.", e)
            }
            return@releaseParts
        }
        require(name == "files" && BuildFiles.isValidFileName(filename)) { "Send portable basenames in files parts." }
        require(files.size < BuildFiles.MAX_FILES) { "Too many files in this release." }
        val projectId = fields["projectId"].orEmpty()
        require(BuildFiles.isValidProjectId(projectId)) { "Provide a valid projectId." }
        fields["expectedAppId"]?.let {
            require(it == Firebasis.appDocId(user.uid, projectId)) { "This release belongs to another project." }
        }
        if (policy is UploadPolicy.Edit) {
            require(fields.keys.none { it in setOf("projectName", "versionName", "note") }) {
                "Adding files cannot change project or release metadata."
            }
            require(policy.replaceFileId == null || files.isEmpty()) { "Replace a file with exactly one file." }
        }
        val temp = Files.createTempFile("drebin451-", ".upload").toFile()
        try {
            val size = copyUploadToFile(body, temp)
            val id = UUID.randomUUID().toString()
            val file = ReleaseFile(id, filename, size, releaseStoragePath(user.uid, id))
            files += file
            validateFiles(files)
            // The transaction rechecks the current quota and exact replaced bytes after staging.
            val used = if (policy == UploadPolicy.Append) user.releaseStorageBytes else 0L
            storageUsedBytesAfterReserve(user.plan, used, files.sumOf { it.fileSizeBytes })
            if (launcherIcon == null && filename.endsWith(".apk", ignoreCase = true)) {
                launcherIcon = withContext(Dispatchers.IO) { extractApkIcon(temp) }
            }
            stage(file, temp)
        } finally {
            if (!temp.delete()) temp.deleteOnExit()
        }
    }
    require(files.isNotEmpty()) { "A release must contain at least one file." }
    val projectId = fields.getValue("projectId")
    val note = fields["note"].orEmpty().trim().replace("\r\n", "\n")
    require(note.codePointCount(0, note.length) <= MAX_NOTE_LENGTH) { "Release note is too long." }
    val now = System.currentTimeMillis()
    return BuildRequest(
        version = AppVersion(
            id = UUID.randomUUID().toString(),
            appId = Firebasis.appDocId(user.uid, projectId),
            projectId = projectId,
            ownerUserId = user.uid,
            versionName = fields["versionName"]?.label() ?: files.singleOrNull()?.fileName
                ?: "Release ${LocalDate.now(ZoneOffset.UTC)}",
            files = files,
            note = note,
            createdAt = now,
            updatedAt = now,
        ),
        label = fields["projectName"]?.label(),
        launcherIcon = launcherIcon,
        policy = policy,
        requireExisting = "expectedAppId" in fields,
    )
}

private val crlf = ByteString("\r\n".encodeToByteArray())
private val endMarker = ByteString("--".encodeToByteArray())

/**
 * Ktor's general form reader shares one part limit between files and in-memory text fields and
 * accepts EOF in place of a closing boundary. Use its streaming scanner with distinct bounds and
 * require a complete final delimiter before a destructive policy can commit.
 */
private suspend fun ByteReadChannel.releaseParts(
    boundary: String,
    consume: suspend (String, String?, ByteReadChannel) -> Unit,
) {
    require(boundary.length in 1..70 && boundary.all { it in '!'..'~' }) { "Invalid multipart boundary." }
    val delimiter = ByteString("\r\n--$boundary".encodeToByteArray())
    require(partHeader(80) == "--$boundary") { "Missing initial multipart delimiter." }
    do {
        val disposition = readDisposition()
        val name = requireNotNull(disposition.parameter("name")) { "Missing part name." }
        val filename = disposition.parameter("filename")
        val limit = if (filename == null) 8192L else BuildFiles.MAX_FILE_SIZE_BYTES
        coroutineScope {
            val part = writer { this@releaseParts.readUntil(delimiter, channel, limit) }
            try {
                consume(name, filename, part.channel)
                part.channel.closedCause?.let { throw it }
            } catch (e: ClosedByteChannelException) {
                throw IllegalArgumentException("Incomplete or oversized multipart part.", e)
            }
        }
        if (skipIfFound(endMarker)) {
            skipIfFound(crlf)
            require(!awaitContent()) { "Unexpected data after the multipart request." }
            closedCause?.let { throw it }
            return
        }
        require(skipIfFound(crlf)) { "Incomplete multipart delimiter." }
    } while (true)
}

private suspend fun ByteReadChannel.partHeader(maxBytes: Long): String? = try {
    readLineStrict(maxBytes)
} catch (e: IOException) {
    throw IllegalArgumentException("Invalid or incomplete multipart header.", e)
}

private suspend fun ByteReadChannel.readDisposition(): ContentDisposition {
    var disposition: ContentDisposition? = null
    repeat(16) {
        val line = requireNotNull(partHeader(4096)) { "Incomplete multipart headers." }
        if (line.isEmpty()) return requireNotNull(disposition) { "Missing Content-Disposition." }
        require(':' in line) { "Invalid part header." }
        if (line.substringBefore(':').equals(HttpHeaders.ContentDisposition, ignoreCase = true)) {
            require(disposition == null) { "Duplicate Content-Disposition." }
            val value = line.substringAfter(':').trim()
            require('\\' !in value) { "Paths are not allowed in file names." }
            val parsed = ContentDisposition.parse(value)
            require(parsed.disposition.equals("form-data", ignoreCase = true)) { "Expected form-data parts." }
            disposition = parsed
        }
    }
    throw IllegalArgumentException("Too many part headers.")
}
