package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.file.MAX_NOTE_LENGTH
import com.commit451.drebin451.file.PickedFile
import com.commit451.drebin451.file.ReleaseUpload
import com.commit451.drebin451.file.isValidReleaseLabel
import com.commit451.drebin451.file.rememberFilePicker
import com.commit451.drebin451.file.selectionProblem
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.navigation.LocalAppNavigator
import com.commit451.drebin451.navigation.SubscriptionRoute

/** Unknown-size providers still contribute at least one byte: empty files are rejected. */
internal fun List<PickedFile>.exceedQuota(remaining: Long): Boolean = sumOf { it.sizeBytes.coerceAtLeast(1) } > remaining

internal fun List<PickedFile>.uploadSizeLabel(): String {
    val known = sumOf { it.sizeBytes.coerceAtLeast(0) }
    return when {
        known == 0L -> "Size unknown"
        any { it.sizeBytes < 0 } -> "At least ${formatSize(known)}"
        else -> formatSize(known)
    }
}

/** Draft handles belong to this route until the user confirms, then to the upload job. */
@Composable
internal fun rememberReleasePicker(
    target: App? = null,
    addTo: AppVersion? = null,
    knownProjects: List<App> = emptyList(),
    onError: (String) -> Unit,
    onUpload: (ReleaseUpload) -> Unit,
): () -> Unit {
    var pending by remember(target?.id, addTo?.id) { mutableStateOf(emptyList<PickedFile>()) }
    var error by remember { mutableStateOf<String?>(null) }
    fun dismiss() {
        pending.forEach { it.close() }
        pending = emptyList()
        error = null
    }
    fun report(message: String) {
        if (pending.isEmpty()) onError(message) else error = message
    }
    DisposableEffect(target?.id, addTo?.id) { onDispose { dismiss() } }
    val pick = rememberFilePicker(onError = ::report) { files ->
        val combined = pending + files
        val problem = combined.selectionProblem(addTo)
        if (problem != null) {
            files.forEach { it.close() }
            report(problem)
        } else {
            error = null
            pending = combined
        }
    }
    if (pending.isNotEmpty()) {
        val navigator = LocalAppNavigator.current
        DisposableEffect(navigator) {
            val remove = navigator.interceptBack { dismiss(); true }
            onDispose { remove() }
        }
        ReleaseUploadDialog(
            files = pending,
            target = target,
            addTo = addTo,
            knownProjects = knownProjects,
            error = error,
            onPickMore = pick,
            onRemove = { file ->
                pending = pending - file
                file.close()
                error = null
            },
            onUpload = { upload ->
                if (pending === upload.files) {
                    pending = emptyList()
                    error = null
                    onUpload(upload)
                }
            },
            onDismiss = ::dismiss,
        )
    }
    return pick
}

@Composable
private fun ReleaseUploadDialog(
    files: List<PickedFile>,
    target: App?,
    addTo: AppVersion?,
    knownProjects: List<App>,
    error: String?,
    onPickMore: () -> Unit,
    onRemove: (PickedFile) -> Unit,
    onUpload: (ReleaseUpload) -> Unit,
    onDismiss: () -> Unit,
) {
    val navigator = LocalAppNavigator.current
    // Adding and removing files doesn't change the user's chosen identity or labels.
    var projectId by remember {
        mutableStateOf(target?.projectId ?: BuildFiles.suggestedProjectId(files.first().fileName))
    }
    val existing = target ?: knownProjects.firstOrNull { it.projectId == projectId }
    var projectName by remember(existing?.id) {
        // Do not derive the name of an existing project from one distribution's filename.
        mutableStateOf(existing?.label.orEmpty())
    }
    var versionName by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val idValid = BuildFiles.isValidProjectId(projectId)
    val nameValid = target != null || projectName.isValidReleaseLabel()
    val versionValid = versionName.isValidReleaseLabel()
    val noteValid = note.length <= MAX_NOTE_LENGTH
    val size = files.uploadSizeLabel()
    var remaining by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        // This check is advisory. The server also enforces the sum, including unknown-length URIs.
        remaining = runCatching { Api.storageStatus().remainingBytes }.getOrNull()
    }
    val exceedsQuota = remaining?.let { files.exceedQuota(it) } == true
    val problem = files.selectionProblem(addTo)
    DrebinAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (addTo == null) "New release" else "Add files") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (target == null) {
                    OutlinedTextField(
                        value = projectId,
                        onValueChange = { projectId = it },
                        label = { Text("Project ID") },
                        singleLine = true,
                        isError = !idValid,
                        supportingText = {
                            Text(
                                if (existing != null) "New release for ${existing.displayName}."
                                else if (idValid) "Reuse this ID for every release of the same project."
                                else "Start with a letter or number. Use 1–100 English letters, digits, dots, dashes or underscores."
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (target != null) {
                    Text("${target.displayName} • ${target.projectId}", style = MaterialTheme.typography.titleMedium)
                } else {
                    ReleaseLabelField("Project name (optional)", projectName) { projectName = it }
                }
                if (addTo == null) {
                    ReleaseLabelField("Release name (optional)", versionName) { versionName = it }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Release notes (optional)") },
                        maxLines = 5,
                        isError = !noteValid,
                        supportingText = if (!noteValid) ({ Text("${note.length}/$MAX_NOTE_LENGTH") }) else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text("Add to “${releaseTitle(addTo)}” only. This release already has ${fileCountLabel(addTo.files.size)}.")
                }
                Text("${fileCountLabel(files.size)} • $size", style = MaterialTheme.typography.titleMedium)
                remaining?.let {
                    Text(
                        if (exceedsQuota) "Not enough space. ${formatSize(it)} available." else "${formatSize(it)} available",
                        color = if (exceedsQuota) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                for (file in files) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FileLabel(file.fileName, file.sizeBytes, Modifier.weight(1f))
                        if (files.size > 1) {
                            IconButton(onClick = { onRemove(file) }) {
                                Icon(Icons.Default.Close, contentDescription = "Remove ${file.fileName} from upload")
                            }
                        }
                    }
                }
                Text("Up to ${BuildFiles.MAX_FILES} files per release • 1 GiB each", style = MaterialTheme.typography.bodySmall)
                (problem ?: error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (files.size + addTo?.files.orEmpty().size < BuildFiles.MAX_FILES) {
                    TextButton(onClick = onPickMore) { Text("Choose more files") }
                }
            }
        },
        confirmButton = {
            if (exceedsQuota) {
                TextButton(onClick = { onDismiss(); navigator.push(SubscriptionRoute) }) { Text("Upgrade storage") }
            } else {
                TextButton(
                    enabled = idValid && nameValid && versionValid && noteValid && problem == null,
                    onClick = {
                        val name = if (target != null || projectName == existing?.label) "" else projectName
                        onUpload(ReleaseUpload(files, projectId, name, versionName, note))
                    },
                ) { Text(if (addTo == null) "Create release" else "Add files") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ReleaseLabelField(label: String, value: String, onChange: (String) -> Unit) {
    val valid = value.isValidReleaseLabel()
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = !valid,
        supportingText = if (!valid) ({ Text("Use up to ${BuildFiles.MAX_LABEL_LENGTH} characters on one line.") }) else null,
        modifier = Modifier.fillMaxWidth(),
    )
}
