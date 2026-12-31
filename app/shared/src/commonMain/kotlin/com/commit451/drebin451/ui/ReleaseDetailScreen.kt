package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.commit451.drebin451.auth.UserManager
import com.commit451.drebin451.file.rememberFileDownloader
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.ReleaseFile
import com.commit451.drebin451.navigation.AppShareRoute
import com.commit451.drebin451.navigation.LocalAppNavigator
import com.commit451.drebin451.navigation.ReleaseDetailRoute
import com.commit451.drebin451.navigation.SubscriptionRoute
import com.commit451.drebin451.util.formatDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReleaseDetailScreen(route: ReleaseDetailRoute) {
    val navigator = LocalAppNavigator.current
    val vm: ReleaseDetailViewModel = viewModel { ReleaseDetailViewModel(route.app, route.version) }
    val state by vm.state.collectAsStateWithLifecycle()
    val user by UserManager.user.collectAsStateWithLifecycle()
    val app = state.app
    val version = state.release
    val isOwner = app.isOwnedBy(user?.uid)
    val downloader = rememberFileDownloader(vm::notify)
    val pickFiles = rememberReleasePicker(target = app, addTo = version, onError = vm::notify, onUpload = vm::addFiles)
    val snackbarHostState = remember { SnackbarHostState() }
    val appName = app.displayName
    val releaseTitle = releaseTitle(version)
    var pendingRemove by remember(version.id) { mutableStateOf<ReleaseFile?>(null) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            vm.notify(null)
        }
    }

    DrebinGradientScaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        AppBarTitleText(
                            text = releaseTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        AppBarSubtitleText(
                            text = appName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { navigator.pop() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = DrebinTopAppBarColors(),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val horizontalMargin = ContentLayout.horizontalMargin(maxWidth)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = horizontalMargin, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                DrebinGradientCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { navigator.openProject(app) },
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(
                            imageUrl = app.imageUrl,
                            projectName = app.displayName,
                            contentDescription = null,
                            size = 56.dp,
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                appName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                releaseCountLabel(app.versionCount),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                DrebinGradientCard(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(releaseTitle, style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Created ${formatDateTime(version.createdAt)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (app.shareId.isNotBlank()) {
                            TextButton(onClick = {
                                navigator.push(AppShareRoute(app, version.id, releaseTitle))
                            }) {
                                Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Share release")
                            }
                        }
                        if (version.note.isNotBlank()) {
                            Text(version.note, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                DrebinGradientCard(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(version.fileSummary(), style = MaterialTheme.typography.titleMedium)
                        if (state.editing) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (isOwner) {
                            if (version.files.size < BuildFiles.MAX_FILES || state.uploading) {
                                Button(
                                    onClick = { if (state.uploading) vm.cancelUpload() else pickFiles() },
                                    enabled = !state.removing && downloader.active == null,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    if (!state.uploading) {
                                        Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(if (state.uploading) "Cancel upload" else "Add files")
                                }
                            } else {
                                Text("This release has reached the ${BuildFiles.MAX_FILES}-file limit.")
                            }
                        }
                        ReleaseFiles(
                            release = version,
                            downloader = downloader,
                            editing = state.editing,
                            onRemove = if (isOwner) ({ pendingRemove = it }) else null,
                        )
                    }
                }
            }
        }
    }

    pendingRemove?.takeIf { isOwner && it in version.files && version.files.size > 1 }?.let { file ->
        DrebinAlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text("Remove file?") },
            text = {
                Text("Remove “${file.fileName}” from “$releaseTitle”? Other files and releases won’t change. This can’t be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingRemove = null
                    vm.removeFile(file)
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingRemove = null }) { Text("Cancel") } },
        )
    }
    state.storageProblem?.let { message ->
        StorageLimitUploadDialog(
            message = message,
            onUpgrade = {
                vm.dismissStorageProblem()
                navigator.push(SubscriptionRoute)
            },
            onDismiss = vm::dismissStorageProblem,
        )
    }
}
