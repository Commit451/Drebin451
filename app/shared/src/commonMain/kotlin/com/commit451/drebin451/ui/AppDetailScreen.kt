package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.commit451.drebin451.auth.UserManager
import com.commit451.drebin451.file.FileDownloader
import com.commit451.drebin451.file.MAX_NOTE_LENGTH
import com.commit451.drebin451.file.rememberFileDownloader
import com.commit451.drebin451.file.rememberFilePicker
import com.commit451.drebin451.follow.isPushSupported
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.navigation.AppDetailRoute
import com.commit451.drebin451.navigation.AppShareRoute
import com.commit451.drebin451.navigation.LocalAppNavigator
import com.commit451.drebin451.navigation.ReleaseDetailRoute
import com.commit451.drebin451.navigation.SubscriptionRoute
import com.commit451.drebin451.push.RequestNotificationPermission
import com.commit451.drebin451.util.formatRelativeTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppDetailScreen(route: AppDetailRoute) {
    val navigator = LocalAppNavigator.current
    val vm: AppDetailViewModel = viewModel { AppDetailViewModel(route.app) }
    val state by vm.state.collectAsStateWithLifecycle()
    val app = state.app
    val snackbarHostState = remember { SnackbarHostState() }
    val launchPicker = rememberReleasePicker(target = app, onError = vm::notify, onUpload = vm::upload)
    val launchIconPicker = rememberFilePicker(iconsOnly = true, onError = vm::notify) { vm.updateIcon(it.single()) }
    val downloader = rememberFileDownloader(vm::notify)
    // Owner-only actions (upload/delete) are hidden for shared apps — any signed-in user can view
    // and download, but only the owner manages uploads. Shared users can remove the app from
    // their own Shared collection.
    val user by UserManager.user.collectAsStateWithLifecycle()
    val isOwner = app.isOwnedBy(user?.uid)
    var confirmRemoveIcon by remember(app.id) { mutableStateOf(false) }
    // Following is available wherever push is (Android) — owners included, since uploads can come
    // from CI / the API, not just from this device. Hidden on web (no push there).
    val showFollow = isPushSupported()
    var requestNotifPermission by remember { mutableStateOf(false) }
    var appMenuExpanded by remember { mutableStateOf(false) }
    var showDeleteBuilds by remember(app.id) { mutableStateOf(false) }
    var confirmDeleteApp by remember { mutableStateOf(false) }
    var confirmDeleteShared by remember { mutableStateOf(false) }
    var versionPendingDelete by remember { mutableStateOf<AppVersion?>(null) }
    var versionPendingNoteEdit by remember { mutableStateOf<AppVersion?>(null) }
    var versionPendingNoteDelete by remember { mutableStateOf<AppVersion?>(null) }
    var selection by remember { mutableStateOf(VersionSelection()) }
    var pendingDeletion by remember(app.id) { mutableStateOf<BuildDeletionConfirmation?>(null) }

    // Dismiss the current overlay or selection before allowing Back to leave the detail route.
    val renaming = isOwner && state.renameDraft != null
    val shouldIntercept = renaming || selection.active || showDeleteBuilds || pendingDeletion != null
    DisposableEffect(navigator, shouldIntercept, renaming) {
        val removeInterceptor = if (shouldIntercept) {
            navigator.interceptBack {
                when {
                    renaming -> vm.editName(null)
                    pendingDeletion != null -> pendingDeletion = null
                    showDeleteBuilds -> showDeleteBuilds = false
                    else -> selection = selection.clear()
                }
                true
            }
        } else {
            null
        }
        onDispose { removeInterceptor?.invoke() }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            vm.messageShown()
        }
    }

    // An owned app is removed optimistically; deletion finishes outside this route's lifetime.
    LaunchedEffect(state.deleted) {
        if (state.deleted) navigator.popIgnoringInterceptor()
    }

    // Refreshes and successful deletes can remove rows while selection mode is open. Keep only
    // currently loaded releases so the contextual count and Delete action never target stale rows.
    LaunchedEffect(state.versions) {
        selection = selection.retainAvailable(state.versions.mapTo(mutableSetOf()) { it.id })
    }

    // Returning from the share screen may have refreshed the app's shareId; pick it up before the
    // overflow menu can open another share screen with a stale URL.
    LifecycleResumeEffect(Unit) {
        vm.refreshApp()
        onPauseOrDispose { }
    }

    DrebinGradientScaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (selection.active) {
                        AppBarTitleText(
                            text = "${selection.versionIds.size} selected",
                            maxLines = 1,
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(
                                imageUrl = app.imageUrl,
                                projectName = app.displayName,
                                contentDescription = null,
                                size = 36.dp,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                AppBarTitleText(
                                    text = app.displayName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                AppBarSubtitleText(
                                    text = app.releaseSummary(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    if (selection.active) {
                        IconButton(onClick = { selection = selection.clear() }) {
                            Icon(Icons.Default.Close, contentDescription = "Close selection")
                        }
                    } else {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (selection.active) {
                        val selectableVersionIds = state.versions
                            .asSequence()
                            .filterNot { it.id in state.deletingVersionIds }
                            .mapTo(mutableSetOf()) { it.id }
                        IconButton(
                            onClick = {
                                selection = selection.selectAll(selectableVersionIds)
                            },
                            enabled = selectableVersionIds.any { it !in selection.versionIds },
                        ) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select all releases")
                        }
                        IconButton(
                            onClick = {
                                val selected = state.versions.filter { it.id in selection.versionIds }
                                if (selected.isNotEmpty()) {
                                    pendingDeletion = BuildDeletionConfirmation(selected)
                                }
                            },
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete selected releases")
                        }
                    } else {
                        if (showFollow) {
                            IconButton(
                                onClick = {
                                    if (state.following) {
                                        vm.toggleFollow()
                                    } else {
                                        // Opting in to notifications — request the permission first.
                                        requestNotifPermission = true
                                    }
                                },
                                enabled = !state.followBusy,
                            ) {
                                // A spinner while the subscribe/unsubscribe is in flight makes "working"
                                // distinct from "broken" — otherwise the button just greys out. The icon
                                // shows the resulting state: a bell when following, a struck-through bell
                                // when not.
                                if (state.followBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (state.following) {
                                            Icons.Filled.Notifications
                                        } else {
                                            Icons.Filled.NotificationsOff
                                        },
                                        contentDescription = if (state.following) "Unfollow" else "Follow",
                                    )
                                }
                            }
                        }
                        Box {
                            IconButton(onClick = { appMenuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Project options")
                            }
                            DropdownMenu(
                                expanded = appMenuExpanded,
                                onDismissRequest = { appMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Share project") },
                                    onClick = {
                                        appMenuExpanded = false
                                        navigator.push(AppShareRoute(app))
                                    },
                                )
                                if (isOwner) {
                                    DropdownMenuItem(
                                        enabled = state.canEditProject(user?.uid),
                                        text = { Text("Rename project") },
                                        onClick = {
                                            appMenuExpanded = false
                                            vm.editName(app.displayName)
                                        },
                                    )
                                    DropdownMenuItem(
                                        enabled = state.canEditProject(user?.uid),
                                        text = {
                                            Column {
                                                Text(if (app.imageUrl.isBlank()) "Add icon" else "Change icon")
                                                Text(
                                                    "PNG/JPEG • 2 MiB • 2048 × 2048 max",
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                        },
                                        onClick = {
                                            appMenuExpanded = false
                                            launchIconPicker()
                                        },
                                    )
                                    if (app.imageUrl.isNotBlank()) {
                                        DropdownMenuItem(
                                            enabled = state.canEditProject(user?.uid),
                                            text = { Text("Remove icon") },
                                            onClick = {
                                                appMenuExpanded = false
                                                confirmRemoveIcon = true
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Delete releases") },
                                        enabled = state.versions.isNotEmpty() && !state.loading &&
                                            !state.refreshing && !state.uploading &&
                                            state.deletingVersionIds.isEmpty(),
                                        onClick = {
                                            appMenuExpanded = false
                                            showDeleteBuilds = true
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete project") },
                                        enabled = state.canEditProject(user?.uid),
                                        onClick = {
                                            appMenuExpanded = false
                                            confirmDeleteApp = true
                                        },
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = { Text("Remove from Shared") },
                                        onClick = {
                                            appMenuExpanded = false
                                            confirmDeleteShared = true
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
                colors = DrebinTopAppBarColors(),
            )
        },
        floatingActionButton = {
            if (isOwner && !selection.active && !state.updatingProject) {
                ExtendedFloatingActionButton(
                    onClick = { if (state.uploading) vm.cancelUpload() else launchPicker() },
                    icon = { Icon(if (state.uploading) Icons.Filled.Close else Icons.Filled.Add, null) },
                    text = { Text(if (state.uploading) "Cancel upload" else "New release") },
                    shape = DrebinFabShape,
                    containerColor = DrebinFabContainerColor(),
                    contentColor = DrebinFabContentColor(),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val horizontalMargin = ContentLayout.horizontalMargin(maxWidth)
            if (state.uploading || state.updatingProject) {
                LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
            if (state.loading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else {
                AppPullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = { vm.refresh() },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (state.versions.isEmpty()) {
                        EmptyVersions(isOwner)
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                horizontal = horizontalMargin,
                                vertical = 16.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(state.versions, key = { it.id }) { version ->
                                VersionCard(
                                    version = version,
                                    canDelete = isOwner,
                                    canEditNote = isOwner,
                                    deleting = version.id in state.deletingVersionIds,
                                    selectionMode = selection.active,
                                    selected = version.id in selection.versionIds,
                                    downloader = downloader,
                                    onOpen = {
                                        navigator.push(
                                            ReleaseDetailRoute(
                                                app = app,
                                                version = version
                                            )
                                        )
                                    },
                                    onToggleSelection = {
                                        selection = selection.toggle(version.id)
                                    },
                                    onLongClick = if (
                                        isOwner && version.id !in state.deletingVersionIds
                                    ) {
                                        { selection = selection.select(version.id) }
                                    } else {
                                        null
                                    },
                                    onEditNote = { versionPendingNoteEdit = version },
                                    onDeleteNote = { versionPendingNoteDelete = version },
                                    onDelete = { versionPendingDelete = version },
                                )
                            }
                            if (state.nextPageToken != null) {
                                item(key = "load-more-versions") {
                                    LaunchedEffect(state.nextPageToken) { vm.loadMore() }
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator()
                                    }
                                }
                            }
                            item(key = "bottom-spacer") {
                                Spacer(Modifier.height(64.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (requestNotifPermission) {
        RequestNotificationPermission { _ ->
            requestNotifPermission = false
            // Follow regardless of the outcome: the topic subscription works even without the
            // permission; notifications just won't display until it's granted in settings.
            vm.toggleFollow()
        }
    }

    state.storageLimitUploadDialogMessage?.let { message ->
        StorageLimitUploadDialog(
            message = message,
            onUpgrade = {
                vm.storageLimitUploadDialogShown()
                navigator.push(SubscriptionRoute)
            },
            onDismiss = vm::storageLimitUploadDialogShown,
        )
    }

    if (renaming) {
        DrebinAlertDialog(
            onDismissRequest = { vm.editName(null) },
            title = { Text("Rename project") },
            text = {
                OutlinedTextField(
                    value = state.renameDraft.orEmpty(),
                    onValueChange = vm::editName,
                    enabled = !state.updatingProject,
                    label = { Text("Project name") },
                    singleLine = true,
                    isError = state.nameProblem != null || state.renameError != null,
                    supportingText = {
                        Text(state.nameProblem ?: state.renameError ?: "Your releases and share links won’t change.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(enabled = state.canSaveName, onClick = vm::saveName) {
                    Text(if (state.updatingProject) "Saving…" else "Save")
                }
            },
            dismissButton = {
                TextButton(enabled = !state.updatingProject, onClick = { vm.editName(null) }) { Text("Cancel") }
            },
        )
    }

    if (isOwner && confirmRemoveIcon) {
        DrebinAlertDialog(
            onDismissRequest = { confirmRemoveIcon = false },
            title = { Text("Remove icon?") },
            text = { Text("${app.displayName} will use the default project icon.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemoveIcon = false
                    vm.updateIcon(null)
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveIcon = false }) { Text("Cancel") }
            },
        )
    }

    if (confirmDeleteApp) {
        val name = app.displayName
        val count = app.versionCount
        val versionsLabel = releaseCountLabel(count)
        DrebinAlertDialog(
            onDismissRequest = { confirmDeleteApp = false },
            title = { Text("Delete project?") },
            text = {
                Text("This permanently deletes \"$name\" and its $versionsLabel. This can't be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteApp = false
                    vm.deleteApp()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteApp = false }) { Text("Cancel") }
            },
        )
    }

    if (confirmDeleteShared) {
        val name = app.displayName
        DrebinAlertDialog(
            onDismissRequest = { confirmDeleteShared = false },
            title = { Text("Remove shared project?") },
            text = {
                Text("\"$name\" will be removed from your Shared tab. The owner's files won't change.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteShared = false
                    vm.deleteSharedApp()
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteShared = false }) { Text("Cancel") }
            },
        )
    }

    if (showDeleteBuilds && isOwner) {
        DeleteBuildsSheet(
            appName = app.displayName,
            loadOptions = vm::loadBuildDeletionOptions,
            onSelect = {
                showDeleteBuilds = false
                pendingDeletion = it
            },
            onDismiss = { showDeleteBuilds = false },
            onUnavailable = { message ->
                showDeleteBuilds = false
                vm.notify(message)
            },
        )
    }

    pendingDeletion?.let { pending ->
        DrebinAlertDialog(
            onDismissRequest = { pendingDeletion = null },
            title = { Text(pending.title) },
            text = { Text("${pending.description} This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteVersions(pending.versions)
                    pendingDeletion = null
                    selection = selection.clear()
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletion = null }) { Text("Cancel") }
            },
        )
    }

    versionPendingDelete?.let { version ->
        val name = releaseTitle(version)
        DrebinAlertDialog(
            onDismissRequest = { versionPendingDelete = null },
            title = { Text("Delete release?") },
            text = { Text("This permanently deletes \"$name\" and ${fileCountLabel(version.files.size)}. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteVersion(version)
                    versionPendingDelete = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { versionPendingDelete = null }) { Text("Cancel") }
            },
        )
    }

    versionPendingNoteEdit?.let { version ->
        EditVersionNoteDialog(
            version = version,
            onSave = { note ->
                vm.updateVersionNote(version, note)
                versionPendingNoteEdit = null
            },
            onDismiss = { versionPendingNoteEdit = null },
        )
    }

    versionPendingNoteDelete?.let { version ->
        val name = releaseTitle(version)
        DrebinAlertDialog(
            onDismissRequest = { versionPendingNoteDelete = null },
            title = { Text("Delete note?") },
            text = { Text("This clears the note for \"$name\". All files will stay available.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteVersionNote(version)
                    versionPendingNoteDelete = null
                }) { Text("Delete note") }
            },
            dismissButton = {
                TextButton(onClick = { versionPendingNoteDelete = null }) { Text("Cancel") }
            },
        )
    }

}

@Composable
private fun EditVersionNoteDialog(
    version: AppVersion,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var note by remember(version.id, version.note) { mutableStateOf(version.note) }
    DrebinAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (version.note.isBlank()) "Add note" else "Edit note") },
        text = {
            Column {
                Text("Notes are shown with this release and can be changed later.")
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note") },
                    isError = note.length > MAX_NOTE_LENGTH,
                    supportingText = { Text("${note.length}/$MAX_NOTE_LENGTH") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = note.length <= MAX_NOTE_LENGTH, onClick = { onSave(note) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun VersionCard(
    version: AppVersion,
    canDelete: Boolean,
    canEditNote: Boolean,
    deleting: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    downloader: FileDownloader,
    onOpen: () -> Unit,
    onToggleSelection: () -> Unit,
    onLongClick: (() -> Unit)?,
    onEditNote: () -> Unit,
    onDeleteNote: () -> Unit,
    onDelete: () -> Unit,
) {
    val title = releaseTitle(version)
    var menuExpanded by remember { mutableStateOf(false) }
    val cardModifier = if (selectionMode) {
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                role = Role.Checkbox
                toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
            }
    } else {
        Modifier.fillMaxWidth()
    }
    DrebinGradientCard(
        modifier = cardModifier,
        enabled = !deleting,
        onClick = if (selectionMode) onToggleSelection else onOpen,
        onLongClick = onLongClick,
        onLongClickLabel = "Select release",
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selectionMode) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = null,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (deleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else if (!selectionMode && (canEditNote || canDelete)) {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreHoriz, contentDescription = "Release options")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Manage files") },
                                onClick = {
                                    menuExpanded = false
                                    onOpen()
                                },
                            )
                            if (canEditNote) {
                                DropdownMenuItem(
                                    text = { Text(if (version.note.isBlank()) "Add note" else "Edit note") },
                                    onClick = {
                                        menuExpanded = false
                                        onEditNote()
                                    },
                                )
                                if (version.note.isNotBlank()) {
                                    DropdownMenuItem(
                                        text = { Text("Delete note") },
                                        onClick = {
                                            menuExpanded = false
                                            onDeleteNote()
                                        },
                                    )
                                }
                            }
                            if (canDelete) {
                                DropdownMenuItem(
                                    text = { Text("Delete release") },
                                    onClick = {
                                        menuExpanded = false
                                        onDelete()
                                    },
                                )
                            }
                        }
                    }
                }
            }
            // Optional note (CI sets it to the commit message); only shown when present.
            if (version.note.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    version.note,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "${version.fileSummary()} • Created ${formatRelativeTime(version.createdAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!selectionMode && !deleting) {
                Spacer(Modifier.height(10.dp))
                ReleaseFiles(version, downloader)
            }
        }
    }
}

@Composable
private fun EmptyVersions(isOwner: Boolean, modifier: Modifier = Modifier) {
    // Scrollable so the pull-to-refresh gesture registers even when there are no releases to show.
    Box(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("No releases yet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                if (isOwner) "Choose one or more files to create a release." else "New uploads will appear here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
