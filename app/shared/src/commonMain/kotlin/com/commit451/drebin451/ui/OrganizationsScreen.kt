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
import com.commit451.drebin451.navigation.LocalAppNavigator
import kotlinx.coroutines.launch

private enum class Input(val label: String) {
    Name("Organization name"), Member("Verified email or member ID"),
}

private data class OrganizationPrompt(
    val title: String,
    val description: String,
    val confirm: String,
    val field: Input? = null,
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
                    Text("Members can view and download every project you add. Their Shared tab updates on refresh.")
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
                                "Create", Input.Name, vm::create,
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
                                    Text(
                                        when {
                                            !org.isOwner -> "Member · View and download"
                                            org.members.size == 1 -> "Owner · 1 member"
                                            else -> "Owner · ${org.members.size} members"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    if (expanded) "Collapse" else "Expand")
                            }
                        }
                    }
                    if (expanded) {
                        if (org.isOwner) ownerControls(org, state, vm) { prompt = it }
                        item {
                            val action = if (org.isOwner) "Delete" else "Leave"
                            val explanation = if (org.isOwner) {
                                "Members lose access through this organization. Your projects, files and direct shares stay intact."
                            } else {
                                "You'll lose access through this organization. Direct shares and other memberships won't change."
                            }
                            TextButton(
                                enabled = !state.busy && user != null,
                                onClick = {
                                    val uid = user?.uid ?: return@TextButton
                                    prompt = OrganizationPrompt("$action ${org.name}?", explanation, action) {
                                        if (org.isOwner) vm.delete(org.id) else vm.removeMember(org.id, uid)
                                    }
                                },
                            ) { Text("$action organization", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    prompt?.let { OrganizationDialog(it) { prompt = null } }
}

private fun LazyListScope.ownerControls(
    org: Organization,
    state: OrganizationsState,
    vm: OrganizationsViewModel,
    ask: (OrganizationPrompt) -> Unit,
) {
    item {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Members", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(enabled = !state.busy, onClick = {
                ask(OrganizationPrompt(
                    "Add to ${org.name}",
                    "Use their verified Drebin451 email or the member ID in Settings → Organizations. " +
                        "They'll have access to all current and future projects in this organization.",
                    "Add member", Input.Member,
                ) { vm.addMember(org.id, it) })
            }) { Text("Add member") }
        }
    }
    items(org.members, key = { "member:${org.id}:${it.uid}" }) { member ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(member.displayName.ifBlank { "Member" })
                Text(member.uid, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(enabled = !state.busy, onClick = {
                ask(OrganizationPrompt(
                    "Remove member?", "${member.displayName.ifBlank { member.uid }} will lose access through ${org.name}. " +
                        "Other memberships and direct shares won't change.", "Remove",
                ) { vm.removeMember(org.id, member.uid) })
            }) { Text("Remove") }
        }
    }
    item {
        Text("Projects (${state.projects.count { org.id in it.organizationIds }})", style = MaterialTheme.typography.titleMedium)
        Text(
            if (state.projects.isEmpty()) "Publish a release first to add a project."
            else "Only checked projects are shared with this organization.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    items(state.projects, key = { "project:${org.id}:${it.id}" }) { app ->
        val assigned = org.id in app.organizationIds
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = assigned, enabled = !state.busy, role = Role.Checkbox,
                onValueChange = { add ->
                    val message = if (add) "All members can view and download past and future releases."
                    else "Members will lose access through this organization. The project and its files won't be deleted."
                    ask(OrganizationPrompt(
                        if (add) "Share ${app.displayName} with ${org.name}?" else "Remove ${app.displayName} from ${org.name}?",
                        message, if (add) "Share" else "Remove",
                    ) { vm.assign(org.id, app, add) })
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
    val valid = when (prompt.field) {
        Input.Name -> value.isNotBlank() && BuildFiles.isValidLabel(value.trim())
        Input.Member -> value.isNotBlank()
        null -> true
    }
    DrebinAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(prompt.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(prompt.description)
                prompt.field?.let { field ->
                    OutlinedTextField(
                        value = value, onValueChange = { value = it }, singleLine = true,
                        label = { Text(field.label) }, modifier = Modifier.fillMaxWidth(),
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
