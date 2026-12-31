package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.commit451.drebin451.auth.UserManager
import com.commit451.drebin451.model.BuildFiles
import com.commit451.drebin451.model.Organization
import com.commit451.drebin451.model.OrganizationMember
import com.commit451.drebin451.model.OrganizationRole
import com.commit451.drebin451.navigation.AppDetailRoute
import com.commit451.drebin451.navigation.LocalAppNavigator
import kotlinx.coroutines.launch

private data class MemberEditor(val org: Organization, val person: OrganizationMember?)

private data class OrganizationPrompt(
    val title: String,
    val description: String,
    val confirm: String,
    val creating: Boolean = false,
    val submit: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OrganizationsScreen(vm: OrganizationsViewModel = viewModel { OrganizationsViewModel() }) {
    val navigator = LocalAppNavigator.current
    val state = vm.state.collectAsStateWithLifecycle().value
    val user by UserManager.user.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf<OrganizationPrompt?>(null) }
    var editor by remember { mutableStateOf<MemberEditor?>(null) }
    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it) } }
    DrebinGradientScaffold(
        contentUnderlapsNavigationBar = false,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { AppBarTitleText("Organizations") },
                navigationIcon = {
                    IconButton(onClick = { navigator.pop() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = {
                    IconButton(onClick = vm::refresh, enabled = !state.busy) { Icon(Icons.Default.Refresh, "Refresh") }
                },
                colors = DrebinTopAppBarColors(),
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val margin = ContentLayout.horizontalMargin(maxWidth)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = margin, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text("Open an organization to see its people, roles and shared projects.")
                }
                user?.uid?.let { uid ->
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Your member ID", style = MaterialTheme.typography.labelLarge)
                                SelectionContainer { Text(uid, style = MaterialTheme.typography.bodySmall) }
                            }
                            IconButton(onClick = {
                                clipboard.setText(AnnotatedString(uid))
                                scope.launch { snackbar.showSnackbar("Member ID copied") }
                            }) { Icon(Icons.Default.ContentCopy, "Copy member ID") }
                        }
                    }
                }
                item {
                    Button(
                        modifier = Modifier.fillMaxWidth(), enabled = !state.busy,
                        onClick = {
                            prompt = OrganizationPrompt(
                                "New organization", "You can choose projects and add members after creating it.",
                                "Create", creating = true, submit = vm::create,
                            )
                        },
                    ) { Text("New organization") }
                }
                state.organizations.forEach { org ->
                    val expanded = org.id == state.expandedId
                    item(key = org.id) {
                        DrebinGradientCard(Modifier.fillMaxWidth(), onClick = { vm.expand(org.id) }) {
                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(org.name, style = MaterialTheme.typography.titleMedium)
                                    val role = if (org.isOwner) "Owner" else "Member"
                                    val count = if (org.members.size == 1) "1 person" else "${org.members.size} people"
                                    Text(
                                        "$role · $count",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    if (expanded) "Collapse" else "Expand")
                            }
                        }
                    }
                    if (expanded) {
                        val uid = user?.uid
                        roster(org, uid, state.busy, vm, edit = { editor = MemberEditor(org, it) }) { prompt = it }
                        projects(org, state, vm) { prompt = it }
                        item {
                            Column {
                                if (!org.isOwner || org.ownerCount > 1) {
                                    TextButton(enabled = !state.busy && uid != null, onClick = {
                                        if (uid == null) return@TextButton
                                        prompt = OrganizationPrompt(
                                            "Leave ${org.name}?",
                                            "You'll lose access through this organization and stop sharing your projects with it. " +
                                                "Other memberships and direct shares won't change.", "Leave",
                                        ) { vm.removeMember(org.id, uid) }
                                    }) { Text("Leave organization") }
                                }
                                if (org.isOwner) {
                                    TextButton(enabled = !state.busy, onClick = {
                                        prompt = OrganizationPrompt(
                                            "Delete ${org.name}?",
                                            "Everyone loses access through this organization. Projects, files and direct shares stay intact.",
                                            "Delete",
                                        ) { vm.delete(org.id) }
                                    }) { Text("Delete organization", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    prompt?.let { OrganizationDialog(it) { prompt = null } }
    editor?.let { current ->
        OrganizationMemberDialog(
            organizationName = current.org.name,
            member = current.person,
            editingSelf = current.person != null && current.person.uid == user?.uid,
            onDismiss = { editor = null },
        ) { target, role ->
            editor = null
            if (current.person == null) vm.addMember(current.org.id, target, role)
            else vm.changeRole(current.org.id, target, role)
        }
    }
}

private fun LazyListScope.roster(
    org: Organization,
    uid: String?,
    busy: Boolean,
    vm: OrganizationsViewModel,
    edit: (OrganizationMember?) -> Unit,
    ask: (OrganizationPrompt) -> Unit,
) {
    item {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("People (${org.members.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (org.isOwner) {
                TextButton(enabled = !busy, onClick = { edit(null) }) { Text("Add member") }
            }
        }
    }
    val owners = org.ownerCount
    // Member views omit other people's IDs, so use the roster position for those rows.
    itemsIndexed(org.members, key = { index, _ -> "person:${org.id}:$index" }) { _, person ->
        val self = person.uid == uid
        val onlyOwner = person.role == OrganizationRole.Owner && owners == 1
        val name = person.displayName.ifBlank { person.uid.ifBlank { "Unnamed user" } }
        DrebinGradientCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (self) "$name (you)" else name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(person.role.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                if (org.isOwner && !self && person.uid.isNotBlank()) {
                    Text(person.uid, style = MaterialTheme.typography.bodySmall)
                }
                if (org.isOwner && onlyOwner) {
                    Text("Make someone else an owner before stepping down.", style = MaterialTheme.typography.bodySmall)
                } else if (org.isOwner && uid != null) {
                    Row {
                        TextButton(enabled = !busy, onClick = { edit(person) }) { Text("Edit role") }
                        if (!self) {
                            TextButton(enabled = !busy, onClick = {
                                ask(OrganizationPrompt(
                                    "Remove $name?", "They'll lose access through ${org.name} and stop sharing their projects " +
                                        "with it. Direct shares and other memberships won't change.", "Remove",
                                ) { vm.removeMember(org.id, person.uid) })
                            }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.projects(
    org: Organization,
    state: OrganizationsState,
    vm: OrganizationsViewModel,
    ask: (OrganizationPrompt) -> Unit,
) {
    val mine = if (org.isOwner) state.projects.mapTo(mutableSetOf()) { it.id } else emptySet()
    item {
        Text("Shared projects (${org.projects.size})", style = MaterialTheme.typography.titleMedium)
        if (org.projects.isEmpty()) Text("No projects shared yet.", style = MaterialTheme.typography.bodySmall)
    }
    items(org.projects.filterNot { it.appId in mine }, key = { "shared:${org.id}:${it.appId}" }) { project ->
        val navigator = LocalAppNavigator.current
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(project.name)
                if (project.ownerName.isNotBlank()) Text(project.ownerName, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(enabled = !state.busy, onClick = {
                vm.openProject(project.appId) { navigator.push(AppDetailRoute(it)) }
            }) { Text("Open") }
            if (org.isOwner) {
                TextButton(enabled = !state.busy, onClick = {
                    ask(OrganizationPrompt(
                        "Remove ${project.name} from ${org.name}?",
                        "This ends access through the organization without deleting the project or its files.", "Remove",
                    ) { vm.assign(org.id, project.appId, false) })
                }) { Text("Remove") }
            }
        }
    }
    if (!org.isOwner) return
    item {
        Text("Your projects", style = MaterialTheme.typography.titleSmall)
        Text(
            if (state.projects.isEmpty()) "Publish a release first to add a project."
            else "Only checked projects are shared with this organization.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    // Only the owned project catalog is cached. The roster response has the current assignments.
    val assignedIds = org.projects.mapTo(mutableSetOf()) { it.appId }
    items(state.projects, key = { "project:${org.id}:${it.id}" }) { app ->
        val assigned = app.id in assignedIds
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = assigned, enabled = !state.busy, role = Role.Checkbox,
                onValueChange = { add ->
                    val message = if (add) "All members can view and download past and future releases."
                    else "Members will lose access through this organization. The project and its files won't be deleted."
                    ask(OrganizationPrompt(
                        if (add) "Share ${app.displayName} with ${org.name}?" else "Remove ${app.displayName} from ${org.name}?",
                        message, if (add) "Share" else "Remove",
                    ) { vm.assign(org.id, app.projectId, add) })
                },
            ).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(app.imageUrl, app.displayName, null, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(app.displayName)
                if (app.displayName != app.projectId) Text(app.projectId, style = MaterialTheme.typography.bodySmall)
            }
            Checkbox(checked = assigned, onCheckedChange = null, enabled = !state.busy)
        }
    }
}

@Composable
private fun OrganizationDialog(prompt: OrganizationPrompt, dismiss: () -> Unit) {
    var value by remember(prompt) { mutableStateOf("") }
    val valid = !prompt.creating || (value.isNotBlank() && BuildFiles.isValidLabel(value.trim()))
    DrebinAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(prompt.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(prompt.description)
                if (prompt.creating) {
                    OutlinedTextField(
                        value = value, onValueChange = { value = it }, singleLine = true,
                        label = { Text("Organization name") }, modifier = Modifier.fillMaxWidth(),
                        isError = value.isNotBlank() && !valid,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { prompt.submit(value); dismiss() }) { Text(prompt.confirm) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
