package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.commit451.drebin451.file.BuildUpload
import com.commit451.drebin451.file.PickedFile
import com.commit451.drebin451.file.buildProblem
import com.commit451.drebin451.file.isValidBuildLabel
import com.commit451.drebin451.file.rememberFilePicker
import com.commit451.drebin451.model.App
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.projectId
import com.commit451.drebin451.navigation.LocalAppNavigator

/** The dialog owns the file until Upload transfers it to the view model. APK metadata is automatic. */
@Composable
internal fun rememberBuildPicker(
    target: App? = null,
    knownProjects: List<App> = emptyList(),
    onError: (String) -> Unit,
    onUpload: (BuildUpload) -> Unit,
): () -> Unit {
    var pending by remember(target?.id) { mutableStateOf<PickedFile?>(null) }
    fun dismiss() {
        pending?.close()
        pending = null
    }
    DisposableEffect(target?.id) { onDispose { dismiss() } }
    pending?.let { file ->
        val navigator = LocalAppNavigator.current
        DisposableEffect(navigator) {
            val remove = navigator.interceptBack { dismiss(); true }
            onDispose { remove() }
        }
        BuildUploadDialog(
            file = file,
            target = target,
            knownProjects = knownProjects,
            onUpload = { upload ->
                if (pending === file) {
                    pending = null
                    onUpload(upload)
                }
            },
            onDismiss = ::dismiss,
        )
    }
    return rememberFilePicker(onError = onError) { file ->
        val problem = file.buildProblem(target)
        when {
            problem != null -> {
                file.close()
                onError(problem)
            }
            BuildFiles.isApk(file.fileName) -> onUpload(BuildUpload(file))
            else -> {
                dismiss()
                pending = file
            }
        }
    }
}

@Composable
private fun BuildUploadDialog(
    file: PickedFile,
    target: App?,
    knownProjects: List<App>,
    onUpload: (BuildUpload) -> Unit,
    onDismiss: () -> Unit,
) {
    var projectId by remember(file) {
        mutableStateOf(target?.projectId ?: BuildFiles.suggestedProjectId(file.fileName))
    }
    var projectName by remember(file) {
        val stem = file.fileName.substringBeforeLast('.').ifBlank { file.fileName }
        mutableStateOf(stem.takeIf { it.length <= BuildFiles.MAX_LABEL_LENGTH }.orEmpty())
    }
    var versionName by remember(file) { mutableStateOf("") }
    val existing = target ?: knownProjects.firstOrNull { it.projectId == projectId }
    val idValid = BuildFiles.isValidProjectId(projectId)
    val nameValid = existing != null || projectName.isValidBuildLabel()
    val versionValid = versionName.isValidBuildLabel()
    DrebinAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Upload file" else "Upload version") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    file.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (existing != null) {
                    Text("Add to ${existing.displayName} • ${existing.displayId}")
                } else {
                    OutlinedTextField(
                        value = projectName,
                        onValueChange = { projectName = it },
                        label = { Text("Project name") },
                        singleLine = true,
                        isError = !nameValid,
                        supportingText = if (!nameValid) ({ LabelLimit() }) else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (target == null) {
                    OutlinedTextField(
                        value = projectId,
                        onValueChange = { projectId = it },
                        label = { Text("Project ID") },
                        singleLine = true,
                        isError = !idValid,
                        supportingText = {
                            Text(
                                if (idValid) "Reuse this ID to add versions, even if the filename changes."
                                else "Start with a letter or number. Use 1–100 English letters, digits, dots, dashes or underscores."
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = versionName,
                    onValueChange = { versionName = it },
                    label = { Text("Version label (optional)") },
                    placeholder = { Text("e.g. 1.2 beta") },
                    singleLine = true,
                    isError = !versionValid,
                    supportingText = {
                        if (versionValid) Text("Leave blank to use the filename.") else LabelLimit()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = idValid && nameValid && versionValid,
                onClick = {
                    val name = if (existing == null) projectName else ""
                    onUpload(BuildUpload(file, projectId, name, versionName))
                },
            ) { Text("Upload") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LabelLimit() = Text("Use up to ${BuildFiles.MAX_LABEL_LENGTH} characters on one line.")
